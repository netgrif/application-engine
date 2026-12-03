package com.netgrif.application.engine.search;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SearchBulkOperationTest {

    @Test
    void toStringDoesNotContainTheDocument() {
        String text = SearchBulkOperation.upsert("idx", "1", Map.of("secretField", "SENSITIVE-VALUE")).toString();

        assertEquals("SearchBulkOperation[action=UPSERT, index=idx, id=1]", text);
    }

    @Test
    void factoriesSetActionAndDocument() {
        Map<String, Object> document = Map.of("a", 1);

        assertEquals(SearchBulkOperation.Action.INDEX, SearchBulkOperation.index("i", "1", document).action());
        assertEquals(SearchBulkOperation.Action.UPDATE, SearchBulkOperation.update("i", "1", document).action());
        assertEquals(SearchBulkOperation.Action.UPSERT, SearchBulkOperation.upsert("i", "1", document).action());
        assertEquals(SearchBulkOperation.Action.DELETE, SearchBulkOperation.delete("i", "1").action());
        assertEquals(document, SearchBulkOperation.index("i", "1", document).document());
        assertNull(SearchBulkOperation.delete("i", "1").document());
    }
}
