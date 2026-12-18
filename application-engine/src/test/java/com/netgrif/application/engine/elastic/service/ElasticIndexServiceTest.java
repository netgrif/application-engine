package com.netgrif.application.engine.elastic.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.AcknowledgedResponse;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorCause;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.indices.CloseIndexResponse;
import co.elastic.clients.elasticsearch.indices.OpenResponse;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseMappingService;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticTaskMappingService;
import com.netgrif.application.engine.objects.elastic.domain.ElasticCase;
import com.netgrif.application.engine.objects.elastic.domain.ElasticTask;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNet;
import com.netgrif.application.engine.objects.workflow.domain.Case;
import com.netgrif.application.engine.objects.workflow.domain.Task;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Setting;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchScrollHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ElasticIndexServiceTest {

    private static final String CASE_INDEX = "case-index";
    private static final String TASK_INDEX = "task-index";

    private ApplicationContext context;
    private ElasticsearchTemplate elasticsearchTemplate;
    private ElasticsearchClient elasticsearchClient;
    private MongoTemplate mongoTemplate;
    private IElasticCaseMappingService caseMappingService;
    private IElasticTaskMappingService taskMappingService;
    private IPetriNetService petriNetService;
    private IndexOperations indexOperations;
    private BulkResponse okResponse;
    private final List<List<Object>> taskQueryCaseIds = new ArrayList<>();
    private final List<List<BulkOperation>> sentBatches = new ArrayList<>();

    @BeforeEach
    void setUp() {
        context = mock(ApplicationContext.class);
        elasticsearchTemplate = mock(ElasticsearchTemplate.class);
        elasticsearchClient = mock(ElasticsearchClient.class);
        mongoTemplate = mock(MongoTemplate.class);
        caseMappingService = mock(IElasticCaseMappingService.class);
        taskMappingService = mock(IElasticTaskMappingService.class);
        petriNetService = mock(IPetriNetService.class);
        indexOperations = mock(IndexOperations.class);
        okResponse = mock(BulkResponse.class);
        when(okResponse.items()).thenReturn(List.of());

        when(context.getBean("testIndex")).thenReturn("resolved-index");
        when(elasticsearchTemplate.indexOps(any(IndexCoordinates.class))).thenReturn(indexOperations);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // settings and mapping helpers
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void prepareAnalysisSettingsReturnsNullWhenAnalyzerDisabled() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setAnalyzerEnabled(false);

        assertNull(service(properties).prepareAnalysisSettings());
    }

    @Test
    void prepareAnalysisSettingsBuildsDefaultAnalyzerSettings() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setAnalyzerEnabled(true);
        properties.setDefaultFilters(List.of("lowercase", "unique"));
        properties.setDefaultSearchFilters(List.of("lowercase"));

        Map<String, Object> settings = service(properties).prepareAnalysisSettings();

        Map<?, ?> analyzers = (Map<?, ?>) settings.get("analyzer");
        Map<?, ?> defaultAnalyzer = (Map<?, ?>) analyzers.get("default");
        Map<?, ?> defaultSearchAnalyzer = (Map<?, ?>) analyzers.get("default_search");
        assertEquals("custom", defaultAnalyzer.get("type"));
        assertEquals("standard", defaultAnalyzer.get("tokenizer"));
        assertEquals(List.of("html_strip"), defaultAnalyzer.get("char_filter"));
        assertEquals(List.of("lowercase", "unique"), defaultAnalyzer.get("filter"));
        assertEquals(List.of("lowercase"), defaultSearchAnalyzer.get("filter"));
    }

    @Test
    void prepareAnalysisSettingsReadsConfiguredResource() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setAnalyzerEnabled(true);
        properties.setAnalyzerPathFile(new ByteArrayResource("""
                {
                  "analyzer": {
                    "custom": {
                      "type": "custom",
                      "tokenizer": "keyword"
                    }
                  }
                }
                """.getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> settings = service(properties).prepareAnalysisSettings();

        Map<?, ?> analyzers = (Map<?, ?>) settings.get("analyzer");
        Map<?, ?> customAnalyzer = (Map<?, ?>) analyzers.get("custom");
        assertEquals("keyword", customAnalyzer.get("tokenizer"));
    }

    @Test
    void prepareAnalysisSettingsFallsBackToDefaultsWhenResourceCannotBeParsed() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setAnalyzerEnabled(true);
        properties.setDefaultFilters(List.of("lowercase"));
        properties.setDefaultSearchFilters(List.of("lowercase"));
        properties.setAnalyzerPathFile(new ByteArrayResource("not a json".getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> settings = service(properties).prepareAnalysisSettings();

        Map<?, ?> analyzers = (Map<?, ?>) settings.get("analyzer");
        assertTrue(analyzers.containsKey("default"));
        assertTrue(analyzers.containsKey("default_search"));
    }

    @Test
    void applySettingsMergesGeneralAndClassSpecificSettings() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setIndexSettings(new HashMap<>(Map.of(
                "max_result_window", 1000,
                "refresh_interval", "5s"
        )));
        properties.setClassSpecificIndexSettings(Map.of(
                "ElasticCase", Map.of("refresh_interval", "1s")
        ));
        HashMap<String, Object> settingMap = new HashMap<>();

        service(properties).applySettings(settingMap, ElasticCase.class);

        assertEquals(1000, settingMap.get("max_result_window"));
        assertEquals("1s", settingMap.get("refresh_interval"));
    }

    @Test
    void applyMappingSettingsCopiesConfiguredMappingSettings() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        Map<String, Object> mappingSettings = Map.of(
                "date_detection", false,
                "dynamic", "strict"
        );
        properties.setMappingSettings(mappingSettings);
        Document mapping = Document.from(new HashMap<>());

        service(properties).applyMappingSettings(mapping);

        assertSame(Boolean.FALSE, mapping.get("date_detection"));
        assertEquals("strict", mapping.get("dynamic"));
        assertTrue(mapping.keySet().containsAll(mappingSettings.keySet()));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // index administration
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void indexExistsReturnsResultOfElasticsearch() {
        when(indexOperations.exists()).thenReturn(true, false);
        ElasticIndexService service = service(properties());

        assertTrue(service.indexExists("some-index"));
        assertFalse(service.indexExists("some-index"));
    }

    @Test
    void indexExistsReturnsFalseWhenCheckFails() {
        when(indexOperations.exists()).thenThrow(new IllegalStateException("elastic is down"));

        assertFalse(service(properties()).indexExists("some-index"));
    }

    @Test
    void createIndexCreatesMissingIndexWithSettingsFromConfigurationAndClass() {
        DataConfigurationProperties.ElasticsearchProperties properties = properties();
        properties.setIndexSettings(new HashMap<>(Map.of("max_result_window", 1000)));
        when(indexOperations.exists()).thenReturn(false);
        when(indexOperations.create(any(Document.class))).thenReturn(true);

        assertTrue(service(properties).createIndex(TestDocument.class));

        ArgumentCaptor<Document> settings = ArgumentCaptor.forClass(Document.class);
        verify(indexOperations).create(settings.capture());
        assertEquals(1000, settings.getValue().get("max_result_window"));
        assertEquals(3L, settings.getValue().get("number_of_shards"));
        assertEquals(2L, settings.getValue().get("number_of_replicas"));
        assertNull(settings.getValue().get("analysis"));
    }

    @Test
    void createIndexAddsAnalysisSettingsWhenAnalyzerIsEnabled() {
        DataConfigurationProperties.ElasticsearchProperties properties = properties();
        properties.setAnalyzerEnabled(true);
        properties.setDefaultFilters(List.of("lowercase"));
        properties.setDefaultSearchFilters(List.of("lowercase"));
        when(indexOperations.exists()).thenReturn(false);
        when(indexOperations.create(any(Document.class))).thenReturn(true);

        service(properties).createIndex(TestDocument.class);

        ArgumentCaptor<Document> settings = ArgumentCaptor.forClass(Document.class);
        verify(indexOperations).create(settings.capture());
        assertNotNull(settings.getValue().get("analysis"));
    }

    @Test
    void createIndexUsesAtLeastOneShardAndReplicaForClassWithoutSettingAnnotation() {
        when(indexOperations.exists()).thenReturn(false);
        when(indexOperations.create(any(Document.class))).thenReturn(true);

        service(properties()).createIndex(PlainDocument.class);

        ArgumentCaptor<Document> settings = ArgumentCaptor.forClass(Document.class);
        verify(indexOperations).create(settings.capture());
        assertEquals(1L, settings.getValue().get("number_of_shards"));
        assertEquals(1L, settings.getValue().get("number_of_replicas"));
    }

    @Test
    void createIndexDoesNotRecreateExistingIndex() {
        when(indexOperations.exists()).thenReturn(true);

        assertFalse(service(properties()).createIndex(TestDocument.class));

        verify(indexOperations, never()).create(any(Document.class));
    }

    @Test
    void createIndexReturnsFalseWhenCreationFails() {
        when(indexOperations.exists()).thenReturn(false);
        when(indexOperations.create(any(Document.class))).thenThrow(new IllegalStateException("rejected"));

        assertFalse(service(properties()).createIndex(TestDocument.class));
    }

    @Test
    void createIndexReturnsFalseWhenIndexNameBeanCannotBeResolved() {
        when(context.getBean("testIndex")).thenThrow(new IllegalStateException("no such bean"));

        assertFalse(service(properties()).createIndex(TestDocument.class));

        verifyNoInteractions(indexOperations);
    }

    @Test
    void deleteIndexDeletesExistingIndex() {
        when(indexOperations.exists()).thenReturn(true);
        when(indexOperations.delete()).thenReturn(true);

        assertTrue(service(properties()).deleteIndex(PlainDocument.class));

        verify(indexOperations).delete();
    }

    @Test
    void deleteIndexIgnoresMissingIndex() {
        when(indexOperations.exists()).thenReturn(false);

        assertFalse(service(properties()).deleteIndex(PlainDocument.class));

        verify(indexOperations, never()).delete();
    }

    @Test
    void deleteIndexReturnsFalseWhenDeletionFails() {
        when(indexOperations.exists()).thenReturn(true);
        when(indexOperations.delete()).thenThrow(new IllegalStateException("rejected"));

        assertFalse(service(properties()).deleteIndex(PlainDocument.class));
    }

    @Test
    void openIndexReturnsAcknowledgement() {
        OpenResponse response = mock(OpenResponse.class);
        when(response.acknowledged()).thenReturn(true);
        doReturn(response).when(elasticsearchTemplate).execute(any());

        assertTrue(service(properties()).openIndex(PlainDocument.class));
    }

    @Test
    void openIndexReturnsFalseWhenNotAcknowledgedOrFailed() {
        OpenResponse response = mock(OpenResponse.class);
        when(response.acknowledged()).thenReturn(false);
        doReturn(response).when(elasticsearchTemplate).execute(any());
        ElasticIndexService service = service(properties());

        assertFalse(service.openIndex(PlainDocument.class));

        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).execute(any());
        assertFalse(service.openIndex(PlainDocument.class));
    }

    @Test
    void closeIndexReturnsAcknowledgement() {
        CloseIndexResponse response = mock(CloseIndexResponse.class);
        when(response.acknowledged()).thenReturn(true);
        doReturn(response).when(elasticsearchTemplate).execute(any());

        assertTrue(service(properties()).closeIndex(PlainDocument.class));
    }

    @Test
    void closeIndexReturnsFalseWhenNotAcknowledgedOrFailed() {
        CloseIndexResponse response = mock(CloseIndexResponse.class);
        when(response.acknowledged()).thenReturn(false);
        doReturn(response).when(elasticsearchTemplate).execute(any());
        ElasticIndexService service = service(properties());

        assertFalse(service.closeIndex(PlainDocument.class));

        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).execute(any());
        assertFalse(service.closeIndex(PlainDocument.class));
    }

    @Test
    void putMappingGeneratesMappingFromClassAppliesSettingsAndPutsItToIndex() {
        DataConfigurationProperties.ElasticsearchProperties properties = properties();
        properties.setMappingSettings(Map.of("dynamic", "strict"));
        IndexOperations classOperations = mock(IndexOperations.class);
        doReturn(classOperations).when(elasticsearchTemplate).indexOps(PlainDocument.class);
        when(classOperations.createMapping()).thenReturn(Document.from(new HashMap<>()));
        when(indexOperations.putMapping(any(Document.class))).thenReturn(true);

        assertTrue(service(properties).putMapping(PlainDocument.class));

        ArgumentCaptor<Document> mapping = ArgumentCaptor.forClass(Document.class);
        verify(indexOperations).putMapping(mapping.capture());
        assertEquals("strict", mapping.getValue().get("dynamic"));
    }

    @Test
    void putMappingReturnsFalseWhenRequestFails() {
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).indexOps(PlainDocument.class);

        assertFalse(service(properties()).putMapping(PlainDocument.class));
    }

    @Test
    void putTemplateReturnsAcknowledgement() {
        AcknowledgedResponse response = mock(AcknowledgedResponse.class);
        when(response.acknowledged()).thenReturn(true);
        doReturn(response).when(elasticsearchTemplate).execute(any());

        assertTrue(service(properties()).putTemplate("template", "{}"));
    }

    @Test
    void putTemplateReturnsFalseWhenRequestFails() {
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).execute(any());

        assertFalse(service(properties()).putTemplate("template", "{}"));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // direct document access
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void indexWritesDocumentUnderIdFromIdAnnotatedField() {
        TestDocument source = new TestDocument("doc-42");
        when(elasticsearchTemplate.index(any(IndexQuery.class), any(IndexCoordinates.class))).thenReturn("doc-42");

        String id = service(properties()).index(TestDocument.class, source);

        assertEquals("doc-42", id);
        ArgumentCaptor<IndexQuery> query = ArgumentCaptor.forClass(IndexQuery.class);
        ArgumentCaptor<IndexCoordinates> coordinates = ArgumentCaptor.forClass(IndexCoordinates.class);
        verify(elasticsearchTemplate).index(query.capture(), coordinates.capture());
        assertEquals("doc-42", query.getValue().getId());
        assertSame(source, query.getValue().getObject());
        assertEquals("resolved-index", coordinates.getValue().getIndexName());
    }

    @Test
    void indexFailureIsNotSwallowed() {
        when(elasticsearchTemplate.index(any(IndexQuery.class), any(IndexCoordinates.class))).thenThrow(new IllegalStateException("rejected"));
        ElasticIndexService service = service(properties());
        TestDocument source = new TestDocument("doc-1");

        assertThrows(IllegalStateException.class, () -> service.index(TestDocument.class, source));
    }

    @Test
    void searchReturnsHitsOfResolvedIndex() {
        Query query = mock(Query.class);
        SearchHits<?> hits = mock(SearchHits.class);
        doReturn(hits).when(elasticsearchTemplate).search(eq(query), eq(PlainDocument.class), any(IndexCoordinates.class));

        assertSame(hits, service(properties()).search(query, PlainDocument.class));
    }

    @Test
    void searchReturnsNullWhenSearchFails() {
        Query query = mock(Query.class);
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).search(eq(query), eq(PlainDocument.class), any(IndexCoordinates.class));

        assertNull(service(properties()).search(query, PlainDocument.class));
    }

    @Test
    void scrollStartsAndContinuesWithSixtySecondsKeepAlive() {
        Query query = mock(Query.class);
        SearchScrollHits<?> first = mock(SearchScrollHits.class);
        SearchScrollHits<?> next = mock(SearchScrollHits.class);
        doReturn(first).when(elasticsearchTemplate).searchScrollStart(eq(60000L), eq(query), eq(PlainDocument.class), any(IndexCoordinates.class));
        doReturn(next).when(elasticsearchTemplate).searchScrollContinue(eq("scroll-1"), eq(60000L), eq(PlainDocument.class), any(IndexCoordinates.class));
        ElasticIndexService service = service(properties());

        assertSame(first, service.scrollFirst(query, PlainDocument.class));
        assertSame(next, service.scroll("scroll-1", PlainDocument.class));
    }

    @Test
    void scrollReturnsNullWhenRequestFails() {
        Query query = mock(Query.class);
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).searchScrollStart(eq(60000L), eq(query), eq(PlainDocument.class), any(IndexCoordinates.class));
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).searchScrollContinue(eq("scroll-1"), eq(60000L), eq(PlainDocument.class), any(IndexCoordinates.class));
        ElasticIndexService service = service(properties());

        assertNull(service.scrollFirst(query, PlainDocument.class));
        assertNull(service.scroll("scroll-1", PlainDocument.class));
    }

    @Test
    void clearScrollHitsReleasesScrollContexts() {
        service(properties()).clearScrollHits(List.of("scroll-1", "scroll-2"));

        verify(elasticsearchTemplate).searchScrollClear(List.of("scroll-1", "scroll-2"));
    }

    @Test
    void clearScrollHitsSwallowsFailure() {
        doThrow(new IllegalStateException("elastic is down")).when(elasticsearchTemplate).searchScrollClear(anyList());

        assertDoesNotThrow(() -> service(properties()).clearScrollHits(List.of("scroll-1")));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // bulkIndex
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void bulkIndexWritesCasesAndTheirTasksInSeparateBulkRequests() throws Exception {
        Case first = aCase("case-1");
        Case second = aCase("case-2");
        casesInMongo(first, second);
        tasksInMongo(aTask("task-1"));
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        assertEquals(2, sentBatches.size());
        assertEquals(List.of(CASE_INDEX, CASE_INDEX), updatedIndices(sentBatches.get(0)));
        assertEquals(List.of("case-1", "case-2"), updatedIds(sentBatches.get(0)));
        assertEquals(List.of(TASK_INDEX), updatedIndices(sentBatches.get(1)));
        assertEquals(List.of("task-1"), updatedIds(sentBatches.get(1)));
    }

    @Test
    void bulkIndexSelectsCasesModifiedAfterLastRunMinusTwoMinutes() throws Exception {
        casesInMongo(aCase("case-1"));
        tasksInMongo();
        bulkRequestsSucceed();
        LocalDateTime lastRun = LocalDateTime.of(2026, 1, 2, 12, 0);

        service(bulkProperties(10, 10)).bulkIndex(false, lastRun, null, null);

        org.bson.Document lastModified = (org.bson.Document) countedCaseQuery().getQueryObject().get("lastModified");
        assertTrue(lastModified.containsKey("$lt"));
        assertEquals(lastRun.minusMinutes(2), lastModified.get("$gt"));
    }

    @Test
    void bulkIndexWithIndexAllHasNoLowerBound() throws Exception {
        casesInMongo(aCase("case-1"));
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndex(true, LocalDateTime.of(2026, 1, 2, 12, 0), null, null);

        org.bson.Document lastModified = (org.bson.Document) countedCaseQuery().getQueryObject().get("lastModified");
        assertTrue(lastModified.containsKey("$lt"));
        assertFalse(lastModified.containsKey("$gt"));
    }

    @Test
    void bulkIndexWithoutLastRunHasNoLowerBound() throws Exception {
        casesInMongo(aCase("case-1"));
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndex(false, null, null, null);

        org.bson.Document lastModified = (org.bson.Document) countedCaseQuery().getQueryObject().get("lastModified");
        assertFalse(lastModified.containsKey("$gt"));
    }

    @Test
    void bulkIndexDoesNothingWhenNoCaseMatches() throws Exception {
        when(mongoTemplate.count(any(org.springframework.data.mongodb.core.query.Query.class), eq(Case.class))).thenReturn(0L);

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        verify(mongoTemplate, never()).stream(any(org.springframework.data.mongodb.core.query.Query.class), eq(Case.class));
        verifyNoInteractions(elasticsearchClient);
    }

    @Test
    void bulkIndexUsesPassedBatchSizesInsteadOfConfiguredOnes() throws Exception {
        casesInMongo(aCase("case-1"), aCase("case-2"), aCase("case-3"));
        tasksInMongo(aTask("task-1"), aTask("task-2"));
        bulkRequestsSucceed();

        service(bulkProperties(100, 100)).bulkIndex(true, null, 2, 1);

        assertEquals(List.of(2, 1), operationCounts(CASE_INDEX));
        // the tasks are indexed once per case batch, the mocked repository returns both tasks every time
        assertEquals(List.of(1, 1, 1, 1), operationCounts(TASK_INDEX));
    }

    @Test
    void bulkIndexUsesConfiguredBatchSizesWhenNoneArePassed() throws Exception {
        casesInMongo(aCase("case-1"), aCase("case-2"), aCase("case-3"));
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(2, 100)).bulkIndex(true, null, null, null);

        assertEquals(List.of(2, 1), operationCounts(CASE_INDEX));
    }

    @Test
    void bulkIndexLoadsTasksOfEachCaseBatchByCaseIds() throws Exception {
        casesInMongo(aCase("case-1"), aCase("case-2"));
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        assertEquals(List.of(List.of("case-1", "case-2")), taskQueryCaseIds);
    }

    @Test
    void bulkIndexLoadsMissingProcessAndSetsMissingModificationTime() throws Exception {
        Case useCase = aCase("case-1");
        ObjectId processId = new ObjectId();
        PetriNet process = mock(PetriNet.class);
        when(useCase.getPetriNet()).thenReturn(null);
        when(useCase.getPetriNetObjectId()).thenReturn(processId);
        when(useCase.getLastModified()).thenReturn(null);
        when(petriNetService.get(processId)).thenReturn(process);
        casesInMongo(useCase);
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        verify(useCase).setPetriNet(process);
        verify(useCase).setLastModified(any(LocalDateTime.class));
    }

    @Test
    void bulkIndexSplitsFailedBulkRequestInHalvesAndRetriesThem() throws Exception {
        casesInMongo(aCase("case-1"), aCase("case-2"));
        tasksInMongo();
        bulkRequestsBehave((call, operations) -> {
            if (operations.size() > 1) {
                throw elasticsearchException();
            }
            return okResponse;
        });

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        assertEquals(List.of(2, 1, 1), operationCounts(CASE_INDEX));
    }

    @Test
    void bulkIndexSplitsBulkRequestWhenResponseContainsFailedItems() throws Exception {
        casesInMongo(aCase("case-1"), aCase("case-2"));
        tasksInMongo();
        BulkResponseItem failedItem = mock(BulkResponseItem.class);
        when(failedItem.id()).thenReturn("case-1");
        when(failedItem.status()).thenReturn(400);
        when(failedItem.error()).thenReturn(ErrorCause.of(cause -> cause.type("mapper_parsing_exception").reason("bad document")));
        BulkResponse failedResponse = mock(BulkResponse.class);
        when(failedResponse.items()).thenReturn(List.of(failedItem));
        bulkRequestsBehave((call, operations) -> call == 1 ? failedResponse : okResponse);

        service(bulkProperties(10, 10)).bulkIndex(true, null, null, null);

        assertEquals(List.of(2, 1, 1), operationCounts(CASE_INDEX));
    }

    @Test
    void bulkIndexSkipsSingleOperationThatKeepsFailing() throws Exception {
        casesInMongo(aCase("case-1"));
        tasksInMongo();
        bulkRequestsBehave((call, operations) -> {
            throw elasticsearchException();
        });

        assertDoesNotThrow(() -> service(bulkProperties(10, 10)).bulkIndex(true, null, null, null));

        assertEquals(List.of(1), operationCounts(CASE_INDEX));
    }

    @Test
    void bulkIndexContinuesWhenBulkRequestFailsWithUnexpectedError() throws Exception {
        casesInMongo(aCase("case-1"));
        tasksInMongo(aTask("task-1"));
        bulkRequestsBehave((call, operations) -> {
            if (call == 1) {
                throw new IOException("connection reset");
            }
            return okResponse;
        });

        assertDoesNotThrow(() -> service(bulkProperties(10, 10)).bulkIndex(true, null, null, null));

        assertEquals(List.of(1), operationCounts(CASE_INDEX));
        assertEquals(List.of(1), operationCounts(TASK_INDEX));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // bulkIndexCases
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void bulkIndexCasesWritesGivenCasesAndTheirTasks() throws Exception {
        tasksInMongo(aTask("task-1"), aTask("task-2"));
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndexCases(List.of(aCase("case-1"), aCase("case-2")));

        assertEquals(2, sentBatches.size());
        assertEquals(List.of("case-1", "case-2"), updatedIds(sentBatches.get(0)));
        assertEquals(List.of("task-1", "task-2"), updatedIds(sentBatches.get(1)));
        verify(mongoTemplate, never()).count(any(org.springframework.data.mongodb.core.query.Query.class), eq(Case.class));
    }

    @Test
    void bulkIndexCasesSplitsCasesByConfiguredCaseBatchSize() throws Exception {
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(2, 10)).bulkIndexCases(List.of(aCase("case-1"), aCase("case-2"), aCase("case-3")));

        assertEquals(List.of(2, 1), operationCounts(CASE_INDEX));
    }

    @Test
    void bulkIndexCasesLoadsTasksByIdsOfEveryBatch() throws Exception {
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(2, 10)).bulkIndexCases(List.of(aCase("case-1"), aCase("case-2"), aCase("case-3")));

        assertEquals(List.of(List.of("case-1", "case-2"), List.of("case-3")), taskQueryCaseIds);
    }

    @Test
    void bulkIndexCasesIgnoresNullAndEmptyInput() throws Exception {
        ElasticIndexService service = service(bulkProperties(10, 10));

        service.bulkIndexCases(null);
        service.bulkIndexCases(List.of());

        verifyNoInteractions(elasticsearchClient, mongoTemplate, caseMappingService);
    }

    @Test
    void bulkIndexCasesRepairsDocumentsThatAreAlreadyUpToDate() throws Exception {
        // the case is written even though nothing indicates it is stale: the method is a forced reindex
        Case useCase = aCase("case-1");
        when(useCase.getLastModified()).thenReturn(LocalDateTime.of(2020, 1, 1, 0, 0));
        tasksInMongo();
        bulkRequestsSucceed();

        service(bulkProperties(10, 10)).bulkIndexCases(List.of(useCase));

        assertEquals(List.of(1), operationCounts(CASE_INDEX));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------------------------------

    private ElasticIndexService service(DataConfigurationProperties.ElasticsearchProperties properties) {
        return new ElasticIndexService(
                context,
                elasticsearchTemplate,
                elasticsearchClient,
                mongoTemplate,
                caseMappingService,
                taskMappingService,
                petriNetService,
                properties
        );
    }

    private DataConfigurationProperties.ElasticsearchProperties properties() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setIndex(Map.of(
                DataConfigurationProperties.ElasticsearchProperties.CASE_INDEX, CASE_INDEX,
                DataConfigurationProperties.ElasticsearchProperties.TASK_INDEX, TASK_INDEX
        ));
        return properties;
    }

    private DataConfigurationProperties.ElasticsearchProperties bulkProperties(int caseBatchSize, int taskBatchSize) {
        DataConfigurationProperties.ElasticsearchProperties properties = properties();
        properties.getBatch().setCaseBatchSize(caseBatchSize);
        properties.getBatch().setTaskBatchSize(taskBatchSize);
        ElasticsearchConverter converter = mock(ElasticsearchConverter.class);
        when(elasticsearchTemplate.getElasticsearchConverter()).thenReturn(converter);
        when(converter.mapObject(any())).thenAnswer(invocation -> Document.create());
        return properties;
    }

    private Case aCase(String id) {
        Case useCase = mock(Case.class);
        when(useCase.getStringId()).thenReturn(id);
        when(useCase.getPetriNet()).thenReturn(mock(PetriNet.class));
        when(useCase.getLastModified()).thenReturn(LocalDateTime.now());
        ElasticCase document = new ElasticCase() {
        };
        document.setId(id);
        when(caseMappingService.transform(useCase)).thenReturn(document);
        return useCase;
    }

    private Task aTask(String id) {
        Task task = mock(Task.class);
        ElasticTask document = new ElasticTask() {
        };
        document.setId(id);
        when(taskMappingService.transform(task)).thenReturn(document);
        return task;
    }

    private void casesInMongo(Case... cases) {
        when(mongoTemplate.count(any(org.springframework.data.mongodb.core.query.Query.class), eq(Case.class))).thenReturn((long) cases.length);
        when(mongoTemplate.stream(any(org.springframework.data.mongodb.core.query.Query.class), eq(Case.class))).thenAnswer(invocation -> Stream.of(cases));
    }

    /**
     * The service clears the list of case ids after each batch and the query keeps a reference to it, so the ids are
     * recorded at the moment the query is executed.
     */
    private void tasksInMongo(Task... tasks) {
        when(mongoTemplate.count(any(org.springframework.data.mongodb.core.query.Query.class), eq(Task.class))).thenAnswer(invocation -> {
            org.springframework.data.mongodb.core.query.Query query = invocation.getArgument(0);
            Object ids = ((org.bson.Document) query.getQueryObject().get("caseId")).get("$in");
            taskQueryCaseIds.add(ids instanceof Collection<?> collection ? new ArrayList<>(collection) : Arrays.asList((Object[]) ids));
            return (long) tasks.length;
        });
        when(mongoTemplate.stream(any(org.springframework.data.mongodb.core.query.Query.class), eq(Task.class))).thenAnswer(invocation -> Stream.of(tasks));
    }

    private void bulkRequestsSucceed() throws IOException {
        bulkRequestsBehave((call, operations) -> okResponse);
    }

    /**
     * Describes how Elasticsearch answers the n-th bulk request.
     */
    @FunctionalInterface
    private interface BulkBehavior {
        BulkResponse respond(int call, List<BulkOperation> operations) throws Exception;
    }

    /**
     * The service clears the list of operations after a batch was sent and the request keeps a reference to it, so a
     * snapshot of every batch is recorded at the moment the request is sent.
     */
    private void bulkRequestsBehave(BulkBehavior behavior) throws IOException {
        when(elasticsearchClient.bulk(any(BulkRequest.class))).thenAnswer(invocation -> {
            BulkRequest request = invocation.getArgument(0);
            List<BulkOperation> operations = new ArrayList<>(request.operations());
            sentBatches.add(operations);
            return behavior.respond(sentBatches.size(), operations);
        });
    }

    private ElasticsearchException elasticsearchException() {
        return new ElasticsearchException("bulk", ErrorResponse.of(response -> response
                .error(ErrorCause.of(cause -> cause.type("es_rejected_execution_exception").reason("rejected")))
                .status(429)));
    }

    /**
     * @return the number of operations of every bulk request that targeted the given index, in the order they were sent
     */
    private List<Integer> operationCounts(String index) {
        return sentBatches.stream()
                .filter(operations -> index.equals(updatedIndices(operations).getFirst()))
                .map(List::size)
                .toList();
    }

    private List<String> updatedIndices(List<BulkOperation> operations) {
        return operations.stream().map(operation -> operation.update().index()).toList();
    }

    private List<String> updatedIds(List<BulkOperation> operations) {
        return operations.stream().map(operation -> operation.update().id()).toList();
    }

    private org.springframework.data.mongodb.core.query.Query countedCaseQuery() {
        ArgumentCaptor<org.springframework.data.mongodb.core.query.Query> query = ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Query.class);
        verify(mongoTemplate).count(query.capture(), eq(Case.class));
        return query.getValue();
    }

    @org.springframework.data.elasticsearch.annotations.Document(indexName = "#{@testIndex}")
    @Setting(shards = 3, replicas = 2)
    private static class TestDocument {

        @Id
        private final String id;

        private TestDocument(String id) {
            this.id = id;
        }
    }

    @org.springframework.data.elasticsearch.annotations.Document(indexName = "plain-index")
    private static class PlainDocument {

        @Id
        private String id;
    }
}
