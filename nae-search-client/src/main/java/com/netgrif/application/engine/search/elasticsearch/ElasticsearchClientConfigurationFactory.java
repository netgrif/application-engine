package com.netgrif.application.engine.search.elasticsearch;

import com.netgrif.application.engine.search.SearchConnectionSettings;
import com.netgrif.application.engine.search.SearchConnectionSupport;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.reactor.IOReactorConfig;
import org.apache.hc.core5.util.TimeValue;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.support.HttpHeaders;

import java.time.Duration;

import static co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_CONNECT_TIMEOUT_MILLIS;
import static co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_MAX_CONN_PER_ROUTE;
import static co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder.DEFAULT_MAX_CONN_TOTAL;
import static org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.DEFAULT_SOCKET_TIMEOUT_MILLIS;
import static org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.ElasticsearchConnectionManagerCallback;
import static org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients.ElasticsearchHttpClientConfigurationCallback;

@Slf4j
public class ElasticsearchClientConfigurationFactory {

    private static final String ACCEPT_HEADER = "Accept";
    private static final String CONTENT_TYPE_HEADER = "Content-Type";
    private static final String GENERIC_JSON_MEDIA_TYPE = "application/json";
    private static final String GENERIC_NDJSON_MEDIA_TYPE = "application/x-ndjson";
    private static final String NDJSON_MEDIA_TYPE_SUFFIX = "x-ndjson";

    private final SearchConnectionSettings settings;
    private final SearchConnectionSupport support;

    public ElasticsearchClientConfigurationFactory(SearchConnectionSettings settings, SslBundles sslBundles) {
        this.settings = settings;
        this.support = new SearchConnectionSupport(settings, sslBundles);
    }

    public ClientConfiguration create() {
        ClientConfiguration.MaybeSecureClientConfigurationBuilder client = ClientConfiguration.builder()
                .connectedTo(support.sanitizedUrls().toArray(String[]::new));
        ClientConfiguration.TerminalClientConfigurationBuilder clientBuilder = client;

        if (support.hasSslBundle()) {
            clientBuilder = client.usingSsl(support.createSslContext());
        } else if (settings.isSsl()) {
            clientBuilder = client.usingSsl();
        }
        if (support.hasCredentials()) {
            clientBuilder = clientBuilder.withBasicAuth(settings.getUsername(), settings.getPassword());
        } else if (support.hasToken()) {
            clientBuilder.withHeaders(() -> {
                HttpHeaders headers = new HttpHeaders();
                headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + settings.getToken());
                return headers;
            });
        }

        support.proxy().ifPresent(clientBuilder::withProxy);

        clientBuilder.withClientConfigurer(ElasticsearchHttpClientConfigurationCallback.from(this::configureHttpAsyncClientBuilder))
                .withClientConfigurer(ElasticsearchConnectionManagerCallback.from(this::configureConnectionManager));

        long connectionTimeout = support.connectionTimeoutMillis(DEFAULT_CONNECT_TIMEOUT_MILLIS);
        long socketTimeout = support.socketTimeoutMillis(DEFAULT_SOCKET_TIMEOUT_MILLIS);

        clientBuilder.withConnectTimeout(Duration.ofMillis(connectionTimeout))
                .withSocketTimeout(Duration.ofMillis(socketTimeout));

        log.debug("ES HTTP client: ioThreads={}, maxTotal={}, maxPerRoute={}, connectTimeoutMs={}, socketTimeoutMs={}, ttl={} {}, proxy={}",
                settings.getIoThreadCount(), settings.getMaxConnections(), settings.getDefaultMaxConnectionsPerHost(), connectionTimeout, socketTimeout,
                settings.getConnectionTtl(), settings.getConnectionTtlUnit(), settings.isUseProxy());

        return clientBuilder.build();
    }

    private HttpAsyncClientBuilder configureHttpAsyncClientBuilder(HttpAsyncClientBuilder httpAsyncClientBuilder) {
        int threadCount = settings.getIoThreadCount();

        if (threadCount <= 0) {
            threadCount = IOReactorConfig.DEFAULT.getIoThreadCount();
        }

        IOReactorConfig config = IOReactorConfig.custom()
                .setIoThreadCount(threadCount)
                .build();

        httpAsyncClientBuilder.setIOReactorConfig(config);

        if (settings.isUseGenericJsonMediaType()) {
            httpAsyncClientBuilder.addRequestInterceptorLast((request, entity, context) -> {
                request.setHeader(ACCEPT_HEADER, GENERIC_JSON_MEDIA_TYPE);
                if (request.containsHeader(CONTENT_TYPE_HEADER)) {
                    String contentType = request.getFirstHeader(CONTENT_TYPE_HEADER).getValue();
                    request.setHeader(CONTENT_TYPE_HEADER, contentType.contains(NDJSON_MEDIA_TYPE_SUFFIX)
                            ? GENERIC_NDJSON_MEDIA_TYPE
                            : GENERIC_JSON_MEDIA_TYPE);
                } else if (entity != null) {
                    request.setHeader(CONTENT_TYPE_HEADER, GENERIC_JSON_MEDIA_TYPE);
                }
            });
        }

        return httpAsyncClientBuilder;
    }

    private PoolingAsyncClientConnectionManagerBuilder configureConnectionManager(
            PoolingAsyncClientConnectionManagerBuilder connectionManagerBuilder) {
        int maxPerRoute = settings.getDefaultMaxConnectionsPerHost();
        int maxTotal = settings.getMaxConnections();

        connectionManagerBuilder
                .setMaxConnPerRoute(maxPerRoute > 0 ? maxPerRoute : DEFAULT_MAX_CONN_PER_ROUTE)
                .setMaxConnTotal(maxTotal > 0 ? maxTotal : DEFAULT_MAX_CONN_TOTAL);

        if (settings.getConnectionTtl() > 0 && settings.getConnectionTtlUnit() != null) {
            connectionManagerBuilder.setConnectionTimeToLive(TimeValue.of(
                    settings.getConnectionTtl(),
                    settings.getConnectionTtlUnit()));
        }

        return connectionManagerBuilder;
    }

}
