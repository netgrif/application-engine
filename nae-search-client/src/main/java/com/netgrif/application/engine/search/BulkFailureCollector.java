package com.netgrif.application.engine.search;

import org.springframework.data.elasticsearch.BulkFailureException;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BulkFailureCollector {

    private final Map<String, BulkFailureException.FailureDetails> failedDocuments = new LinkedHashMap<>();
    private final Map<Integer, BulkFailureException.FailureDetails> failuresByPosition = new LinkedHashMap<>();
    private final Map<Integer, String> failureReasonsByPosition = new LinkedHashMap<>();

    public void add(int position, String id, int status, String errorType) {
        add(position, id, status, errorType, null);
    }

    public void add(int position, String id, int status, String errorType, String reason) {
        BulkFailureException.FailureDetails details = new BulkFailureException.FailureDetails(status, SearchFailureDiagnostics.errorCategory(errorType));
        failedDocuments.put(uniqueKey(String.valueOf(id)), details);
        failuresByPosition.put(position, details);
        if (reason != null) {
            failureReasonsByPosition.put(position, reason);
        }
    }

    public void throwIfAny() {
        if (!failedDocuments.isEmpty()) {
            throw new SearchBulkFailureException("Bulk operation has " + failedDocuments.size() + " failed items", failedDocuments, failuresByPosition, failureReasonsByPosition);
        }
    }

    private String uniqueKey(String id) {
        String key = id;
        for (int occurrence = 2; failedDocuments.containsKey(key); occurrence++) {
            key = id + "#" + occurrence;
        }
        return key;
    }
}
