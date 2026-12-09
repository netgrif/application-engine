package com.netgrif.application.engine.search.parity;

import com.netgrif.application.engine.configuration.ElasticsearchConfiguration;
import com.netgrif.application.engine.configuration.OpenSearchClientConfiguration;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import org.opensearch.data.client.osc.OpenSearchTemplate;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParityEngine {

    static final String ERROR_PREFIX = "ERROR:";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ENGINE_SELECTOR = "netgrif.engine.data.search.engine";

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final String phase;
    private final String label;
    private final String baseUrl;

    private ParityEngine(String phase, String label, String baseUrl) {
        this.phase = phase;
        this.label = label;
        this.baseUrl = baseUrl;
    }

    static ParityEngine fromEnvironment() {
        String phase = System.getenv("NAE_PARITY_PHASE");
        String label = NgramParityResult.requireValidLabel(environment("NAE_PARITY_LABEL", phase));
        String url = "es".equals(phase)
                ? environment("NAE_PARITY_ES_URL", "http://localhost:9210")
                : environment("NAE_PARITY_OS_URL", "http://localhost:9211");
        return new ParityEngine(phase, label, url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
    }

    static boolean isError(List<String> values) {
        return values.size() == 1 && values.get(0).startsWith(ERROR_PREFIX);
    }

    static boolean isSuccess(HttpResponse<?> response) {
        return response.statusCode() >= 200 && response.statusCode() < 300;
    }

    static String errorMarker(HttpResponse<String> response) {
        String type;
        try {
            type = JSON.readTree(response.body()).path("error").path("type").asString();
        } catch (JacksonException e) {
            type = "";
        }
        return ERROR_PREFIX + response.statusCode() + ":" + type;
    }

    String phase() {
        return phase;
    }

    String label() {
        return label;
    }

    boolean elasticsearch() {
        return "es".equals(phase);
    }

    String engineName() {
        return elasticsearch() ? "elasticsearch" : "opensearch";
    }

    Class<?> expectedTemplate() {
        return elasticsearch() ? ElasticsearchTemplate.class : OpenSearchTemplate.class;
    }

    ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(elasticsearch() ? ElasticsearchConfiguration.class : OpenSearchClientConfiguration.class)
                .withPropertyValues(ENGINE_SELECTOR + "=" + engineName())
                .withBean(DataConfigurationProperties.ElasticsearchProperties.class, this::connectionProperties);
    }

    HttpResponse<String> exchange(String method, String path, String body) throws IOException, InterruptedException {
        return http.send(request(method, path, body), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    String send(String method, String path, String body) throws IOException, InterruptedException {
        HttpResponse<String> response = exchange(method, path, body);
        assertTrue(isSuccess(response), () -> method + " " + path + " -> " + response.statusCode() + " " + response.body());
        return response.body();
    }

    Optional<String> deleteIndex(String indexName) throws IOException, InterruptedException {
        HttpResponse<String> response = exchange("DELETE", "/" + indexName, null);
        if (isSuccess(response) || response.statusCode() == 404) {
            return Optional.empty();
        }
        return Optional.of("Could not delete index " + indexName + ": " + response.statusCode() + " " + response.body());
    }

    String serverVersionNumber() throws IOException, InterruptedException {
        return textOrNull(serverVersion().path("number"));
    }

    String serverDistribution() throws IOException, InterruptedException {
        return textOrNull(serverVersion().path("distribution"));
    }

    private JsonNode serverVersion() throws IOException, InterruptedException {
        return JSON.readTree(send("GET", "/", null)).path("version");
    }

    private DataConfigurationProperties.ElasticsearchProperties connectionProperties() {
        URI uri = URI.create(baseUrl);
        boolean secure = "https".equals(uri.getScheme());
        int port = uri.getPort() != -1 ? uri.getPort() : secure ? 443 : 80;
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setUrl(List.of(uri.getHost() + ":" + port));
        properties.setSsl(secure);
        if (credentialsConfigured()) {
            properties.setUsername(System.getenv("NAE_PARITY_USER"));
            properties.setPassword(System.getenv("NAE_PARITY_PASSWORD"));
        }
        return properties;
    }

    private HttpRequest request(String method, String path, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json");
        if (credentialsConfigured()) {
            String credentials = System.getenv("NAE_PARITY_USER") + ":" + System.getenv("NAE_PARITY_PASSWORD");
            builder.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }
        if (body == null) {
            return builder.method(method, HttpRequest.BodyPublishers.noBody()).build();
        }
        return builder.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
    }

    private static boolean credentialsConfigured() {
        return isNotBlank(System.getenv("NAE_PARITY_USER")) && isNotBlank(System.getenv("NAE_PARITY_PASSWORD"));
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return isNotBlank(value) ? value : fallback;
    }

    private static String textOrNull(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node.asString();
    }
}
