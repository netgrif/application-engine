package com.netgrif.application.engine.search.parity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NAE_PARITY_PHASE", matches = "es|os")
class AnalyzerProfilesParityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String INDEX_PREFIX = "nae_ngram_parity_profiles_";
    private static final String INDEX_ANALYZER = "ngram_index_analyzer";
    private static final String SEARCH_ANALYZER = "ngram_search_analyzer";
    private static final String TOKEN_KEY_SEPARATOR = " :: ";

    private static final List<String> SAMPLE_TEXTS = List.of(
            "Project Management",
            "Příklad dokumentu",
            "<b>Bold</b> text",
            "Running runners RUN",
            "O'Neil's e-mail: john.doe@example.com",
            "ŽLUŤOUČKÝ kůň úpěl ďábelské ódy",
            "12345 ABC-678",
            "Ctrl+C / Ctrl+V",
            "straße Müller");
    private static final List<String> NGRAM_SAMPLE_TEXTS = List.of("Project Management", "Příklad");
    private static final List<String> QUERIES = List.of(
            "project", "pro", "priklad", "příklad", "bold", "runners", "running",
            "o'neil", "john.doe@example.com", "kon", "strasse", "ctrl");

    private static final List<Profile> PROFILES = List.of(
            new Profile("ngram_analysis", "ngram_analysis.json", true, ngramProfileAnalyzedTexts()),
            new Profile("default_analyzer", "elastic/default_analyzer.json", false, analyzedTexts("default", "default_search")),
            new Profile("default_analyzer_ngram", "elastic/default_analyzer_ngram.json", false, analyzedTexts("default")));

    private final List<String> createdIndices = new ArrayList<>();
    private ParityEngine engine;

    @BeforeEach
    void resolveEngine() {
        engine = ParityEngine.fromEnvironment();
    }

    @AfterEach
    void deleteIndices() throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String indexName : createdIndices) {
            engine.deleteIndex(indexName).ifPresent(failures::add);
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    @Test
    void analyzersTokenizeAndSearchOnEveryAnalysisProfile() {
        engine.contextRunner().run(context -> {
            assertNull(context.getStartupFailure());
            ElasticsearchOperations operations = context.getBean(ElasticsearchOperations.class);
            Class<?> expectedTemplate = engine.expectedTemplate();
            assertInstanceOf(expectedTemplate, operations);

            Map<String, AnalyzerProfilesResult.ProfileOutcome> outcomes = new LinkedHashMap<>();
            for (Profile profile : PROFILES) {
                outcomes.put(profile.name(), runProfile(operations, profile));
            }

            new AnalyzerProfilesResult(
                    engine.engineName(),
                    engine.label(),
                    engine.serverVersionNumber(),
                    engine.serverDistribution(),
                    outcomes).writeTo(AnalyzerProfilesResult.fileFor(engine.label()));

            assertEveryAnalyzerAndQueryWorked(outcomes);
        });
    }

    private AnalyzerProfilesResult.ProfileOutcome runProfile(ElasticsearchOperations operations, Profile profile) throws IOException, InterruptedException {
        String indexName = createIndex(operations, profile);
        applyMappings(operations, indexName, profile.ngramDescription());
        indexDocuments(indexName, profile.ngramDescription());

        Map<String, List<String>> tokens = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> analyzed : profile.analyzedTexts().entrySet()) {
            for (String text : analyzed.getValue()) {
                tokens.put(analyzed.getKey() + TOKEN_KEY_SEPARATOR + text, analyze(indexName, analyzed.getKey(), text));
            }
        }
        return new AnalyzerProfilesResult.ProfileOutcome(tokens, searchAllQueries(indexName));
    }

    private String createIndex(ElasticsearchOperations operations, Profile profile) throws IOException {
        String indexName = INDEX_PREFIX + engine.phase() + "_" + profile.name() + "_" + UUID.randomUUID();
        createdIndices.add(indexName);
        Map<String, Object> settings = new HashMap<>();
        settings.put("number_of_shards", 1);
        settings.put("number_of_replicas", 0);
        settings.put("analysis", analysisSettings(profile.analysisResource()));
        assertTrue(operations.indexOps(IndexCoordinates.of(indexName)).create(Document.from(settings)));
        return indexName;
    }

    private Map<String, Object> analysisSettings(String resource) throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, "Missing classpath resource " + resource);
            return JSON.readValue(stream, new TypeReference<Map<String, Object>>() {
            });
        }
    }

    private void applyMappings(ElasticsearchOperations operations, String indexName, boolean ngramDescription) {
        Map<String, Object> keywordSubField = Map.of("keyword", Map.of("type", "keyword", "ignore_above", 256));
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("title", Map.of("type", "text", "fields", keywordSubField));
        if (ngramDescription) {
            properties.put("description", Map.of(
                    "type", "text",
                    "analyzer", INDEX_ANALYZER,
                    "search_analyzer", SEARCH_ANALYZER,
                    "fields", keywordSubField));
        }
        Document mapping = Document.parse(JSON.writeValueAsString(Map.of("properties", properties)));
        assertTrue(operations.indexOps(IndexCoordinates.of(indexName)).putMapping(mapping));
    }

    private void indexDocuments(String indexName, boolean withDescription) throws IOException, InterruptedException {
        for (int i = 0; i < SAMPLE_TEXTS.size(); i++) {
            String text = SAMPLE_TEXTS.get(i);
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("title", text);
            if (withDescription) {
                source.put("description", text);
            }
            engine.send("PUT", "/" + indexName + "/_doc/" + (i + 1) + "?refresh=true", JSON.writeValueAsString(source));
        }
    }

    private List<String> analyze(String indexName, String analyzer, String text) throws IOException, InterruptedException {
        String body = JSON.writeValueAsString(Map.of("analyzer", analyzer, "text", text));
        HttpResponse<String> response = engine.exchange("POST", "/" + indexName + "/_analyze", body);
        if (!ParityEngine.isSuccess(response)) {
            return List.of(ParityEngine.errorMarker(response));
        }
        List<String> tokens = new ArrayList<>();
        for (JsonNode token : JSON.readTree(response.body()).path("tokens")) {
            tokens.add(token.path("token").asString() + "@" + token.path("position"));
        }
        return tokens;
    }

    private Map<String, List<String>> searchAllQueries(String indexName) throws IOException, InterruptedException {
        Map<String, List<String>> hits = new LinkedHashMap<>();
        for (String query : QUERIES) {
            hits.put("match:" + query, searchIds(indexName, Map.of("match", Map.of("title", query))));
            hits.put("query_string[title]:" + query,
                    searchIds(indexName, Map.of("query_string", Map.of("query", query, "default_field", "title"))));
            hits.put("query_string[*,lenient]:" + query,
                    searchIds(indexName, Map.of("query_string", Map.of("query", query, "lenient", true))));
        }
        return hits;
    }

    private List<String> searchIds(String indexName, Map<String, Object> query) throws IOException, InterruptedException {
        String body = JSON.writeValueAsString(Map.of("size", 100, "query", query));
        HttpResponse<String> response = engine.exchange("POST", "/" + indexName + "/_search", body);
        if (!ParityEngine.isSuccess(response)) {
            return List.of(ParityEngine.errorMarker(response));
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode hit : JSON.readTree(response.body()).path("hits").path("hits")) {
            ids.add(hit.path("_id").asString());
        }
        Collections.sort(ids);
        return ids;
    }

    private void assertEveryAnalyzerAndQueryWorked(Map<String, AnalyzerProfilesResult.ProfileOutcome> outcomes) {
        List<String> problems = new ArrayList<>();
        outcomes.forEach((profile, outcome) -> {
            outcome.tokens().forEach((key, tokens) -> {
                if (tokens.isEmpty() || ParityEngine.isError(tokens)) {
                    problems.add(profile + " | analyze " + key + " -> " + tokens);
                }
            });
            outcome.hits().forEach((query, ids) -> {
                if (ParityEngine.isError(ids)) {
                    problems.add(profile + " | search " + query + " -> " + ids);
                }
            });
        });
        assertTrue(problems.isEmpty(), () -> problems.size() + " analyzers or queries failed:\n" + String.join("\n", problems));
    }

    private static Map<String, List<String>> analyzedTexts(String... analyzers) {
        Map<String, List<String>> analyzedTexts = new LinkedHashMap<>();
        for (String analyzer : analyzers) {
            analyzedTexts.put(analyzer, SAMPLE_TEXTS);
        }
        return analyzedTexts;
    }

    private static Map<String, List<String>> ngramProfileAnalyzedTexts() {
        Map<String, List<String>> analyzedTexts = analyzedTexts("default", "default_search");
        analyzedTexts.put(INDEX_ANALYZER, NGRAM_SAMPLE_TEXTS);
        analyzedTexts.put(SEARCH_ANALYZER, NGRAM_SAMPLE_TEXTS);
        return analyzedTexts;
    }

    private record Profile(String name, String analysisResource, boolean ngramDescription, Map<String, List<String>> analyzedTexts) {
    }
}
