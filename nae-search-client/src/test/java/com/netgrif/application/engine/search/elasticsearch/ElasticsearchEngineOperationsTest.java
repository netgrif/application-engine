package com.netgrif.application.engine.search.elasticsearch;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import co.elastic.clients.elasticsearch.indices.CloseIndexRequest;
import co.elastic.clients.elasticsearch.indices.CloseIndexResponse;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.indices.OpenRequest;
import co.elastic.clients.elasticsearch.indices.OpenResponse;
import co.elastic.clients.elasticsearch.indices.PutTemplateRequest;
import co.elastic.clients.elasticsearch.indices.PutTemplateResponse;
import co.elastic.clients.transport.TransportException;
import co.elastic.clients.transport.http.TransportHttpClient;
import co.elastic.clients.transport.rest5_client.low_level.Request;
import co.elastic.clients.transport.rest5_client.low_level.Response;
import co.elastic.clients.transport.rest5_client.low_level.ResponseException;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.netgrif.application.engine.search.SearchBulkFailureException;
import com.netgrif.application.engine.search.SearchBulkOperation;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.SearchRefreshPolicy;
import com.netgrif.application.engine.search.SearchServerInfo;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElasticsearchEngineOperationsTest {

    private ElasticsearchClient client;
    private ElasticsearchIndicesClient indicesClient;
    private Rest5Client restClient;
    private ElasticsearchOperations elasticsearchOperations;
    private ElasticsearchEngineOperations engine;

    @BeforeEach
    void setUp() {
        client = mock(ElasticsearchClient.class);
        indicesClient = mock(ElasticsearchIndicesClient.class);
        restClient = mock(Rest5Client.class);
        elasticsearchOperations = mock(ElasticsearchOperations.class);
        when(client.indices()).thenReturn(indicesClient);
        engine = new ElasticsearchEngineOperations(client, restClient, elasticsearchOperations);
    }

    @Test
    void reportsElasticsearchType() {
        assertEquals(SearchEngineType.ELASTICSEARCH, engine.type());
    }

    @Test
    void serverInfoReadsVersionNumber() throws IOException {
        ElasticsearchClient deepClient = mock(ElasticsearchClient.class, RETURNS_DEEP_STUBS);
        when(deepClient.info().version().number()).thenReturn("8.19.15");

        SearchServerInfo info = new ElasticsearchEngineOperations(deepClient, restClient, elasticsearchOperations).serverInfo();

        assertEquals(new SearchServerInfo("elasticsearch", "8.19.15"), info);
    }

    @Test
    void serverInfoProductCheckFailureIsReportedAsServerResponseError() throws IOException {
        TransportException productCheckFailure = new TransportException(responseWithStatus(200), "Missing [X-Elastic-Product] header", "es/info");
        when(client.info()).thenThrow(productCheckFailure);

        UncategorizedElasticsearchException exception = assertThrows(UncategorizedElasticsearchException.class, () -> engine.serverInfo());

        assertSame(productCheckFailure, exception.getCause());
        assertEquals(200, exception.getStatusCode());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 400, 429, 500, 502, 503, 504})
    void serverInfoTransportFailuresWithoutSuccessStatusAreReportedAsResourceFailure(int status) throws IOException {
        TransportException gatewayFailure = new TransportException(responseWithStatus(status), "unparseable response", "es/info");
        when(client.info()).thenThrow(gatewayFailure);

        DataAccessResourceFailureException exception = assertThrows(DataAccessResourceFailureException.class, () -> engine.serverInfo());

        assertSame(gatewayFailure, exception.getCause());
    }

    private TransportHttpClient.Response responseWithStatus(int status) {
        TransportHttpClient.Response response = mock(TransportHttpClient.Response.class);
        when(response.statusCode()).thenReturn(status);
        return response;
    }

    @Test
    void serverInfoConnectionFailureIsStillReportedAsResourceFailure() throws IOException {
        when(client.info()).thenThrow(new IOException("connection refused"));

        assertThrows(DataAccessResourceFailureException.class, () -> engine.serverInfo());
    }

    @Test
    void bulkTranslatesAllOperationTypesAndRefreshPolicy() throws IOException {
        Map<String, Object> document = Map.of("title", "alpha");
        when(client.bulk(any(BulkRequest.class))).thenReturn(bulkResponse());

        engine.bulk(List.of(
                SearchBulkOperation.index("idx", "1", document),
                SearchBulkOperation.update("idx", "2", document),
                SearchBulkOperation.upsert("idx", "3", document),
                SearchBulkOperation.delete("idx", "4")
        ), SearchRefreshPolicy.WAIT_FOR);

        ArgumentCaptor<BulkRequest> captor = ArgumentCaptor.forClass(BulkRequest.class);
        verify(client).bulk(captor.capture());
        BulkRequest request = captor.getValue();
        assertEquals(Refresh.WaitFor, request.refresh());
        List<BulkOperation> operations = request.operations();
        assertEquals(4, operations.size());

        assertTrue(operations.get(0).isIndex());
        assertEquals("idx", operations.get(0).index().index());
        assertEquals("1", operations.get(0).index().id());
        assertSame(document, operations.get(0).index().document());

        assertTrue(operations.get(1).isUpdate());
        assertEquals("idx", operations.get(1).update().index());
        assertEquals("2", operations.get(1).update().id());
        assertSame(document, operations.get(1).update().action().doc());
        assertFalse(Boolean.TRUE.equals(operations.get(1).update().action().docAsUpsert()));

        assertTrue(operations.get(2).isUpdate());
        assertEquals("3", operations.get(2).update().id());
        assertSame(document, operations.get(2).update().action().doc());
        assertTrue(operations.get(2).update().action().docAsUpsert());

        assertTrue(operations.get(3).isDelete());
        assertEquals("idx", operations.get(3).delete().index());
        assertEquals("4", operations.get(3).delete().id());
    }

    @Test
    void bulkErrorTypesCannotExposeTextOrCreateUnboundedCategories() throws IOException {
        List<BulkResponseItem> items = java.util.stream.IntStream.range(0, 200)
                .mapToObj(i -> BulkResponseItem.of(item -> item.operationType(OperationType.Index).index("idx").id("" + i).status(400)
                        .error(error -> error.type("SENSITIVE-VALUE\r\nmapper_parsing_exception-" + i).reason("secret")))).toList();
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response.took(1).errors(true).items(items)));

        SearchBulkFailureException exception = assertThrows(SearchBulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(200, exception.getFailuresByPosition().size());
        assertEquals(List.of("unknown"), exception.getFailuresByPosition().values().stream().map(BulkFailureException.FailureDetails::errorMessage).distinct().toList());
        assertEquals(List.of("unknown"), exception.getFailedDocuments().values().stream().map(BulkFailureException.FailureDetails::errorMessage).distinct().toList());
        assertFalse(exception.toString().contains("SENSITIVE"));
    }

    @Test
    void capturesTheCauseOfAMappingFailure() throws IOException {
        BulkResponseItem failed = BulkResponseItem.of(item -> item.operationType(OperationType.Index).index("idx").id("1").status(400)
                .error(error -> error.type("mapper_parsing_exception").reason("failed to parse")
                        .causedBy(cause -> cause.type("illegal_argument_exception").reason("Limit of total fields [1000] has been exceeded"))));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response.took(1).errors(true).items(failed)));

        SearchBulkFailureException exception = assertThrows(SearchBulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals("failed to parse; caused by: Limit of total fields [1000] has been exceeded", exception.getFailureReasonsByPosition().get(0));
        assertEquals("mapping", exception.getFailuresByPosition().get(0).errorMessage());
    }

    @Test
    void bulkMapsEveryRefreshPolicy() throws IOException {
        when(client.bulk(any(BulkRequest.class))).thenReturn(bulkResponse());

        engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE);
        engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.TRUE);

        ArgumentCaptor<BulkRequest> captor = ArgumentCaptor.forClass(BulkRequest.class);
        verify(client, org.mockito.Mockito.times(2)).bulk(captor.capture());
        assertEquals(Refresh.False, captor.getAllValues().get(0).refresh());
        assertEquals(Refresh.True, captor.getAllValues().get(1).refresh());
    }

    @Test
    void bulkItemFailuresAreReportedAsBulkFailureException() throws IOException {
        BulkResponseItem failed = BulkResponseItem.of(item -> item
                .operationType(OperationType.Update)
                .index("idx")
                .id("2")
                .status(404)
                .error(error -> error.type("document_missing_exception").reason("missing")));
        BulkResponseItem succeeded = BulkResponseItem.of(item -> item
                .operationType(OperationType.Index)
                .index("idx")
                .id("1")
                .status(201));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response
                .took(1)
                .errors(true)
                .items(List.of(succeeded, failed))));

        BulkFailureException exception = assertThrows(BulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(1, exception.getFailedDocuments().size());
        assertEquals(404, exception.getFailedDocuments().get("2").status());
        assertEquals("unknown", exception.getFailedDocuments().get("2").errorMessage());
        assertEquals("Bulk operation has 1 failed items", exception.getMessage());
    }

    @Test
    void bulkFailureMessagesDoNotQuoteFailureReasons() throws IOException {
        BulkResponseItem failed = BulkResponseItem.of(item -> item
                .operationType(OperationType.Index)
                .index("idx")
                .id("1")
                .status(400)
                .error(error -> error.type("mapper_parsing_exception").reason("failed to parse field, preview of value: 'secret-value'")));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response
                .took(1)
                .errors(true)
                .items(List.of(failed))));

        BulkFailureException exception = assertThrows(BulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertFalse(exception.getMessage().contains("secret-value"));
        assertFalse(exception.getFailedDocuments().toString().contains("secret-value"));
    }

    @Test
    void bulkFailuresWithDuplicateIdsAreAllCounted() throws IOException {
        List<BulkResponseItem> items = List.of(
                failedItem("1", 409),
                failedItem("1", 400),
                failedItem("2", 404),
                failedItem("1", 500));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response
                .took(1)
                .errors(true)
                .items(items)));

        BulkFailureException exception = assertThrows(BulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(4, exception.getFailedDocuments().size());
        assertEquals("Bulk operation has 4 failed items", exception.getMessage());
        assertEquals(List.of("1", "1#2", "2", "1#3"), List.copyOf(exception.getFailedDocuments().keySet()));
        assertEquals(409, exception.getFailedDocuments().get("1").status());
        assertEquals(400, exception.getFailedDocuments().get("1#2").status());
        assertEquals(500, exception.getFailedDocuments().get("1#3").status());
    }

    @Test
    void bulkFailuresCarryThePositionOfEveryFailedOperation() throws IOException {
        BulkResponseItem succeeded = BulkResponseItem.of(item -> item.operationType(OperationType.Index).index("idx").id("1").status(201));
        List<BulkResponseItem> items = List.of(succeeded, failedItem("1", 429), succeeded, failedItem("1", 400));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response.took(1).errors(true).items(items)));

        SearchBulkFailureException exception = assertThrows(SearchBulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(List.of(1, 3), List.copyOf(exception.getFailuresByPosition().keySet()));
        assertEquals(429, exception.getFailuresByPosition().get(1).status());
        assertEquals("version_conflict", exception.getFailuresByPosition().get(1).errorMessage());
        assertEquals(400, exception.getFailuresByPosition().get(3).status());
        assertEquals("conflict-429", exception.getFailureReasonsByPosition().get(1));
        assertEquals("conflict-400", exception.getFailureReasonsByPosition().get(3));
    }

    @Test
    void countsObjectsLeavesMultiFieldsAliasesAndRuntimeFieldsFromMapping() throws IOException {
        Response response = response("""
                {"idx":{"mappings":{"properties":{"dataSet":{"properties":{"name":{"type":"text","fields":{"keyword":{"type":"keyword"}}}}},"alias":{"type":"alias","path":"dataSet.name"}},"runtime":{"derived":{"type":"keyword"}}}}}
                """);
        when(restClient.performRequest(any(Request.class))).thenReturn(response);

        assertEquals(5, engine.indexFieldCount("idx"));

        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        verify(restClient).performRequest(request.capture());
        assertEquals("GET", request.getValue().getMethod());
        assertEquals("/idx/_mapping", request.getValue().getEndpoint());
    }

    private BulkResponseItem failedItem(String id, int status) {
        return BulkResponseItem.of(item -> item
                .operationType(OperationType.Index)
                .index("idx")
                .id(id)
                .status(status)
                .error(error -> error.type("version_conflict_engine_exception").reason("conflict-" + status)));
    }

    @Test
    void bulkServerErrorsAreReportedAsUncategorizedElasticsearchException() throws IOException {
        ElasticsearchException serverError = new ElasticsearchException("bulk", ErrorResponse.of(response -> response
                .status(429)
                .error(error -> error.type("es_rejected_execution_exception").reason("queue full"))));
        when(client.bulk(any(BulkRequest.class))).thenThrow(serverError);

        UncategorizedElasticsearchException exception = assertThrows(UncategorizedElasticsearchException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(429, exception.getStatusCode());
        assertSame(serverError, exception.getCause());
    }

    @Test
    void bulkIoErrorsAreReportedAsDataAccessResourceFailureException() throws IOException {
        IOException ioException = new IOException("connection refused");
        when(client.bulk(any(BulkRequest.class))).thenThrow(ioException);

        DataAccessResourceFailureException exception = assertThrows(DataAccessResourceFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertSame(ioException, exception.getCause());
    }

    @Test
    void openIndexReturnsAcknowledgement() throws IOException {
        OpenResponse response = mock(OpenResponse.class);
        when(response.acknowledged()).thenReturn(true);
        when(indicesClient.open(any(OpenRequest.class))).thenReturn(response);

        assertTrue(engine.openIndex("idx"));

        ArgumentCaptor<OpenRequest> captor = ArgumentCaptor.forClass(OpenRequest.class);
        verify(indicesClient).open(captor.capture());
        assertEquals(List.of("idx"), captor.getValue().index());
    }

    @Test
    void closeIndexReturnsAcknowledgement() throws IOException {
        CloseIndexResponse response = mock(CloseIndexResponse.class);
        when(response.acknowledged()).thenReturn(false);
        when(indicesClient.close(any(CloseIndexRequest.class))).thenReturn(response);

        assertFalse(engine.closeIndex("idx"));

        ArgumentCaptor<CloseIndexRequest> captor = ArgumentCaptor.forClass(CloseIndexRequest.class);
        verify(indicesClient).close(captor.capture());
        assertEquals(List.of("idx"), captor.getValue().index());
    }

    @Test
    void indexAdministrationIoErrorsAreTranslated() throws IOException {
        when(indicesClient.open(any(OpenRequest.class))).thenThrow(new IOException("down"));

        assertThrows(DataAccessResourceFailureException.class, () -> engine.openIndex("idx"));
    }

    @Test
    void putTemplateUsesOnlyTheTemplateName() throws IOException {
        PutTemplateResponse response = mock(PutTemplateResponse.class);
        when(response.acknowledged()).thenReturn(true);
        when(indicesClient.putTemplate(any(PutTemplateRequest.class))).thenReturn(response);

        assertTrue(engine.putTemplate("template", "{\"ignored\":true}"));

        ArgumentCaptor<PutTemplateRequest> captor = ArgumentCaptor.forClass(PutTemplateRequest.class);
        verify(indicesClient).putTemplate(captor.capture());
        assertEquals("template", captor.getValue().name());
    }

    @Test
    void createMappingDelegatesToIndexOperations() {
        IndexOperations indexOperations = mock(IndexOperations.class);
        Document mapping = Document.create();
        when(elasticsearchOperations.indexOps(String.class)).thenReturn(indexOperations);
        when(indexOperations.createMapping()).thenReturn(mapping);

        assertSame(mapping, engine.createMapping(String.class));
    }

    @Test
    void createMappingMergesMappingSettingsWithoutRewritingTypes() {
        IndexOperations indexOperations = mock(IndexOperations.class);
        Document mapping = Document.from(new java.util.HashMap<>(Map.of("properties", Map.of("actors", Map.of("type", "flattened")))));
        when(elasticsearchOperations.indexOps(String.class)).thenReturn(indexOperations);
        when(indexOperations.createMapping()).thenReturn(mapping);

        Document result = engine.createMapping(String.class, Map.of("date_detection", false));

        assertSame(mapping, result);
        assertEquals(false, result.get("date_detection"));
        assertEquals(Map.of("actors", Map.of("type", "flattened")), result.get("properties"));
    }

    @Test
    void putIndexSettingsSendsSettingsAsJson() throws IOException {
        Response response = response("{\"acknowledged\":true}");
        when(restClient.performRequest(any(Request.class))).thenReturn(response);

        engine.putIndexSettings("idx", Map.of("index.mapping.total_fields.limit", 2000));

        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(restClient).performRequest(captor.capture());
        Request request = captor.getValue();
        assertEquals("PUT", request.getMethod());
        assertEquals("/idx/_settings", request.getEndpoint());
        assertEquals("{\"index.mapping.total_fields.limit\":2000}", body(request));
    }

    @Test
    void searchPostsRequestBodyAndReturnsResponseBody() throws IOException {
        Response response = response("{\"aggregations\":{}}");
        when(restClient.performRequest(any(Request.class))).thenReturn(response);

        String result = engine.search("nae_case", "{\"size\":0}");

        assertEquals("{\"aggregations\":{}}", result);
        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(restClient).performRequest(captor.capture());
        assertEquals("POST", captor.getValue().getMethod());
        assertEquals("/nae_case/_search", captor.getValue().getEndpoint());
        assertEquals("{\"size\":0}", body(captor.getValue()));
    }

    @Test
    void searchErrorResponsesAreReportedAsUncategorizedElasticsearchException() throws IOException {
        Response errorResponse = response("{\"error\":\"bad\"}");
        when(errorResponse.getStatusCode()).thenReturn(400);
        ResponseException responseException = mock(ResponseException.class);
        when(responseException.getResponse()).thenReturn(errorResponse);
        when(restClient.performRequest(any(Request.class))).thenThrow(responseException);

        UncategorizedElasticsearchException exception = assertThrows(UncategorizedElasticsearchException.class,
                () -> engine.search("nae_case", "{}"));

        assertEquals(400, exception.getStatusCode());
        assertEquals("{\"error\":\"bad\"}", exception.getResponseBody());
    }

    @Test
    void searchIoErrorsAreReportedAsDataAccessResourceFailureException() throws IOException {
        when(restClient.performRequest(any(Request.class))).thenThrow(new IOException("down"));

        assertThrows(DataAccessResourceFailureException.class, () -> engine.search("nae_case", "{}"));
    }

    private BulkResponse bulkResponse() {
        return BulkResponse.of(response -> response.took(1).errors(false).items(List.of()));
    }

    private Response response(String body) {
        Response response = mock(Response.class);
        when(response.getEntity()).thenReturn(new StringEntity(body));
        return response;
    }

    private String body(Request request) throws IOException {
        try {
            return EntityUtils.toString(request.getEntity());
        } catch (org.apache.hc.core5.http.ParseException e) {
            throw new IOException(e);
        }
    }
}
