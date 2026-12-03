package com.netgrif.application.engine.search.opensearch;

import com.netgrif.application.engine.search.TestConnectionSettings;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.jackson3.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.generic.Requests;
import org.opensearch.client.opensearch.generic.Response;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Transport;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenSearchClientFactoryTest {

    private HttpServer server;
    private ExecutorService serverExecutor;
    private volatile long responseDelayMillis;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private final List<Headers> receivedHeaders = new CopyOnWriteArrayList<>();
    private final Set<Integer> remotePorts = ConcurrentHashMap.newKeySet();
    private final List<ApacheHttpClient5Transport> transports = new ArrayList<>();
    private TestConnectionSettings settings;

    @BeforeEach
    void setUp() throws IOException {
        serverExecutor = Executors.newFixedThreadPool(8);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/", exchange -> {
            receivedHeaders.add(exchange.getRequestHeaders());
            remotePorts.add(exchange.getRemoteAddress().getPort());
            int current = inFlight.incrementAndGet();
            maxInFlight.accumulateAndGet(current, Math::max);
            try {
                if (responseDelayMillis > 0) {
                    Thread.sleep(responseDelayMillis);
                }
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(body);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                inFlight.decrementAndGet();
            }
        });
        server.start();
        settings = new TestConnectionSettings();
        settings.setUrl(List.of(InetAddress.getLoopbackAddress().getHostAddress()));
        settings.setSearchPort(server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() throws IOException {
        for (ApacheHttpClient5Transport transport : transports) {
            transport.close();
        }
        server.stop(0);
        serverExecutor.shutdownNow();
    }

    @Test
    void urlWithoutPortUsesTheSearchPortAndUrlWithPortKeepsIt() throws IOException {
        assertEquals(200, get(client()));

        settings.setUrl(List.of(InetAddress.getLoopbackAddress().getHostAddress() + ":" + server.getAddress().getPort()));
        settings.setSearchPort(1);
        assertEquals(200, get(client()));
        assertEquals(2, receivedHeaders.size());
    }

    @Test
    void basicAuthenticationIsSentWhenCredentialsAreComplete() throws IOException {
        settings.setUsername("admin");
        settings.setPassword("secret");
        settings.setToken("ignored");

        get(client());

        assertEquals("Basic " + Base64.getEncoder().encodeToString("admin:secret".getBytes(StandardCharsets.UTF_8)), receivedHeaders.getFirst().getFirst("Authorization"));
    }

    @Test
    void bearerTokenIsSentWhenThereAreNoCredentials() throws IOException {
        settings.setToken("abc");

        get(client());

        assertEquals("Bearer abc", receivedHeaders.getFirst().getFirst("Authorization"));
    }

    @Test
    void noAuthorizationIsSentWithoutCredentialsOrToken() throws IOException {
        get(client());

        assertNull(receivedHeaders.getFirst().getFirst("Authorization"));
    }

    @Test
    void partialCredentialsFailFast() {
        settings.setUsername("admin");

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> factory().createTransport(new JacksonJsonpMapper()));

        assertTrue(exception.getMessage().contains("together"));
        assertTrue(!exception.getMessage().contains("admin"));
    }

    @Test
    void genericJsonMediaTypeSettingDoesNotChangeRequestHeaders() throws IOException {
        settings.setUseGenericJsonMediaType(true);
        get(client());
        settings.setUseGenericJsonMediaType(false);
        get(client());

        Headers enabled = receivedHeaders.get(0);
        Headers disabled = receivedHeaders.get(1);
        assertEquals(enabled.getFirst("Accept"), disabled.getFirst("Accept"));
        assertEquals(enabled.getFirst("Content-Type"), disabled.getFirst("Content-Type"));
    }

    @Test
    void socketTimeoutLimitsTheWaitForTheResponse() {
        responseDelayMillis = 1500;
        settings.setSocketTimeout(300);
        OpenSearchClient client = client();

        long start = System.nanoTime();
        assertThrows(Exception.class, () -> get(client));

        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1400);
    }

    @Test
    void responseSlowerThanTheDefaultNeverTimesOutWhenSocketTimeoutIsLargeEnough() throws IOException {
        responseDelayMillis = 500;
        settings.setSocketTimeout(5000);

        assertEquals(200, get(client()));
    }

    @Test
    void nonPositiveSocketTimeoutFallsBackToTheDefault() throws IOException {
        responseDelayMillis = 500;
        settings.setSocketTimeout(0);

        assertEquals(200, get(client()));
    }

    @Test
    void connectTimeoutLimitsTheConnectionAttempt() throws IOException {
        try (ServerSocket saturated = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            List<Socket> fillers = new ArrayList<>();
            try {
                for (int index = 0; index < 4; index++) {
                    Socket filler = new Socket();
                    try {
                        filler.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), saturated.getLocalPort()), 200);
                        fillers.add(filler);
                    } catch (IOException e) {
                        filler.close();
                        break;
                    }
                }
                settings.setSearchPort(saturated.getLocalPort());
                settings.setConnectionTimeout(300);
                settings.setSocketTimeout(10000);
                OpenSearchClient client = client();

                long start = System.nanoTime();
                assertThrows(Exception.class, () -> get(client));

                assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 900);
            } finally {
                for (Socket filler : fillers) {
                    filler.close();
                }
            }
        }
    }

    @Test
    void perHostLimitCapsConcurrentConnections() throws Exception {
        responseDelayMillis = 300;
        settings.setDefaultMaxConnectionsPerHost(1);
        settings.setMaxConnections(10);

        parallelRequests(client(), 4);

        assertEquals(1, maxInFlight.get());
    }

    @Test
    void totalLimitCapsConcurrentConnections() throws Exception {
        responseDelayMillis = 300;
        settings.setDefaultMaxConnectionsPerHost(10);
        settings.setMaxConnections(2);

        parallelRequests(client(), 4);

        assertEquals(2, maxInFlight.get());
    }

    @Test
    void defaultLimitsAllowConcurrentConnections() throws Exception {
        responseDelayMillis = 300;

        parallelRequests(client(), 4);

        assertEquals(4, maxInFlight.get());
    }

    @Test
    void connectionTtlClosesConnectionsThatAreTooOld() throws Exception {
        settings.setConnectionTtl(200);
        settings.setConnectionTtlUnit(TimeUnit.MILLISECONDS);
        OpenSearchClient client = client();

        get(client);
        Thread.sleep(500);
        get(client);

        assertEquals(2, remotePorts.size());
    }

    @Test
    void connectionsAreReusedWithoutTtl() throws Exception {
        OpenSearchClient client = client();

        get(client);
        Thread.sleep(500);
        get(client);

        assertEquals(1, remotePorts.size());
    }

    @Test
    void ioThreadCountDeterminesTheNumberOfDispatcherThreads() throws IOException {
        settings.setIoThreadCount(3);

        get(client());

        assertEquals(3, dispatcherThreads());
    }

    @Test
    void proxyReceivesTheRequestWhenEnabled() throws IOException {
        settings.setUrl(List.of("search.invalid"));
        settings.setSearchPort(9200);
        settings.setUseProxy(true);
        settings.setProxyString(InetAddress.getLoopbackAddress().getHostAddress() + ":" + server.getAddress().getPort());

        assertEquals(200, get(client()));

        assertEquals("search.invalid:9200", receivedHeaders.getFirst().getFirst("Host"));
    }

    @Test
    void proxyIsIgnoredWhenDisabledOrBlank() throws IOException {
        settings.setUseProxy(false);
        settings.setProxyString("unreachable.invalid:3128");
        assertEquals(200, get(client()));

        settings.setUseProxy(true);
        settings.setProxyString(" ");
        assertEquals(200, get(client()));
    }

    @Test
    void sslSettingSwitchesToHttps() throws IOException {
        settings.setSsl(true);

        assertThrows(Exception.class, () -> get(client()));
        assertTrue(receivedHeaders.isEmpty());
    }

    @Test
    void sslBundleProvidesTheSslContextAndImpliesHttps() throws NoSuchAlgorithmException {
        SSLContext sslContext = SSLContext.getDefault();
        SslBundle bundle = mock(SslBundle.class);
        when(bundle.createSslContext()).thenReturn(sslContext);
        SslBundles sslBundles = mock(SslBundles.class);
        when(sslBundles.getBundle("search")).thenReturn(bundle);
        settings.setSslBundle("search");

        ApacheHttpClient5Transport transport = new OpenSearchClientFactory(settings, sslBundles).createTransport(new JacksonJsonpMapper());
        transports.add(transport);

        verify(bundle).createSslContext();
        assertThrows(Exception.class, () -> get(new OpenSearchClient(transport)));
        assertTrue(receivedHeaders.isEmpty());
    }

    @Test
    void blankSslBundleIsIgnored() throws IOException {
        SslBundles sslBundles = mock(SslBundles.class);
        settings.setSslBundle(" ");

        ApacheHttpClient5Transport transport = new OpenSearchClientFactory(settings, sslBundles).createTransport(new JacksonJsonpMapper());
        transports.add(transport);

        assertEquals(200, get(new OpenSearchClient(transport)));
        verifyNoInteractions(sslBundles);
    }

    @Test
    void configuredSslBundleWithoutAvailableBundlesFails() {
        settings.setSslBundle("search");

        assertThrows(IllegalStateException.class, () -> new OpenSearchClientFactory(settings, null).createTransport(new JacksonJsonpMapper()));
    }

    @Test
    void transportUsesTheGivenMapper() {
        JacksonJsonpMapper mapper = new JacksonJsonpMapper();

        ApacheHttpClient5Transport transport = factory().createTransport(mapper);
        transports.add(transport);

        assertSame(mapper, transport.jsonpMapper());
    }

    private OpenSearchClientFactory factory() {
        return new OpenSearchClientFactory(settings, null);
    }

    private OpenSearchClient client() {
        ApacheHttpClient5Transport transport = factory().createTransport(new JacksonJsonpMapper());
        transports.add(transport);
        return new OpenSearchClient(transport);
    }

    private int get(OpenSearchClient client) throws IOException {
        try (Response response = client.generic().execute(Requests.builder().method("GET").endpoint("/").build())) {
            return response.getStatus();
        }
    }

    private void parallelRequests(OpenSearchClient client, int count) throws Exception {
        ExecutorService callers = Executors.newFixedThreadPool(count);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                results.add(callers.submit(() -> get(client)));
            }
            for (Future<Integer> result : results) {
                assertEquals(200, result.get(10, TimeUnit.SECONDS));
            }
        } finally {
            callers.shutdownNow();
        }
    }

    private int dispatcherThreads() {
        return (int) Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("httpclient-dispatch"))
                .count();
    }
}
