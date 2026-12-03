package com.netgrif.application.engine.search.elasticsearch;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.indices.CloseIndexRequest;
import co.elastic.clients.elasticsearch.indices.OpenRequest;
import co.elastic.clients.elasticsearch.indices.PutTemplateRequest;
import co.elastic.clients.json.JsonpUtils;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.TransportException;
import co.elastic.clients.transport.rest5_client.low_level.Request;
import co.elastic.clients.transport.rest5_client.low_level.Response;
import co.elastic.clients.transport.rest5_client.low_level.ResponseException;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.netgrif.application.engine.search.BulkFailureCollector;
import com.netgrif.application.engine.search.IndexMappingFieldCount;
import com.netgrif.application.engine.search.SearchBulkOperation;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.SearchRefreshPolicy;
import com.netgrif.application.engine.search.SearchServerInfo;
import org.apache.hc.core5.http.ParseException;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.document.Document;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public class ElasticsearchEngineOperations implements SearchEngineOperations {

    private static final String DISTRIBUTION = "elasticsearch";
    private static final Jackson3JsonpMapper JSONP_MAPPER = new Jackson3JsonpMapper();

    private final ElasticsearchClient client;
    private final Rest5Client restClient;
    private final ElasticsearchOperations elasticsearchOperations;

    public ElasticsearchEngineOperations(ElasticsearchClient client, Rest5Client restClient, ElasticsearchOperations elasticsearchOperations) {
        this.client = client;
        this.restClient = restClient;
        this.elasticsearchOperations = elasticsearchOperations;
    }

    @Override
    public SearchEngineType type() {
        return SearchEngineType.ELASTICSEARCH;
    }

    @Override
    public SearchServerInfo serverInfo() {
        return execute(() -> {
            try {
                return new SearchServerInfo(DISTRIBUTION, client.info().version().number());
            } catch (TransportException e) {
                if (e.statusCode() >= 200 && e.statusCode() < 300) {
                    throw new UncategorizedElasticsearchException(e.getMessage(), e.statusCode(), null, e);
                }
                throw e;
            }
        });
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
        Request request = new Request("PUT", "/" + index + "/_settings");
        request.setJsonEntity(JsonpUtils.toJsonString(settings, JSONP_MAPPER));
        execute(() -> performRequest(request));
    }

    @Override
    public long indexFieldCount(String index) {
        return IndexMappingFieldCount.fromResponse(index, execute(() -> performRequest(new Request("GET", "/" + index + "/_mapping"))));
    }

    @Override
    public Document createMapping(Class<?> documentType, Map<String, Object> mappingSettings) {
        Document mapping = elasticsearchOperations.indexOps(documentType).createMapping();
        mapping.putAll(mappingSettings);
        return mapping;
    }

    @Override
    public String search(String index, String requestBody) {
        Request request = new Request("POST", "/" + index + "/_search");
        request.setJsonEntity(requestBody);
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
                    .action(action -> action.doc(operation.document()))));
            case UPSERT -> BulkOperation.of(op -> op.update(update -> update
                    .index(operation.index())
                    .id(operation.id())
                    .action(action -> action.doc(operation.document()).docAsUpsert(true))));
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
                co.elastic.clients.elasticsearch._types.ErrorCause cause = item.error().causedBy();
                for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.causedBy()) {
                    reason.append("; caused by: ").append(cause.reason());
                }
                failures.add(position, item.id(), item.status(), item.error().type(), reason.toString());
            }
        }
        failures.throwIfAny();
    }

    private String performRequest(Request request) throws IOException {
        try {
            return readBody(restClient.performRequest(request));
        } catch (ResponseException e) {
            throw new UncategorizedElasticsearchException(e.getMessage(), e.getResponse().getStatusCode(), readBody(e.getResponse()), e);
        }
    }

    private String readBody(Response response) throws IOException {
        try {
            return response.getEntity() == null ? null : EntityUtils.toString(response.getEntity());
        } catch (ParseException e) {
            throw new IOException(e);
        }
    }

    private <T> T execute(IoCall<T> call) {
        try {
            return call.call();
        } catch (ElasticsearchException e) {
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
