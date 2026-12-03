package com.netgrif.application.engine.search;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SearchFailureDiagnosticsTest {

    @Test
    void recognisedErrorTypesMapToStableIdempotentCategories() {
        java.util.Map.of(
                "mapper_parsing_exception", "mapping",
                "parse_exception", "parse",
                "illegal_argument_exception", "illegal_argument",
                "version_conflict_engine_exception", "version_conflict",
                "es_rejected_execution_exception", "resource_or_timeout",
                "document_missing_exception", "unknown").forEach((type, category) -> {
                    assertEquals(category, SearchFailureDiagnostics.errorCategory(type));
                    assertEquals(category, SearchFailureDiagnostics.errorCategory(category));
                });
        assertEquals("unknown", SearchFailureDiagnostics.errorCategory(null));
        assertEquals("unknown", SearchFailureDiagnostics.errorCategory(""));
        assertEquals("unknown", SearchFailureDiagnostics.errorCategory("mapper_parsing_exception" + "x".repeat(10000)));
    }

    @Test
    void arbitraryErrorTypesAreRedactedEvenForFailuresFromOtherProviders() {
        var details = new org.springframework.data.elasticsearch.BulkFailureException.FailureDetails(400, "SENSITIVE-VALUE\r\nmapping");
        String description = SearchFailureDiagnostics.describe(SearchBulkOperation.delete("idx", "1"), details, null);
        assertTrue(description.contains("type=unknown reason="));
        assertFalse(description.contains("SENSITIVE"));
        assertFalse(description.contains("\n"));
    }

    @Test
    void redactsArbitraryServerTextEvenWhenValuesAreUnquotedOrEscaped() {
        String reason = "Cannot parse SENSITIVE-NESTED and SENSITIVE-LIST: \"SENSITIVE-QUOTED\"\r\nPreview of field's value: 'SENSITIVE-PREVIEW'";

        String safe = SearchFailureDiagnostics.safeReason(reason);

        assertEquals("server reason redacted (may contain document values)", safe);
        assertFalse(safe.contains("SENSITIVE"));
        assertFalse(safe.contains("\n"));
        assertFalse(safe.contains("\r"));
    }

    @Test
    void boundsReasonsAndLeavesTotalFieldLimitVisible() {
        String safe = SearchFailureDiagnostics.safeReason("Limit of total fields [1000] has been exceeded " + "x".repeat(1000));

        assertTrue(safe.startsWith("Limit of total fields [1000] has been exceeded"));
        assertEquals("Limit of total fields [1000] has been exceeded", safe);
        assertEquals(512, SearchFailureDiagnostics.bounded("x".repeat(1000)).length());
        assertTrue(SearchFailureDiagnostics.bounded("x".repeat(1000)).endsWith("..."));
        assertEquals("unavailable", SearchFailureDiagnostics.safeReason(null));
    }

    @Test
    void describeAllListsFailedItemsWithReasonsLimitsThemAndDoesNotLeakDocumentValues() {
        List<SearchBulkOperation> operations = List.of(
                SearchBulkOperation.index("case-index", "1", Map.of("secret", "SENSITIVE-DOCUMENT-VALUE")),
                SearchBulkOperation.index("case-index", "2", Map.of("secret", "SENSITIVE-DOCUMENT-VALUE")),
                SearchBulkOperation.delete("case-index", "3"));
        BulkFailureCollector failures = new BulkFailureCollector();
        failures.add(0, "1", 400, "mapper_parsing_exception", "failed to parse; caused by: Limit of total fields [1000] has been exceeded while adding new fields [641]");
        failures.add(1, "2", 400, "mapper_parsing_exception", "failed to parse field [secret] of type [text]. Preview of field's value: 'SENSITIVE-DOCUMENT-VALUE'");
        failures.add(2, "3", 409, "version_conflict_engine_exception", "version conflict");
        SearchBulkFailureException exception = assertThrows(SearchBulkFailureException.class, failures::throwIfAny);

        List<String> lines = SearchFailureDiagnostics.describeAll(operations, exception, 2);

        assertEquals(3, lines.size());
        assertEquals("action=INDEX index=case-index id=1 status=400 type=mapping reason=Limit of total fields [1000] has been exceeded while adding new fields [641]", lines.get(0));
        assertTrue(lines.get(1).contains("id=2") && lines.get(1).contains("failed to parse field (field and value details redacted)"));
        assertEquals("... and 1 more failed items", lines.get(2));
        assertFalse(String.join("\n", SearchFailureDiagnostics.describeAll(operations, exception, 10)).contains("SENSITIVE"));
        assertEquals(3, SearchFailureDiagnostics.describeAll(operations, exception, 10).size());
    }

    @Test
    void explainsParsingAndBadKeyFailuresWithoutEchoingNamesOrValues() {
        assertEquals("failed to parse field (field and value details redacted)",
                SearchFailureDiagnostics.safeReason("failed to parse field [secretField]. Preview of field's value: 'SENSITIVE-VALUE'"));
        assertEquals("invalid field name (name details redacted)",
                SearchFailureDiagnostics.safeReason("field name [SENSITIVE-KEY] cannot contain a dot"));
    }
}
