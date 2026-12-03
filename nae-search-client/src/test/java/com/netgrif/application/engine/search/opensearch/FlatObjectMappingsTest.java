package com.netgrif.application.engine.search.opensearch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.elasticsearch.core.document.Document;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlatObjectMappingsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void rewritesTopLevelFlattenedProperty() {
        assertRewrite(
                "{\"properties\":{\"actors\":{\"type\":\"flattened\"},\"title\":{\"type\":\"keyword\"}}}",
                "{\"properties\":{\"actors\":{\"type\":\"flat_object\"},\"title\":{\"type\":\"keyword\"}}}");
    }

    @Test
    void rewritesNestedFlattenedProperties() {
        assertRewrite(
                "{\"properties\":{\"dataSet\":{\"type\":\"object\",\"properties\":{\"inner\":{\"type\":\"nested\",\"properties\":{\"deep\":{\"type\":\"flattened\"}}}}}}}",
                "{\"properties\":{\"dataSet\":{\"type\":\"object\",\"properties\":{\"inner\":{\"type\":\"nested\",\"properties\":{\"deep\":{\"type\":\"flat_object\"}}}}}}}");
    }

    @Test
    void rewritesMultiFields() {
        assertRewrite(
                "{\"properties\":{\"name\":{\"type\":\"text\",\"fields\":{\"raw\":{\"type\":\"flattened\"},\"keyword\":{\"type\":\"keyword\"}}}}}",
                "{\"properties\":{\"name\":{\"type\":\"text\",\"fields\":{\"raw\":{\"type\":\"flat_object\"},\"keyword\":{\"type\":\"keyword\"}}}}}");
    }

    @Test
    void rewritesFlattenedInsideArrays() {
        assertRewrite(
                "{\"dynamic_templates\":[{\"flat\":{\"mapping\":{\"type\":\"flattened\"}}},{\"other\":{\"mapping\":{\"type\":\"keyword\"}}}]}",
                "{\"dynamic_templates\":[{\"flat\":{\"mapping\":{\"type\":\"flat_object\"}}},{\"other\":{\"mapping\":{\"type\":\"keyword\"}}}]}");
    }

    @Test
    void leavesEverythingElseIdentical() {
        String untouched = "{\"date_detection\":false,\"properties\":{\"title\":{\"type\":\"text\",\"analyzer\":\"standard\",\"boost\":2.0},"
                + "\"created\":{\"type\":\"date\",\"format\":\"date_hour_minute_second_millis\"},\"flag\":{\"type\":\"boolean\"},\"count\":{\"type\":\"long\",\"ignore_malformed\":true}}}";

        assertRewrite(untouched, untouched);
    }

    @Test
    void doesNotTreatAFieldNamedTypeOrFlattenedAsAFieldType() {
        assertRewrite(
                "{\"properties\":{\"type\":{\"type\":\"keyword\"},\"flattened\":{\"type\":\"keyword\"},\"real\":{\"type\":\"flattened\"}}}",
                "{\"properties\":{\"type\":{\"type\":\"keyword\"},\"flattened\":{\"type\":\"keyword\"},\"real\":{\"type\":\"flat_object\"}}}");
    }

    @ParameterizedTest
    @CsvSource({
            "index, false",
            "doc_values, true",
            "depth_limit, 20",
            "eager_global_ordinals, true",
            "ignore_above, 256",
            "index_options, \"docs\"",
            "null_value, \"none\"",
            "similarity, \"boolean\"",
            "split_queries_on_whitespace, true"
    })
    void dropsParametersThatFlatObjectDoesNotSupportInEveryPosition(String parameter, String value) {
        String field = "{\"type\":\"flattened\",\"" + parameter + "\":" + value + "}";
        String flatObject = "{\"type\":\"flat_object\"}";

        assertRewrite("{\"properties\":{\"a\":" + field + "}}", "{\"properties\":{\"a\":" + flatObject + "}}");
        assertRewrite("{\"properties\":{\"o\":{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"nested\",\"properties\":{\"a\":" + field + "}}}}}}",
                "{\"properties\":{\"o\":{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"nested\",\"properties\":{\"a\":" + flatObject + "}}}}}}");
        assertRewrite("{\"dynamic_templates\":[{\"t\":{\"match\":\"*_map\",\"mapping\":" + field + "}}]}",
                "{\"dynamic_templates\":[{\"t\":{\"match\":\"*_map\",\"mapping\":" + flatObject + "}}]}");
    }

    @Test
    void dropsAllParametersAtOnceAndKeepsParametersOfOtherTypes() {
        assertRewrite(
                "{\"properties\":{\"a\":{\"type\":\"flattened\",\"index\":false,\"ignore_above\":10},\"k\":{\"type\":\"keyword\",\"index\":false,\"ignore_above\":10}}}",
                "{\"properties\":{\"a\":{\"type\":\"flat_object\"},\"k\":{\"type\":\"keyword\",\"index\":false,\"ignore_above\":10}}}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"fields", "copy_to", "store", "boost", "analyzer", "unknown_parameter"})
    void failsFastOnParametersWithoutFlatObjectEquivalent(String parameter) {
        Map<String, Object> input = JSON.readValue("{\"properties\":{\"a\":{\"type\":\"flattened\",\"" + parameter + "\":1}}}", Map.class);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> FlatObjectMappings.replaceFlattened(input));

        assertTrue(exception.getMessage().contains("[" + parameter + "]"));
        assertTrue(exception.getMessage().contains("flat_object"));
    }

    @Test
    void rewritesPermissionsActorsAndActorRefsAndKeepsOtherFields() {
        assertRewrite(
                "{\"properties\":{\"permissions\":{\"type\":\"flattened\"},\"actors\":{\"type\":\"flattened\"},\"actorRefs\":{\"type\":\"flattened\"},"
                        + "\"title\":{\"type\":\"keyword\"},\"dataSet\":{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"text\"}}}}}",
                "{\"properties\":{\"permissions\":{\"type\":\"flat_object\"},\"actors\":{\"type\":\"flat_object\"},\"actorRefs\":{\"type\":\"flat_object\"},"
                        + "\"title\":{\"type\":\"keyword\"},\"dataSet\":{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"text\"}}}}}");
    }

    @Test
    void emptyMappingResultsInEmptyDocument() {
        assertTrue(FlatObjectMappings.replaceFlattened(Map.of()).isEmpty());
    }

    @Test
    void doesNotModifyTheInputMapping() {
        Map<String, Object> input = Map.of("properties", Map.of("actors", Map.of("type", "flattened")));

        Document result = FlatObjectMappings.replaceFlattened(input);

        assertNotSame(input, result);
        assertEquals(Map.of("properties", Map.of("actors", Map.of("type", "flattened"))), input);
        assertEquals(Map.of("properties", Map.of("actors", Map.of("type", "flat_object"))), result);
    }

    @Test
    void resultIsAMutableDocumentSoMappingSettingsCanBeMergedIntoIt() {
        Document result = FlatObjectMappings.replaceFlattened(Map.of("properties", List.of()));

        result.put("date_detection", false);

        assertTrue(result.containsKey("date_detection"));
    }

    private void assertRewrite(String inputJson, String expectedJson) {
        Map<String, Object> input = JSON.readValue(inputJson, Map.class);

        Document result = FlatObjectMappings.replaceFlattened(input);

        JsonNode expected = JSON.readTree(expectedJson);
        assertEquals(expected, JSON.valueToTree(result));
    }
}
