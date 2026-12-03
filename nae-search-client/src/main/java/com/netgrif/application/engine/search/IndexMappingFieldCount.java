package com.netgrif.application.engine.search;

import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class IndexMappingFieldCount {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private IndexMappingFieldCount() {
    }

    public static long fromResponse(String index, String response) {
        JsonNode mappings;
        try {
            mappings = JSON.readTree(response).path(index).path("mappings");
        } catch (RuntimeException e) {
            throw new DataAccessResourceFailureException("Search server returned an unreadable mapping response");
        }
        if (!mappings.isObject()) {
            throw new DataAccessResourceFailureException("Search server returned no mapping for the requested index");
        }
        return count(mappings.path("properties")) + mappings.path("runtime").size();
    }

    private static long count(JsonNode fields) {
        long count = 0;
        for (JsonNode field : fields) {
            count += 1 + count(field.path("properties")) + count(field.path("fields"));
        }
        return count;
    }
}
