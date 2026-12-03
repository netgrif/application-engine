package com.netgrif.application.engine.search;

import org.springframework.data.elasticsearch.core.document.Document;

import java.util.List;
import java.util.Map;

public interface SearchEngineOperations {

    SearchEngineType type();

    SearchServerInfo serverInfo();

    void bulk(List<SearchBulkOperation> operations, SearchRefreshPolicy refreshPolicy);

    boolean openIndex(String index);

    boolean closeIndex(String index);

    boolean putTemplate(String name, String source);

    void putIndexSettings(String index, Map<String, Object> settings);

    long indexFieldCount(String index);

    default Document createMapping(Class<?> documentType) {
        return createMapping(documentType, Map.of());
    }

    Document createMapping(Class<?> documentType, Map<String, Object> mappingSettings);

    String search(String index, String requestBody);
}
