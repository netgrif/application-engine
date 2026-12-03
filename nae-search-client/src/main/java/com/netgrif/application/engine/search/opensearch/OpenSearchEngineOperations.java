package com.netgrif.application.engine.search.opensearch;

import com.netgrif.application.engine.search.BulkFailureCollector;
import com.netgrif.application.engine.search.IndexMappingFieldCount;
import com.netgrif.application.engine.search.SearchBulkOperation;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.SearchRefreshPolicy;
import com.netgrif.application.engine.search.SearchServerInfo;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.Refresh;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.BulkOperation;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.generic.Body;
import org.opensearch.client.opensearch.generic.Request;
import org.opensearch.client.opensearch.generic.Requests;
import org.opensearch.client.opensearch.generic.Response;
import org.opensearch.client.opensearch.indices.CloseIndexRequest;
import org.opensearch.client.opensearch.indices.OpenRequest;
import org.opensearch.client.opensearch.indices.PutTemplateRequest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public class OpenSearchEngineOperations implements SearchEngineOperations {

    private static final String DEFAULT_DISTRIBUTION = "elasticsearch";
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final OpenSearchClient client;
    private final ElasticsearchOperations elasticsearchOperations;

    public OpenSearchEngineOperations(OpenSearchClient client, ElasticsearchOperations elasticsearchOperations) {
        this.client = client;
        this.elasticsearchOperations = elasticsearchOperations;
    }

    @Override
    public SearchEngineType type() {
        return SearchEngineType.OPENSEARCH;
    }

    @Override
    public SearchServerInfo serverInfo() {
        String body = execute(() -> performRequest(Requests.builder().method("GET").endpoint("/").build()));
        try {
            JsonNode version = JSON_MAPPER.readTree(body).path("version");
            return new SearchServerInfo(version.path("distribution").asString(DEFAULT_DISTRIBUTION), version.path("number").asString(""));
        } catch (JacksonException e) {
            throw new DataAccessResourceFailureException("Search server returned an unreadable info response", e);
        }
    }

    @Override
    public void bulk(List<SearchBulkOperation> operations, SearchRefreshPolicy refreshPolicy) {
        BulkRequest request = new BulkRequest.Builder()
                .operations(operations.stream().map(this::toBulkOperation).toList())
                .refresh(toRefresh(refreshPolicy))
                .build();
        execute(() -> {
            failOnItemErrors(client.bulk(request));
            return null;
        });
    }

    @Override
    public boolean openIndex(String index) {
        return execute(() -> client.indices().open(OpenRequest.of(builder -> builder.index(index))).acknowledged());
    }

    @Override
    public boolean closeIndex(String index) {
        return execute(() -> client.indices().close(new CloseIndexRequest.Builder().index(index).build()).acknowledged());
    }

    @Override
    public boolean putTemplate(String name, String source) {
        return execute(() -> client.indices().putTemplate(PutTemplateRequest.of(builder -> builder.name(name))).acknowledged());
    }

    @Override
    public void putIndexSettings(String index, Map<String, Object> settings) {
        Request request = Requests.builder()
                .method("PUT")
                .endpoint("/" + index + "/_settings")
                .json(JSON_MAPPER.writeValueAsString(settings))
                .build();
        execute(() -> performRequest(request));
    }

    @Override
    public long indexFieldCount(String index) {
        Request request = Requests.builder().method("GET").endpoint("/" + index + "/_mapping").build();
        return IndexMappingFieldCount.fromResponse(index, execute(() -> performRequest(request)));
    }

    @Override
    public Document createMapping(Class<?> documentType, Map<String, Object> mappingSettings) {
        Document mapping = elasticsearchOperations.indexOps(documentType).createMapping();
        mapping.putAll(mappingSettings);
        return FlatObjectMappings.replaceFlattened(mapping);
    }

    @Override
    public String search(String index, String requestBody) {
        Request request = Requests.builder()
                .method("POST")
                .endpoint("/" + index + "/_search")
                .json(requestBody)
                .build();
        return execute(() -> performRequest(request));
    }

    private BulkOperation toBulkOperation(SearchBulkOperation operation) {
        return switch (operation.action()) {
            case INDEX -> BulkOperation.of(op -> op.index(index -> index
                    .index(operation.index())
                    .id(operation.id())
                    .document(operation.document())));
            case UPDATE -> BulkOperation.of(op -> op.update(update -> update
                    .index(operation.index())
                    .id(operation.id())
                    .document(operation.document())));
            case UPSERT -> BulkOperation.of(op -> op.update(update -> update
                    .index(operation.index())
                    .id(operation.id())
                    .document(operation.document())
                    .docAsUpsert(true)));
            case DELETE -> BulkOperation.of(op -> op.delete(delete -> delete
                    .index(operation.index())
                    .id(operation.id())));
        };
    }

    private Refresh toRefresh(SearchRefreshPolicy refreshPolicy) {
        return switch (refreshPolicy) {
            case FALSE -> Refresh.False;
            case TRUE -> Refresh.True;
            case WAIT_FOR -> Refresh.WaitFor;
        };
    }

    private void failOnItemErrors(BulkResponse response) {
        BulkFailureCollector failures = new BulkFailureCollector();
        List<BulkResponseItem> items = response.items();
        for (int position = 0; position < items.size(); position++) {
            BulkResponseItem item = items.get(position);
            if (item.error() != null) {
                StringBuilder reason = new StringBuilder(String.valueOf(item.error().reason()));
                org.opensearch.client.opensearch._types.ErrorCause cause = item.error().causedBy();
                for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.causedBy()) {
                    reason.append("; caused by: ").append(cause.reason());
                }
                failures.add(position, item.id(), item.status(), item.error().type(), reason.toString());
            }
        }
        failures.throwIfAny();
    }

    private String performRequest(Request request) throws IOException {
        try (Response response = client.generic().execute(request)) {
            String body = response.getBody().map(Body::bodyAsString).orElse(null);
            if (response.getStatus() >= 300) {
                throw new UncategorizedElasticsearchException("Search server responded with status " + response.getStatus(), response.getStatus(), body, null);
            }
            return body;
        }
    }

    private <T> T execute(IoCall<T> call) {
        try {
            return call.call();
        } catch (OpenSearchException e) {
            throw new UncategorizedElasticsearchException(e.getMessage(), e.status(), String.valueOf(e.response()), e);
        } catch (IOException e) {
            throw new DataAccessResourceFailureException(e.getMessage(), e);
        }
    }

    @FunctionalInterface
    private interface IoCall<T> {
        T call() throws IOException;
    }
}
