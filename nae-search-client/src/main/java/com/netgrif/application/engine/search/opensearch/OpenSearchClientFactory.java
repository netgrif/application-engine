package com.netgrif.application.engine.search.opensearch;

import com.netgrif.application.engine.search.SearchConnectionSettings;
import com.netgrif.application.engine.search.SearchConnectionSupport;
import com.netgrif.application.engine.search.SearchEngineValidator;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.reactor.IOReactorConfig;
import org.apache.hc.core5.reactor.ssl.TlsDetails;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.json.JsonpMapper;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Transport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.springframework.boot.ssl.SslBundles;

import javax.net.ssl.SSLContext;
import java.net.URISyntaxException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.nio.charset.StandardCharsets;

import static org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder.DEFAULT_CONNECT_TIMEOUT_MILLIS;
import static org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder.DEFAULT_MAX_CONN_PER_ROUTE;
import static org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder.DEFAULT_MAX_CONN_TOTAL;
import static org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder.DEFAULT_RESPONSE_TIMEOUT_MILLIS;

@Slf4j
public class OpenSearchClientFactory {

    private static final String AUTHORIZATION_HEADER = "Authorization";

    private final SearchConnectionSettings settings;
    private final SearchConnectionSupport support;

    public OpenSearchClientFactory(SearchConnectionSettings settings, SslBundles sslBundles) {
        this.settings = settings;
        this.support = new SearchConnectionSupport(settings, sslBundles);
    }

    public ApacheHttpClient5Transport createTransport(JsonpMapper jsonpMapper) {
        SearchEngineValidator.validateCredentials(settings);
        HttpHost[] hosts = support.sanitizedUrls().stream().map(this::toHost).toArray(HttpHost[]::new);
        long connectionTimeout = support.connectionTimeoutMillis(DEFAULT_CONNECT_TIMEOUT_MILLIS);
        long socketTimeout = support.socketTimeoutMillis(DEFAULT_RESPONSE_TIMEOUT_MILLIS);

        log.debug("OpenSearch HTTP client: ioThreads={}, maxTotal={}, maxPerRoute={}, connectTimeoutMs={}, socketTimeoutMs={}, ttl={} {}, proxy={}",
                settings.getIoThreadCount(), settings.getMaxConnections(), settings.getDefaultMaxConnectionsPerHost(), connectionTimeout, socketTimeout,
                settings.getConnectionTtl(), settings.getConnectionTtlUnit(), settings.isUseProxy());

        return ApacheHttpClient5TransportBuilder.builder(hosts)
                .setMapper(jsonpMapper)
                .setDefaultHeaders(authorizationHeaders())
                .setRequestConfigCallback(requestConfig -> requestConfig.setConnectionRequestTimeout(Timeout.ofMilliseconds(socketTimeout)))
                .setHttpClientConfigCallback(httpClient -> configureHttpClient(httpClient, connectionTimeout, socketTimeout))
                .build();
    }

    private HttpAsyncClientBuilder configureHttpClient(HttpAsyncClientBuilder httpClient, long connectionTimeout, long socketTimeout) {
        int threadCount = settings.getIoThreadCount() > 0 ? settings.getIoThreadCount() : IOReactorConfig.DEFAULT.getIoThreadCount();
        httpClient.setIOReactorConfig(IOReactorConfig.custom().setIoThreadCount(threadCount).build());
        support.proxy().ifPresent(proxy -> httpClient.setProxy(toProxyHost(proxy)));
        return httpClient.setConnectionManager(createConnectionManager(connectionTimeout, socketTimeout));
    }

    private PoolingAsyncClientConnectionManager createConnectionManager(long connectionTimeout, long socketTimeout) {
        int maxPerRoute = settings.getDefaultMaxConnectionsPerHost();
        int maxTotal = settings.getMaxConnections();

        PoolingAsyncClientConnectionManagerBuilder connectionManager = PoolingAsyncClientConnectionManagerBuilder.create()
                .setMaxConnPerRoute(maxPerRoute > 0 ? maxPerRoute : DEFAULT_MAX_CONN_PER_ROUTE)
                .setMaxConnTotal(maxTotal > 0 ? maxTotal : DEFAULT_MAX_CONN_TOTAL)
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofMilliseconds(connectionTimeout))
                        .setSocketTimeout(Timeout.ofMilliseconds(socketTimeout))
                        .build())
                .setTlsStrategy(ClientTlsStrategyBuilder.create()
                        .setSslContext(sslContext())
                        .setTlsDetailsFactory(sslEngine -> new TlsDetails(sslEngine.getSession(), sslEngine.getApplicationProtocol()))
                        .build());

        if (settings.getConnectionTtl() > 0 && settings.getConnectionTtlUnit() != null) {
            connectionManager.setConnectionTimeToLive(TimeValue.of(settings.getConnectionTtl(), settings.getConnectionTtlUnit()));
        }
        return connectionManager.build();
    }

    private SSLContext sslContext() {
        if (support.hasSslBundle()) {
            return support.createSslContext();
        }
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Could not create the default SSL context", e);
        }
    }

    private Header[] authorizationHeaders() {
        List<Header> headers = new ArrayList<>();
        if (support.hasCredentials()) {
            String credentials = settings.getUsername() + ":" + settings.getPassword();
            headers.add(new BasicHeader(AUTHORIZATION_HEADER, "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8))));
        } else if (support.hasToken()) {
            headers.add(new BasicHeader(AUTHORIZATION_HEADER, "Bearer " + settings.getToken()));
        }
        return headers.toArray(Header[]::new);
    }

    private HttpHost toHost(String url) {
        int separator = url.lastIndexOf(':');
        String scheme = support.usesSsl() ? "https" : "http";
        return new HttpHost(scheme, url.substring(0, separator), Integer.parseInt(url.substring(separator + 1)));
    }

    private HttpHost toProxyHost(String proxy) {
        try {
            return HttpHost.create(proxy);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Invalid proxy setting '" + proxy + "'", e);
        }
    }
}
