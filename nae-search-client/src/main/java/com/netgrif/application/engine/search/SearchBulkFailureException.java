package com.netgrif.application.engine.search;

import org.springframework.data.elasticsearch.BulkFailureException;

import java.util.Map;

public class SearchBulkFailureException extends BulkFailureException {

    private final Map<Integer, FailureDetails> failuresByPosition;
    private final Map<Integer, String> failureReasonsByPosition;

    public SearchBulkFailureException(String message, Map<String, FailureDetails> failedDocuments, Map<Integer, FailureDetails> failuresByPosition) {
        this(message, failedDocuments, failuresByPosition, Map.of());
    }

    public SearchBulkFailureException(String message, Map<String, FailureDetails> failedDocuments, Map<Integer, FailureDetails> failuresByPosition,
                                      Map<Integer, String> failureReasonsByPosition) {
        super(message, failedDocuments);
        this.failuresByPosition = failuresByPosition;
        this.failureReasonsByPosition = Map.copyOf(failureReasonsByPosition);
    }

    public Map<Integer, FailureDetails> getFailuresByPosition() {
        return failuresByPosition;
    }

    public Map<Integer, String> getFailureReasonsByPosition() {
        return failureReasonsByPosition;
    }
}
