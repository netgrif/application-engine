package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticCase;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticTask;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.search.SearchEngineOperations;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.elasticsearch.core.document.Document;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class OpenSearchMappingTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FLATTENED = "\"type\":\"flattened\"";
    private static final String FLAT_OBJECT = "\"type\":\"flat_object\"";

    static Stream<Arguments> documents() {
        return Stream.of(
                Arguments.of(ElasticCase.class, "golden/mapping/elastic-case.json", 3),
                Arguments.of(ElasticTask.class, "golden/mapping/elastic-task.json", 3),
                Arguments.of(ElasticPetriNet.class, "golden/mapping/elastic-petri-net.json", 0));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("documents")
    void openSearchMappingEqualsTheElasticsearchGoldenMappingWithFlatObjectInsteadOfFlattened(Class<?> documentType, String goldenResource, int flattenedFields) throws IOException {
        String elasticsearchMapping = JSON.writeValueAsString(JSON.readTree(readResource(goldenResource)));
        assertEquals(flattenedFields, occurrences(elasticsearchMapping, FLATTENED));
        JsonNode expected = JSON.readTree(elasticsearchMapping.replace(FLATTENED, FLAT_OBJECT));

        new ApplicationContextRunner()
                .withUserConfiguration(OpenSearchClientConfiguration.class)
                .withPropertyValues("netgrif.engine.data.search.engine=opensearch")
                .withBean(DataConfigurationProperties.ElasticsearchProperties.class, DataConfigurationProperties.ElasticsearchProperties::new)
                .withBean("elasticPetriNetIndex", String.class, () -> "petri-net-index")
                .withBean("elasticCaseIndex", String.class, () -> "case-index")
                .withBean("elasticTaskIndex", String.class, () -> "task-index")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    Document mapping = context.getBean(SearchEngineOperations.class).createMapping(documentType);

                    String openSearchMapping = JSON.writeValueAsString(mapping);
                    assertFalse(openSearchMapping.contains(FLATTENED));
                    assertEquals(flattenedFields, occurrences(openSearchMapping, FLAT_OBJECT));
                    assertEquals(expected, JSON.readTree(openSearchMapping));
                });
    }

    private int occurrences(String text, String fragment) {
        return text.split(java.util.regex.Pattern.quote(fragment), -1).length - 1;
    }

    private String readResource(String resource) throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
