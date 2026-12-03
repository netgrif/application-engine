package com.netgrif.application.engine.search.opensearch;

import com.netgrif.application.engine.search.SearchBulkFailureException;
import com.netgrif.application.engine.search.SearchBulkOperation;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.SearchRefreshPolicy;
import com.netgrif.application.engine.search.SearchServerInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import jakarta.json.stream.JsonGenerator;
import org.opensearch.client.json.JsonpSerializable;
import org.opensearch.client.json.jackson3.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.Refresh;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.BulkOperation;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.core.bulk.OperationType;
import org.opensearch.client.opensearch.generic.Body;
import org.opensearch.client.opensearch.generic.OpenSearchGenericClient;
import org.opensearch.client.opensearch.generic.Request;
import org.opensearch.client.opensearch.generic.Response;
import org.opensearch.client.opensearch.indices.CloseIndexRequest;
import org.opensearch.client.opensearch.indices.CloseIndexResponse;
import org.opensearch.client.opensearch.indices.OpenRequest;
import org.opensearch.client.opensearch.indices.OpenResponse;
import org.opensearch.client.opensearch.indices.OpenSearchIndicesClient;
import org.opensearch.client.opensearch.indices.PutTemplateRequest;
import org.opensearch.client.opensearch.indices.PutTemplateResponse;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenSearchEngineOperationsTest {

    private static final JacksonJsonpMapper JSONP_MAPPER = new JacksonJsonpMapper();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private OpenSearchClient client;
    private OpenSearchIndicesClient indicesClient;
    private OpenSearchGenericClient genericClient;
    private ElasticsearchOperations elasticsearchOperations;
    private OpenSearchEngineOperations engine;

    @BeforeEach
    void setUp() {
        client = mock(OpenSearchClient.class);
        indicesClient = mock(OpenSearchIndicesClient.class);
        genericClient = mock(OpenSearchGenericClient.class);
        elasticsearchOperations = mock(ElasticsearchOperations.class);
        when(client.indices()).thenReturn(indicesClient);
        when(client.generic()).thenReturn(genericClient);
        engine = new OpenSearchEngineOperations(client, elasticsearchOperations);
    }

    @Test
    void reportsOpenSearchType() {
        assertEquals(SearchEngineType.OPENSEARCH, engine.type());
    }

    @Test
    void serverInfoReadsDistributionAndVersion() throws IOException {
        Response response = response(200, "{\"version\":{\"distribution\":\"opensearch\",\"number\":\"2.19.7\"}}");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        assertEquals(new SearchServerInfo("opensearch", "2.19.7"), engine.serverInfo());

        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(genericClient).execute(captor.capture());
        assertEquals("GET", captor.getValue().getMethod());
        assertEquals("/", captor.getValue().getEndpoint());
    }

    @Test
    void serverInfoOfElasticsearchServerHasNoOpenSearchDistribution() throws IOException {
        Response response = response(200, "{\"version\":{\"number\":\"8.19.15\",\"build_flavor\":\"default\"},\"tagline\":\"You Know, for Search\"}");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        assertEquals(new SearchServerInfo("elasticsearch", "8.19.15"), engine.serverInfo());
    }

    @Test
    void serverInfoWithUnreadableBodyIsReportedAsResourceFailure() throws IOException {
        Response response = response(200, "<html>proxy error</html>");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        assertThrows(DataAccessResourceFailureException.class, () -> engine.serverInfo());
    }

    @Test
    void bulkTranslatesAllOperationTypesAndRefreshPolicy() throws IOException {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("title", "alpha");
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
        assertLines(operations.get(0), "{\"index\":{\"_id\":\"1\",\"_index\":\"idx\"}}", "{\"title\":\"alpha\"}");

        assertTrue(operations.get(1).isUpdate());
        assertLines(operations.get(1), "{\"update\":{\"_id\":\"2\",\"_index\":\"idx\"}}", "{\"doc\":{\"title\":\"alpha\"}}");

        assertTrue(operations.get(2).isUpdate());
        assertLines(operations.get(2), "{\"update\":{\"_id\":\"3\",\"_index\":\"idx\"}}", "{\"doc\":{\"title\":\"alpha\"},\"doc_as_upsert\":true}");

        assertTrue(operations.get(3).isDelete());
        assertLines(operations.get(3), "{\"delete\":{\"_id\":\"4\",\"_index\":\"idx\"}}");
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
        verify(client, times(2)).bulk(captor.capture());
        assertEquals(Refresh.False, captor.getAllValues().get(0).refresh());
        assertEquals(Refresh.True, captor.getAllValues().get(1).refresh());
    }

    @Test
    void bulkItemFailuresAreReportedAsBulkFailureExceptionWithoutReasons() throws IOException {
        BulkResponseItem failed = BulkResponseItem.of(item -> item
                .operationType(OperationType.Update)
                .index("idx")
                .id("2")
                .status(404)
                .error(error -> error.type("document_missing_exception").reason("secret-value")));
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
        assertFalse(exception.getFailedDocuments().toString().contains("secret-value"));
    }

    @Test
    void bulkFailuresWithDuplicateIdsAreAllCounted() throws IOException {
        List<BulkResponseItem> items = List.of(failedItem("1", 409), failedItem("1", 400), failedItem("2", 404), failedItem("1", 500));
        when(client.bulk(any(BulkRequest.class))).thenReturn(BulkResponse.of(response -> response.took(1).errors(true).items(items)));

        BulkFailureException exception = assertThrows(BulkFailureException.class,
                () -> engine.bulk(List.of(SearchBulkOperation.delete("idx", "1")), SearchRefreshPolicy.FALSE));

        assertEquals(4, exception.getFailedDocuments().size());
        assertEquals(List.of("1", "1#2", "2", "1#3"), new ArrayList<>(exception.getFailedDocuments().keySet()));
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
    void countsObjectsLeavesAndMultiFieldsFromMapping() throws IOException {
        Response response = response(200, """
                {"idx":{"mappings":{"properties":{"dataSet":{"properties":{"name":{"type":"text","fields":{"keyword":{"type":"keyword"}}},"options":{"type":"flat_object"}}}}}}}
                """);
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        assertEquals(4, engine.indexFieldCount("idx"));

        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        verify(genericClient).execute(request.capture());
        assertEquals("GET", request.getValue().getMethod());
        assertEquals("/idx/_mapping", request.getValue().getEndpoint());
    }

    @Test
    void bulkServerErrorsAreReportedAsUncategorizedElasticsearchException() throws IOException {
        OpenSearchException serverError = new OpenSearchException(ErrorResponse.of(response -> response
                .status(429)
                .error(error -> error.type("rejected_execution_exception").reason("queue full"))));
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
    void createMappingRewritesFlattenedToFlatObject() {
        IndexOperations indexOperations = mock(IndexOperations.class);
        Document mapping = Document.from(Map.of("properties", Map.of("actors", Map.of("type", "flattened"), "title", Map.of("type", "keyword"))));
        when(elasticsearchOperations.indexOps(String.class)).thenReturn(indexOperations);
        when(indexOperations.createMapping()).thenReturn(mapping);

        Document result = engine.createMapping(String.class);

        assertEquals(Map.of("properties", Map.of("actors", Map.of("type", "flat_object"), "title", Map.of("type", "keyword"))), result);
    }

    @Test
    void createMappingMergesMappingSettingsBeforeRewritingFlattened() {
        IndexOperations indexOperations = mock(IndexOperations.class);
        when(elasticsearchOperations.indexOps(String.class)).thenReturn(indexOperations);
        when(indexOperations.createMapping()).thenReturn(Document.from(Map.of("properties", Map.of("title", Map.of("type", "keyword")))));
        Map<String, Object> settings = Map.of(
                "date_detection", false,
                "dynamic_templates", List.of(Map.of("flat", Map.of("mapping", Map.of("type", "flattened", "index", false)))));

        Document result = engine.createMapping(String.class, settings);

        assertEquals(false, result.get("date_detection"));
        assertEquals(Map.of("properties", Map.of("title", Map.of("type", "keyword"))).get("properties"), result.get("properties"));
        assertEquals(List.of(Map.of("flat", Map.of("mapping", Map.of("type", "flat_object")))), result.get("dynamic_templates"));
    }

    @Test
    void createMappingLetsMappingSettingsOverrideGeneratedKeys() {
        stubGeneratedMapping(Map.of("date_detection", true, "properties", Map.of("title", Map.of("type", "keyword"))));

        Document result = engine.createMapping(String.class, Map.of("date_detection", false));

        assertEquals(false, result.get("date_detection"));
        assertEquals(Map.of("title", Map.of("type", "keyword")), result.get("properties"));
    }

    @Test
    void createMappingFailsFastWhenMappingSettingsContainUnsupportedFlattenedParameter() {
        stubGeneratedMapping(Map.of("properties", Map.of("title", Map.of("type", "keyword"))));
        Map<String, Object> settings = Map.of("dynamic_templates", List.of(Map.of("flat", Map.of("mapping", Map.of("type", "flattened", "boost", 2)))));

        assertThrows(IllegalArgumentException.class, () -> engine.createMapping(String.class, settings));
    }

    @Test
    void putIndexSettingsSendsSettingsAsJson() throws IOException {
        Response response = response(200, "{\"acknowledged\":true}");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        engine.putIndexSettings("idx", Map.of("index.mapping.total_fields.limit", 2000));

        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(genericClient).execute(captor.capture());
        assertEquals("PUT", captor.getValue().getMethod());
        assertEquals("/idx/_settings", captor.getValue().getEndpoint());
        assertEquals("{\"index.mapping.total_fields.limit\":2000}", body(captor.getValue()));
    }

    @Test
    void searchPostsRequestBodyAndReturnsResponseBody() throws IOException {
        Response response = response(200, "{\"aggregations\":{}}");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        String result = engine.search("nae_case", "{\"size\":0}");

        assertEquals("{\"aggregations\":{}}", result);
        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(genericClient).execute(captor.capture());
        assertEquals("POST", captor.getValue().getMethod());
        assertEquals("/nae_case/_search", captor.getValue().getEndpoint());
        assertEquals("{\"size\":0}", body(captor.getValue()));
    }

    @Test
    void searchErrorResponsesAreReportedAsUncategorizedElasticsearchException() throws IOException {
        Response response = response(400, "{\"error\":\"bad\"}");
        when(genericClient.execute(any(Request.class))).thenReturn(response);

        UncategorizedElasticsearchException exception = assertThrows(UncategorizedElasticsearchException.class,
                () -> engine.search("nae_case", "{}"));

        assertEquals(400, exception.getStatusCode());
        assertEquals("{\"error\":\"bad\"}", exception.getResponseBody());
    }

    @Test
    void searchIoErrorsAreReportedAsDataAccessResourceFailureException() throws IOException {
        when(genericClient.execute(any(Request.class))).thenThrow(new IOException("down"));

        assertThrows(DataAccessResourceFailureException.class, () -> engine.search("nae_case", "{}"));
    }

    private void stubGeneratedMapping(Map<String, Object> mapping) {
        IndexOperations indexOperations = mock(IndexOperations.class);
        when(elasticsearchOperations.indexOps(String.class)).thenReturn(indexOperations);
        when(indexOperations.createMapping()).thenReturn(Document.from(mapping));
    }

    private BulkResponse bulkResponse() {
        return BulkResponse.of(response -> response.took(1).errors(false).items(List.of()));
    }

    private BulkResponseItem failedItem(String id, int status) {
        return BulkResponseItem.of(item -> item
                .operationType(OperationType.Index)
                .index("idx")
                .id(id)
                .status(status)
                .error(error -> error.type("version_conflict_engine_exception").reason("conflict-" + status)));
    }

    private Response response(int status, String body) {
        Response response = mock(Response.class);
        when(response.getStatus()).thenReturn(status);
        when(response.getBody()).thenReturn(Optional.of(Body.from(body.getBytes(StandardCharsets.UTF_8), "application/json")));
        return response;
    }

    private String body(Request request) {
        return request.getBody().orElseThrow().bodyAsString();
    }

    private void assertLines(BulkOperation operation, String... expectedLines) {
        assertEquals(Stream.of(expectedLines).map(JSON::readTree).toList(), lines(operation).stream().map(JSON::readTree).toList());
    }

    private List<String> lines(BulkOperation operation) {
        List<String> lines = new ArrayList<>();
        operation._serializables().forEachRemaining(serializable -> {
            StringWriter writer = new StringWriter();
            try (JsonGenerator generator = JSONP_MAPPER.jsonProvider().createGenerator(writer)) {
                if (serializable instanceof JsonpSerializable jsonpSerializable) {
                    jsonpSerializable.serialize(generator, JSONP_MAPPER);
                } else {
                    JSONP_MAPPER.serialize(serializable, generator);
                }
            }
            lines.add(writer.toString());
        });
        return lines;
    }
}
