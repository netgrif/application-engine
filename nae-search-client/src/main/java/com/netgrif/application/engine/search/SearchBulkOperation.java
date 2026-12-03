package com.netgrif.application.engine.search;

import java.util.Map;

public record SearchBulkOperation(Action action, String index, String id, Map<String, Object> document) {

    public enum Action {
        INDEX,
        UPDATE,
        UPSERT,
        DELETE
    }

    public static SearchBulkOperation index(String index, String id, Map<String, Object> document) {
        return new SearchBulkOperation(Action.INDEX, index, id, document);
    }

    public static SearchBulkOperation update(String index, String id, Map<String, Object> document) {
        return new SearchBulkOperation(Action.UPDATE, index, id, document);
    }

    public static SearchBulkOperation upsert(String index, String id, Map<String, Object> document) {
        return new SearchBulkOperation(Action.UPSERT, index, id, document);
    }

    public static SearchBulkOperation delete(String index, String id) {
        return new SearchBulkOperation(Action.DELETE, index, id, null);
    }

    @Override
    public String toString() {
        return "SearchBulkOperation[action=" + action + ", index=" + index + ", id=" + id + "]";
    }
}
