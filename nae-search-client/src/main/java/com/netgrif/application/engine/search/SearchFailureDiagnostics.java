package com.netgrif.application.engine.search;

import org.springframework.data.elasticsearch.BulkFailureException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SearchFailureDiagnostics {

    private static final int MAX_LENGTH = 512;
    private static final Pattern FIELD_LIMIT = Pattern.compile("(?i)Limit of total fields \\[\\d+\\] (?:in index \\[[^\\]]*\\] )?has been exceeded(?: while adding new fields \\[\\d+\\])?");

    private SearchFailureDiagnostics() {
    }

    public static String describe(SearchBulkOperation operation, BulkFailureException.FailureDetails details, String reason) {
        return "action=" + bounded(operation.action().name()) + " index=" + bounded(operation.index()) + " id=" + bounded(operation.id())
                + " status=" + details.status() + " type=" + errorCategory(details.errorMessage()) + " reason=" + safeReason(reason);
    }

    public static List<String> describeAll(List<SearchBulkOperation> operations, SearchBulkFailureException exception, int limit) {
        Map<Integer, BulkFailureException.FailureDetails> failures = exception.getFailuresByPosition();
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Integer, BulkFailureException.FailureDetails> failure : failures.entrySet()) {
            if (lines.size() == limit) {
                break;
            }
            lines.add(describePosition(operations, failure.getKey(), failure.getValue(), exception.getFailureReasonsByPosition().get(failure.getKey())));
        }
        if (failures.size() > limit) {
            lines.add("... and " + (failures.size() - limit) + " more failed items");
        }
        return lines;
    }

    private static String describePosition(List<SearchBulkOperation> operations, int position, BulkFailureException.FailureDetails details, String reason) {
        if (position < 0 || position >= operations.size()) {
            return "position=" + position + " status=" + details.status() + " type=" + errorCategory(details.errorMessage()) + " reason=" + safeReason(reason);
        }
        return describe(operations.get(position), details, reason);
    }

    public static String errorCategory(String errorType) {
        return switch (errorType == null ? "" : errorType) {
            case "mapping", "mapper_parsing_exception", "document_parsing_exception", "strict_dynamic_mapping_exception", "mapping_exception" -> "mapping";
            case "parse", "parsing_exception", "parse_exception", "x_content_parse_exception" -> "parse";
            case "illegal_argument", "illegal_argument_exception" -> "illegal_argument";
            case "version_conflict", "version_conflict_engine_exception" -> "version_conflict";
            case "resource_or_timeout", "es_rejected_execution_exception", "rejected_execution_exception",
                 "unavailable_shards_exception", "index_not_found_exception", "timeout_exception",
                 "receive_timeout_transport_exception", "cluster_block_exception", "DataAccessResourceFailureException" -> "resource_or_timeout";
            default -> "unknown";
        };
    }

    public static String safeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "unavailable";
        }
        String singleLine = reason.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
        Matcher limit = FIELD_LIMIT.matcher(singleLine);
        if (limit.find()) {
            return bounded(limit.group().replaceAll("(?i)in index \\[[^\\]]*\\] ", ""));
        }
        String lower = singleLine.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("failed to parse field")) {
            return "failed to parse field (field and value details redacted)";
        }
        if (lower.contains("object mapping for") && lower.contains("concrete value")) {
            return "object mapping expected an object but found a concrete value";
        }
        if (lower.contains("field name") || lower.contains("field must not start or end with")) {
            return "invalid field name (name details redacted)";
        }
        if (lower.contains("document missing")) {
            return "document missing";
        }
        return "server reason redacted (may contain document values)";
    }

    public static String bounded(String text) {
        if (text == null) {
            return "unavailable";
        }
        String singleLine = text.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
        return singleLine.length() <= MAX_LENGTH ? singleLine : singleLine.substring(0, MAX_LENGTH - 3) + "...";
    }
}
