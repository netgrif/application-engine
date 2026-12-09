package com.netgrif.application.engine.search.parity;

import com.netgrif.application.engine.configuration.ElasticsearchConfiguration;
import com.netgrif.application.engine.configuration.OpenSearchClientConfiguration;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.opensearch.data.client.osc.OpenSearchTemplate;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NAE_PARITY_PHASE", matches = "es|os")
class NgramAnalyzerParityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ENGINE_SELECTOR = "netgrif.engine.data.search.engine";
    private static final String INDEX_PREFIX = "nae_ngram_parity_";
    private static final String ANALYSIS_RESOURCE = "ngram_analysis.json";
    private static final String INDEX_ANALYZER = "ngram_index_analyzer";
    private static final String SEARCH_ANALYZER = "ngram_search_analyzer";
    private static final String ANALYZED_TEXT = "Project Management";
    private static final String KEYWORD_QUERY_KEY = "keyword:Project Management";
    private static final int MAX_GRAM = 25;
    private static final Set<String> NGRAM_FIELDS = Set.of("title");
    private static final Set<String> EXPECTED_EDGE_NGRAMS = Set.of("pro", "proj", "project", "man", "manage", "management");
    private static final String EXPECTED_SHINGLE_PREFIX = "project m";
    private static final Map<String, String> DOCUMENTS = Map.of(
            "1", "Project Management",
            "2", "Príklad dokumentu",
            "3", "<b>Bold</b> text");
    private static final Map<String, List<String>> EXPECTED_MATCH_HITS = Map.of(
            "pro", List.of("1"),
            "proj", List.of("1"),
            "man", List.of("1"),
            "priklad", List.of("2"),
            "príklad", List.of("2"),
            "bold", List.of("3"),
            "b", List.of());

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private String phase;
    private String label;
    private String baseUrl;
    private String indexName;

    @BeforeEach
    void resolveConfiguration() {
        phase = System.getenv("NAE_PARITY_PHASE");
        label = NgramParityResult.requireValidLabel(environment("NAE_PARITY_LABEL", phase));
        baseUrl = stripTrailingSlash(elasticsearchPhase()
                ? environment("NAE_PARITY_ES_URL", "http://localhost:9210")
                : environment("NAE_PARITY_OS_URL", "http://localhost:9211"));
        indexName = INDEX_PREFIX + phase + "_" + UUID.randomUUID();
    }

    @AfterEach
    void deleteIndex() throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request("DELETE", "/" + indexName, null), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertTrue(isSuccess(response) || response.statusCode() == 404,
                () -> "Could not delete index " + indexName + ": " + response.statusCode() + " " + response.body());
    }

    @Test
    void ngramAnalyzersAndMappingBehaveAsExpectedOnTheSelectedEngine() {
        contextRunner().run(context -> {
            assertNull(context.getStartupFailure());
            ElasticsearchOperations operations = context.getBean(ElasticsearchOperations.class);
            Class<?> expectedTemplate = elasticsearchPhase() ? ElasticsearchTemplate.class : OpenSearchTemplate.class;
            assertInstanceOf(expectedTemplate, operations);

            createIndexWithAnalysis(operations);
            applyNgramFieldMappings(operations, indexName, NGRAM_FIELDS);
            assertNgramMappingApplied();

            List<String> tokens = analyzeWithIndexAnalyzer();
            indexDocuments();
            Map<String, List<String>> hits = searchAllQueries();

            JsonNode version = serverVersion();
            new NgramParityResult(
                    elasticsearchPhase() ? "elasticsearch" : "opensearch",
                    label,
                    textOrNull(version.path("number")),
                    textOrNull(version.path("distribution")),
                    tokens,
                    hits).writeTo(NgramParityResult.fileFor(label));

            assertExpectedTokens(tokens);
            assertExpectedHits(hits);
        });
    }

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(elasticsearchPhase() ? ElasticsearchConfiguration.class : OpenSearchClientConfiguration.class)
                .withPropertyValues(ENGINE_SELECTOR + "=" + (elasticsearchPhase() ? "elasticsearch" : "opensearch"))
                .withBean(DataConfigurationProperties.ElasticsearchProperties.class, this::connectionProperties);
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

    private void createIndexWithAnalysis(ElasticsearchOperations operations) throws IOException {
        Map<String, Object> settings = new HashMap<>();
        settings.put("number_of_shards", 1);
        settings.put("number_of_replicas", 0);
        settings.put("analysis", analysisSettings());
        assertTrue(operations.indexOps(IndexCoordinates.of(indexName)).create(Document.from(settings)));
    }

    private Map<String, Object> analysisSettings() throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(ANALYSIS_RESOURCE)) {
            assertNotNull(stream, "Missing test resource " + ANALYSIS_RESOURCE);
            return JSON.readValue(stream, new TypeReference<Map<String, Object>>() {
            });
        }
    }

    private void applyNgramFieldMappings(ElasticsearchOperations operations, String indexName, Set<String> fields) {
        for (String field : fields) {
            Document mapping = Document.parse("""
                    {"properties":{"%s":{"type":"text","analyzer":"%s","search_analyzer":"%s","fields":{"keyword":{"type":"keyword","ignore_above":256}}}}}
                    """.formatted(field, INDEX_ANALYZER, SEARCH_ANALYZER));
            assertTrue(operations.indexOps(IndexCoordinates.of(indexName)).putMapping(mapping));
        }
    }

    private void assertNgramMappingApplied() throws IOException, InterruptedException {
        JsonNode mappings = JSON.readTree(send("GET", "/" + indexName + "/_mapping", null)).path(indexName).path("mappings").path("properties");
        for (String field : NGRAM_FIELDS) {
            JsonNode mapped = mappings.path(field);
            assertEquals(INDEX_ANALYZER, mapped.path("analyzer").asString(), "analyzer of " + field);
            assertEquals(SEARCH_ANALYZER, mapped.path("search_analyzer").asString(), "search_analyzer of " + field);
            assertEquals("keyword", mapped.path("fields").path("keyword").path("type").asString(), "keyword sub-field of " + field);
        }
    }

    private List<String> analyzeWithIndexAnalyzer() throws IOException, InterruptedException {
        String body = JSON.writeValueAsString(Map.of("analyzer", INDEX_ANALYZER, "text", ANALYZED_TEXT));
        List<String> tokens = new ArrayList<>();
        for (JsonNode token : JSON.readTree(send("POST", "/" + indexName + "/_analyze", body)).path("tokens")) {
            tokens.add(token.path("token").asString());
        }
        Collections.sort(tokens);
        return tokens;
    }

    private void indexDocuments() throws IOException, InterruptedException {
        for (Map.Entry<String, String> document : DOCUMENTS.entrySet()) {
            send("PUT", "/" + indexName + "/_doc/" + document.getKey() + "?refresh=true",
                    JSON.writeValueAsString(Map.of("title", document.getValue())));
        }
    }

    private Map<String, List<String>> searchAllQueries() throws IOException, InterruptedException {
        Map<String, List<String>> hits = new LinkedHashMap<>();
        for (String query : EXPECTED_MATCH_HITS.keySet()) {
            hits.put(query, searchIds(Map.of("match", Map.of("title", query))));
        }
        hits.put(KEYWORD_QUERY_KEY, searchIds(Map.of("term", Map.of("title.keyword", ANALYZED_TEXT))));
        return hits;
    }

    private List<String> searchIds(Map<String, Object> query) throws IOException, InterruptedException {
        String body = JSON.writeValueAsString(Map.of("query", query));
        List<String> ids = new ArrayList<>();
        for (JsonNode hit : JSON.readTree(send("POST", "/" + indexName + "/_search", body)).path("hits").path("hits")) {
            ids.add(hit.path("_id").asString());
        }
        Collections.sort(ids);
        return ids;
    }

    private JsonNode serverVersion() throws IOException, InterruptedException {
        return JSON.readTree(send("GET", "/", null)).path("version");
    }

    private void assertExpectedTokens(List<String> tokens) {
        List<String> missing = EXPECTED_EDGE_NGRAMS.stream().filter(token -> !tokens.contains(token)).sorted().toList();
        assertTrue(missing.isEmpty(), () -> "Missing edge ngrams " + missing + " in " + tokens);
        assertTrue(tokens.stream().anyMatch(token -> token.startsWith(EXPECTED_SHINGLE_PREFIX)),
                () -> "No shingle-based token starting with '" + EXPECTED_SHINGLE_PREFIX + "' in " + tokens);
        List<String> tooLong = tokens.stream().filter(token -> token.length() > MAX_GRAM).toList();
        assertTrue(tooLong.isEmpty(), () -> "Tokens longer than " + MAX_GRAM + " characters: " + tooLong);
    }

    private void assertExpectedHits(Map<String, List<String>> hits) {
        EXPECTED_MATCH_HITS.forEach((query, expectedIds) -> assertEquals(expectedIds, hits.get(query), "match query '" + query + "'"));
        assertEquals(List.of("1"), hits.get(KEYWORD_QUERY_KEY), "term query on title.keyword");
    }

    private String send(String method, String path, String body) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(method, path, body), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertTrue(isSuccess(response), () -> method + " " + path + " -> " + response.statusCode() + " " + response.body());
        return response.body();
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

    private boolean elasticsearchPhase() {
        return "es".equals(phase);
    }

    private boolean credentialsConfigured() {
        return isNotBlank(System.getenv("NAE_PARITY_USER")) && isNotBlank(System.getenv("NAE_PARITY_PASSWORD"));
    }

    private static boolean isSuccess(HttpResponse<?> response) {
        return response.statusCode() >= 200 && response.statusCode() < 300;
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return isNotBlank(value) ? value : fallback;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String textOrNull(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node.asString();
    }
}
