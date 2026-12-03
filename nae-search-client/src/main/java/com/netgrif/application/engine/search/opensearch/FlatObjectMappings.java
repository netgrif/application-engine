package com.netgrif.application.engine.search.opensearch;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.elasticsearch.core.document.Document;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
public final class FlatObjectMappings {

    private static final String TYPE_KEY = "type";
    private static final String FLATTENED = "flattened";
    private static final String FLAT_OBJECT = "flat_object";
    private static final Set<String> DROPPED_PARAMETERS = Set.of(
            "index", "doc_values", "depth_limit", "eager_global_ordinals", "ignore_above",
            "index_options", "null_value", "similarity", "split_queries_on_whitespace");

    private FlatObjectMappings() {
    }

    public static Document replaceFlattened(Map<String, Object> mapping) {
        Document result = Document.create();
        mapping.forEach((key, value) -> result.put(key, replace(value)));
        return result;
    }

    private static Object replace(Object value) {
        if (value instanceof Map<?, ?> map) {
            return FLATTENED.equals(map.get(TYPE_KEY)) ? toFlatObject(map) : copy(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            list.forEach(item -> copy.add(replace(item)));
            return copy;
        }
        return value;
    }

    private static Map<String, Object> copy(Map<?, ?> map) {
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, value) -> copy.put(String.valueOf(key), replace(value)));
        return copy;
    }

    private static Map<String, Object> toFlatObject(Map<?, ?> flattened) {
        Map<String, Object> flatObject = new LinkedHashMap<>();
        flattened.forEach((key, value) -> {
            String parameter = String.valueOf(key);
            if (TYPE_KEY.equals(parameter)) {
                flatObject.put(TYPE_KEY, FLAT_OBJECT);
            } else if (DROPPED_PARAMETERS.contains(parameter)) {
                log.warn("Dropping mapping parameter [{}] of a flattened field because flat_object does not support it", parameter);
            } else {
                throw new IllegalArgumentException("Mapping parameter [" + parameter + "] of a flattened field has no flat_object equivalent");
            }
        });
        return flatObject;
    }
}
