package com.netgrif.application.engine.search.elasticsearch;

import com.netgrif.application.engine.search.TestConnectionSettings;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpRequestInterceptor;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.apache.hc.core5.http.nio.entity.StringAsyncEntityProducer;
import org.apache.hc.core5.reactor.IOReactorConfig;
import org.apache.hc.core5.util.TimeValue;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.ElasticsearchConnectionManagerCallback;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.ElasticsearchHttpClientConfigurationCallback;

import javax.net.ssl.SSLContext;
import java.net.InetSocketAddress;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ElasticsearchClientConfigurationFactoryTest {

    @Test
    void urlsWithoutPortGetTheSearchPort() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setUrl(List.of("localhost", "other-host:9201"));
        settings.setSearchPort(9250);

        List<InetSocketAddress> endpoints = create(settings).getEndpoints();

        assertEquals(2, endpoints.size());
        assertEquals("localhost", endpoints.get(0).getHostString());
        assertEquals(9250, endpoints.get(0).getPort());
        assertEquals("other-host", endpoints.get(1).getHostString());
        assertEquals(9201, endpoints.get(1).getPort());
    }

    @Test
    void sslIsOffByDefaultAndEnabledBySetting() {
        TestConnectionSettings settings = new TestConnectionSettings();
        assertFalse(create(settings).useSsl());

        settings.setSsl(true);
        ClientConfiguration configuration = create(settings);

        assertTrue(configuration.useSsl());
        assertTrue(configuration.getSslContext().isEmpty());
    }

    @Test
    void sslBundleProvidesTheSslContext() throws NoSuchAlgorithmException {
        SSLContext sslContext = SSLContext.getDefault();
        SslBundle bundle = mock(SslBundle.class);
        when(bundle.createSslContext()).thenReturn(sslContext);
        SslBundles sslBundles = mock(SslBundles.class);
        when(sslBundles.getBundle("search")).thenReturn(bundle);
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setSslBundle("search");

        ClientConfiguration configuration = new ElasticsearchClientConfigurationFactory(settings, sslBundles).create();

        assertTrue(configuration.useSsl());
        assertSame(sslContext, configuration.getSslContext().orElseThrow());
    }

    @Test
    void blankSslBundleIsIgnored() {
        SslBundles sslBundles = mock(SslBundles.class);
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setSslBundle("  ");

        ClientConfiguration configuration = new ElasticsearchClientConfigurationFactory(settings, sslBundles).create();

        assertFalse(configuration.useSsl());
        verifyNoInteractions(sslBundles);
    }

    @Test
    void configuredSslBundleWithoutAvailableBundlesFails() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setSslBundle("search");

        assertThrows(IllegalStateException.class, () -> new ElasticsearchClientConfigurationFactory(settings, null).create());
    }

    @Test
    void basicAuthIsUsedWhenCredentialsAreComplete() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setUsername("user");
        settings.setPassword("secret");
        settings.setToken("token");

        ClientConfiguration configuration = create(settings);

        String expected = "Basic " + Base64.getEncoder().encodeToString("user:secret".getBytes());
        assertEquals(expected, configuration.getDefaultHeaders().getFirst("Authorization"));
        assertNull(configuration.getHeadersSupplier().get().getFirst("Authorization"));
    }

    @Test
    void incompleteCredentialsAreIgnored() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setUsername("user");

        ClientConfiguration configuration = create(settings);

        assertNull(configuration.getDefaultHeaders().getFirst("Authorization"));
        assertNull(configuration.getHeadersSupplier().get().getFirst("Authorization"));
    }

    @Test
    void bearerTokenIsUsedWhenThereAreNoCredentials() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setToken("abc");

        ClientConfiguration configuration = create(settings);

        assertNull(configuration.getDefaultHeaders().getFirst("Authorization"));
        assertEquals("Bearer abc", configuration.getHeadersSupplier().get().getFirst("Authorization"));
    }

    @Test
    void proxyIsAppliedOnlyWhenEnabledAndNotBlank() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setProxyString("proxy:3128");
        assertEquals(Optional.empty(), create(settings).getProxy());

        settings.setUseProxy(true);
        assertEquals(Optional.of("proxy:3128"), create(settings).getProxy());

        settings.setProxyString(" ");
        assertEquals(Optional.empty(), create(settings).getProxy());
    }

    @Test
    void timeoutsAreAppliedAndNonPositiveValuesFallBackToDefaults() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setConnectionTimeout(2500);
        settings.setSocketTimeout(45000);

        ClientConfiguration configured = create(settings);

        assertEquals(Duration.ofMillis(2500), configured.getConnectTimeout());
        assertEquals(Duration.ofMillis(45000), configured.getSocketTimeout());

        settings.setConnectionTimeout(0);
        settings.setSocketTimeout(-1);
        ClientConfiguration defaults = create(settings);

        assertEquals(Duration.ofMillis(co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_CONNECT_TIMEOUT_MILLIS), defaults.getConnectTimeout());
        assertEquals(Duration.ofMillis(org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.DEFAULT_SOCKET_TIMEOUT_MILLIS), defaults.getSocketTimeout());
    }

    @Test
    void httpClientUsesConfiguredIoThreadCount() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setIoThreadCount(7);
        HttpAsyncClientBuilder builder = mock(HttpAsyncClientBuilder.class, RETURNS_SELF);

        httpClientCallback(create(settings)).configure(builder);

        ArgumentCaptor<IOReactorConfig> captor = ArgumentCaptor.forClass(IOReactorConfig.class);
        verify(builder).setIOReactorConfig(captor.capture());
        assertEquals(7, captor.getValue().getIoThreadCount());
    }

    @Test
    void httpClientFallsBackToDefaultIoThreadCount() {
        TestConnectionSettings settings = new TestConnectionSettings();
        HttpAsyncClientBuilder builder = mock(HttpAsyncClientBuilder.class, RETURNS_SELF);

        httpClientCallback(create(settings)).configure(builder);

        ArgumentCaptor<IOReactorConfig> captor = ArgumentCaptor.forClass(IOReactorConfig.class);
        verify(builder).setIOReactorConfig(captor.capture());
        assertEquals(IOReactorConfig.DEFAULT.getIoThreadCount(), captor.getValue().getIoThreadCount());
    }

    @Test
    void mediaTypeShimRewritesJsonAndNdjsonHeaders() throws Exception {
        HttpRequestInterceptor interceptor = captureInterceptor(new TestConnectionSettings());

        BasicHttpRequest jsonRequest = new BasicHttpRequest("POST", "/_search");
        jsonRequest.setHeader("Accept", "application/vnd.elasticsearch+json; compatible-with=9");
        jsonRequest.setHeader("Content-Type", "application/vnd.elasticsearch+json; compatible-with=9");
        interceptor.process(jsonRequest, null, null);
        assertEquals("application/json", jsonRequest.getFirstHeader("Accept").getValue());
        assertEquals("application/json", jsonRequest.getFirstHeader("Content-Type").getValue());

        BasicHttpRequest bulkRequest = new BasicHttpRequest("POST", "/_bulk");
        bulkRequest.setHeader("Content-Type", "application/vnd.elasticsearch+x-ndjson; compatible-with=9");
        interceptor.process(bulkRequest, null, null);
        assertEquals("application/x-ndjson", bulkRequest.getFirstHeader("Content-Type").getValue());
    }

    @Test
    void mediaTypeShimSetsContentTypeForRequestsWithEntityButWithoutContentType() throws Exception {
        HttpRequestInterceptor interceptor = captureInterceptor(new TestConnectionSettings());

        BasicHttpRequest withEntity = new BasicHttpRequest("POST", "/_search");
        interceptor.process(withEntity, new StringAsyncEntityProducer("{}"), null);
        assertEquals("application/json", withEntity.getFirstHeader("Content-Type").getValue());

        BasicHttpRequest withoutEntity = new BasicHttpRequest("GET", "/");
        interceptor.process(withoutEntity, null, null);
        assertFalse(withoutEntity.containsHeader("Content-Type"));
        assertEquals("application/json", withoutEntity.getFirstHeader("Accept").getValue());
    }

    @Test
    void mediaTypeShimCanBeDisabled() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setUseGenericJsonMediaType(false);
        HttpAsyncClientBuilder builder = mock(HttpAsyncClientBuilder.class, RETURNS_SELF);

        httpClientCallback(create(settings)).configure(builder);

        verify(builder, never()).addRequestInterceptorLast(any(HttpRequestInterceptor.class));
    }

    @Test
    void connectionManagerUsesConfiguredPoolSizeAndTimeToLive() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setMaxConnections(50);
        settings.setDefaultMaxConnectionsPerHost(20);
        settings.setConnectionTtl(5);
        settings.setConnectionTtlUnit(TimeUnit.SECONDS);
        PoolingAsyncClientConnectionManagerBuilder builder = mock(PoolingAsyncClientConnectionManagerBuilder.class, RETURNS_SELF);

        connectionManagerCallback(create(settings)).configure(builder);

        verify(builder).setMaxConnTotal(50);
        verify(builder).setMaxConnPerRoute(20);
        verify(builder).setConnectionTimeToLive(TimeValue.of(5, TimeUnit.SECONDS));
    }

    @Test
    void connectionManagerFallsBackToDefaultsAndSkipsTimeToLiveWithoutUnit() {
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setMaxConnections(0);
        settings.setDefaultMaxConnectionsPerHost(0);
        settings.setConnectionTtl(5);
        PoolingAsyncClientConnectionManagerBuilder builder = mock(PoolingAsyncClientConnectionManagerBuilder.class, RETURNS_SELF);

        connectionManagerCallback(create(settings)).configure(builder);

        verify(builder).setMaxConnTotal(co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_MAX_CONN_TOTAL);
        verify(builder).setMaxConnPerRoute(co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_MAX_CONN_PER_ROUTE);
        verify(builder, never()).setConnectionTimeToLive(any(TimeValue.class));
    }

    private HttpRequestInterceptor captureInterceptor(TestConnectionSettings settings) {
        HttpAsyncClientBuilder builder = mock(HttpAsyncClientBuilder.class, RETURNS_SELF);
        httpClientCallback(create(settings)).configure(builder);
        ArgumentCaptor<HttpRequestInterceptor> captor = ArgumentCaptor.forClass(HttpRequestInterceptor.class);
        verify(builder).addRequestInterceptorLast(captor.capture());
        return captor.getValue();
    }

    private ClientConfiguration create(TestConnectionSettings settings) {
        return new ElasticsearchClientConfigurationFactory(settings, null).create();
    }

    private ElasticsearchHttpClientConfigurationCallback httpClientCallback(ClientConfiguration configuration) {
        return configuration.getClientConfigurers().stream()
                .filter(ElasticsearchHttpClientConfigurationCallback.class::isInstance)
                .map(ElasticsearchHttpClientConfigurationCallback.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private ElasticsearchConnectionManagerCallback connectionManagerCallback(ClientConfiguration configuration) {
        return configuration.getClientConfigurers().stream()
                .filter(ElasticsearchConnectionManagerCallback.class::isInstance)
                .map(ElasticsearchConnectionManagerCallback.class::cast)
                .findFirst()
                .orElseThrow();
    }
}
