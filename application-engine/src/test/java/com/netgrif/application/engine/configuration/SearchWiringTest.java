package com.netgrif.application.engine.configuration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.netgrif.application.engine.auth.repository.AuthorityRepository;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.domain.ElasticCaseRepository;
import com.netgrif.application.engine.elastic.domain.ElasticPetriNetRepository;
import com.netgrif.application.engine.elastic.domain.ElasticTaskRepository;
import com.netgrif.application.engine.elastic.service.ElasticIndexService;
import com.netgrif.application.engine.elastic.service.ElasticPetriNetService;
import com.netgrif.application.engine.elastic.service.ElasticTaskQueueManager;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseMappingService;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCasePrioritySearch;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseService;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticTaskMappingService;
import com.netgrif.application.engine.importer.service.FieldFactory;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.opensearch.OpenSearchEngineOperations;
import com.netgrif.application.engine.workflow.service.CaseEventHandler;
import com.netgrif.application.engine.workflow.service.interfaces.ITaskService;
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowService;
import org.junit.jupiter.api.Test;
import org.opensearch.data.client.osc.OpenSearchTemplate;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class SearchWiringTest {

    private static final String SELECTOR = "netgrif.engine.data.search.engine";

    private ApplicationContextRunner elasticsearchRunner() {
        return baseRunner(ElasticsearchConfiguration.class);
    }

    private ApplicationContextRunner opensearchRunner() {
        return opensearchRunner(properties -> {
        });
    }

    private ApplicationContextRunner opensearchRunner(Consumer<DataConfigurationProperties.ElasticsearchProperties> customizer) {
        return baseRunner(OpenSearchClientConfiguration.class, customizer).withPropertyValues(SELECTOR + "=opensearch");
    }

    private ApplicationContextRunner baseRunner(Class<?> clientConfiguration) {
        return baseRunner(clientConfiguration, properties -> {
        });
    }

    private ApplicationContextRunner baseRunner(Class<?> clientConfiguration, Consumer<DataConfigurationProperties.ElasticsearchProperties> customizer) {
        return new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                .withUserConfiguration(clientConfiguration)
                .withBean(DataConfigurationProperties.ElasticsearchProperties.class, () -> {
                    DataConfigurationProperties.ElasticsearchProperties properties = properties();
                    customizer.accept(properties);
                    return properties;
                });
    }

    private ApplicationContextRunner withServices(ApplicationContextRunner runner) {
        return runner
                .withUserConfiguration(ElasticServiceConfiguration.class)
                .withBean(ElasticPetriNetService.class)
                .withBean(ElasticIndexService.class)
                .withBean(ElasticCaseRepository.class, () -> mock(ElasticCaseRepository.class))
                .withBean(ElasticPetriNetRepository.class, () -> mock(ElasticPetriNetRepository.class))
                .withBean(IPetriNetService.class, () -> mock(IPetriNetService.class))
                .withBean(IWorkflowService.class, () -> mock(IWorkflowService.class))
                .withBean(ITaskService.class, () -> mock(ITaskService.class))
                .withBean(IElasticCasePrioritySearch.class, () -> mock(IElasticCasePrioritySearch.class))
                .withBean(IElasticCaseMappingService.class, () -> mock(IElasticCaseMappingService.class))
                .withBean(IElasticTaskMappingService.class, () -> mock(IElasticTaskMappingService.class))
                .withBean(ElasticTaskQueueManager.class, () -> mock(ElasticTaskQueueManager.class))
                .withBean(MongoTemplate.class, () -> mock(MongoTemplate.class));
    }

    private ApplicationContextRunner withSearchConfiguration(ApplicationContextRunner runner) {
        return runner
                .withUserConfiguration(SearchConfiguration.class)
                .withBean(IElasticCaseService.class, () -> mock(IElasticCaseService.class))
                .withInitializer(context -> context.getBeanFactory().registerSingleton("fieldFactory", mock(FieldFactory.class)))
                .withBean(IWorkflowService.class, () -> mock(IWorkflowService.class));
    }

    @Test
    void defaultModeExposesElasticsearchBeans() {
        elasticsearchRunner().run(this::assertElasticsearchBeansExist);
    }

    @Test
    void explicitElasticsearchSelectorBehavesLikeDefault() {
        elasticsearchRunner().withPropertyValues(SELECTOR + "=elasticsearch").run(this::assertElasticsearchBeansExist);
    }

    @Test
    void opensearchSelectorDoesNotCreateElasticsearchConfiguration() {
        elasticsearchRunner().withPropertyValues(SELECTOR + "=opensearch").run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals(0, context.getBeanNamesForType(ElasticsearchConfiguration.class).length);
            assertEquals(0, context.getBeanNamesForType(ElasticsearchClient.class).length);
            assertEquals(0, context.getBeanNamesForType(SearchEngineOperations.class).length);
            assertEquals(0, context.getBeanNamesForType(ElasticsearchOperations.class).length);
            assertFalse(context.containsBean("elasticsearchClientConfiguration"));
        });
    }

    @Test
    void opensearchConfigurationIsNotCreatedInElasticsearchMode() {
        baseRunner(OpenSearchClientConfiguration.class).run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals(0, context.getBeanNamesForType(OpenSearchClientConfiguration.class).length);
            assertEquals(0, context.getBeanNamesForType(SearchEngineOperations.class).length);
        });
        baseRunner(OpenSearchClientConfiguration.class).withPropertyValues(SELECTOR + "=elasticsearch").run(context ->
                assertEquals(0, context.getBeanNamesForType(OpenSearchClientConfiguration.class).length));
    }

    @Test
    void opensearchSelectorYieldsOpenSearchOperationsWithoutElasticsearchClient() {
        opensearchRunner().run(context -> {
            assertNull(context.getStartupFailure());
            assertEquals(1, context.getBeanNamesForType(OpenSearchClientConfiguration.class).length);
            assertEquals(0, context.getBeanNamesForType(ElasticsearchClient.class).length);
            assertEquals(0, context.getBeanNamesForType(ElasticsearchConfiguration.class).length);

            SearchEngineOperations searchEngineOperations = context.getBean(SearchEngineOperations.class);
            assertInstanceOf(OpenSearchEngineOperations.class, searchEngineOperations);
            assertEquals(SearchEngineType.OPENSEARCH, searchEngineOperations.type());

            assertEquals(1, context.getBeansOfType(ElasticsearchOperations.class).size());
            ElasticsearchOperations operations = context.getBean(ElasticsearchOperations.class);
            assertInstanceOf(OpenSearchTemplate.class, operations);
            assertSame(operations, context.getBean("elasticsearchOperations"));
            assertSame(operations, context.getBean("elasticsearchTemplate"));
            assertSame(operations, ReflectionTestUtils.getField(searchEngineOperations, "elasticsearchOperations"));
            assertTrue(context.getBeanFactory().getBeanDefinition("elasticsearchOperations").isPrimary());
        });
    }

    @Test
    void opensearchSelectorFailsFastWhenOnlyOneCredentialIsConfigured() {
        opensearchRunner(properties -> properties.setUsername("admin")).run(context -> {
            assertNotNull(context.getStartupFailure());
            assertTrue(rootMessage(context.getStartupFailure()).contains("username"));
            assertTrue(rootMessage(context.getStartupFailure()).contains("together"));
        });
    }

    @Test
    void primaryOperationsAreInjectedWhenSecondOperationsBeanExists() {
        assertPrimaryOperationsInjected(withServices(elasticsearchRunner()), ElasticsearchTemplate.class);
    }

    @Test
    void primaryOpenSearchOperationsAreInjectedWhenSecondOperationsBeanExists() {
        assertPrimaryOperationsInjected(withServices(opensearchRunner()), OpenSearchTemplate.class);
    }

    @Test
    void searchConfigurationWiresIndexBeansAndOnlyElasticsearchRepositoriesInElasticsearchMode() {
        withSearchConfiguration(elasticsearchRunner()).run(this::assertSearchConfigurationBeans);
    }

    @Test
    void searchConfigurationWiresIndexBeansAndOnlyElasticsearchRepositoriesInOpenSearchMode() {
        withSearchConfiguration(opensearchRunner()).run(this::assertSearchConfigurationBeans);
    }

    @Test
    void searchEngineSelectorDefaultsToElasticsearch() {
        assertEquals(SearchEngineType.ELASTICSEARCH, new DataConfigurationProperties().getSearch().getEngine());
    }

    private void assertPrimaryOperationsInjected(ApplicationContextRunner runner, Class<? extends ElasticsearchOperations> expectedType) {
        ElasticsearchOperations eventLogOperations = mock(ElasticsearchOperations.class);

        runner.withBean("eventLogElasticsearchOperations", ElasticsearchOperations.class, () -> eventLogOperations)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertEquals(2, context.getBeansOfType(ElasticsearchOperations.class).size());
                    ElasticsearchOperations primary = context.getBean(ElasticsearchOperations.class);
                    assertInstanceOf(expectedType, primary);
                    assertSame(context.getBean("elasticsearchOperations"), primary);
                    assertSame(context.getBean("elasticsearchTemplate"), primary);

                    assertSame(primary, ReflectionTestUtils.getField(context.getBean(SearchEngineOperations.class), "elasticsearchOperations"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean("elasticCaseService"), "template"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean("reindexingTaskElasticCaseService"), "template"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean("elasticTaskService"), "template"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean("reindexingTaskElasticTaskService"), "template"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean(ElasticPetriNetService.class), "template"));
                    assertSame(primary, ReflectionTestUtils.getField(context.getBean(ElasticIndexService.class), "elasticsearchOperations"));
                    assertSame(context.getBean(SearchEngineOperations.class), ReflectionTestUtils.getField(context.getBean(ElasticIndexService.class), "searchEngineOperations"));
                    assertTrue(context.getBean("elasticCaseService") instanceof IElasticCaseService);
                });
    }

    private void assertSearchConfigurationBeans(AssertableApplicationContext context) {
        assertNull(context.getStartupFailure());
        assertEquals("petri-net-index", context.getBean("elasticPetriNetIndex"));
        assertEquals("case-index", context.getBean("elasticCaseIndex"));
        assertEquals("task-index", context.getBean("elasticTaskIndex"));
        assertEquals("0 0 * * * *", context.getBean("springElasticsearchReindex"));
        assertEquals(1, context.getBeansOfType(CaseEventHandler.class).size());
        assertEquals(1, context.getBeansOfType(ElasticCaseRepository.class).size());
        assertEquals(1, context.getBeansOfType(ElasticTaskRepository.class).size());
        assertEquals(1, context.getBeansOfType(ElasticPetriNetRepository.class).size());
        assertEquals(0, context.getBeansOfType(AuthorityRepository.class).size());
    }

    private void assertElasticsearchBeansExist(AssertableApplicationContext context) {
        assertNull(context.getStartupFailure());
        assertEquals(1, context.getBeansOfType(ElasticsearchClient.class).size());
        assertEquals(1, context.getBeansOfType(ElasticsearchOperations.class).size());
        SearchEngineOperations searchEngineOperations = context.getBean(SearchEngineOperations.class);
        assertEquals(SearchEngineType.ELASTICSEARCH, searchEngineOperations.type());
        assertSame(context.getBean("elasticsearchOperations"), ReflectionTestUtils.getField(searchEngineOperations, "elasticsearchOperations"));
        assertTrue(context.containsBean("elasticsearchClientConfiguration"));
    }

    private String rootMessage(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage();
    }

    private static DataConfigurationProperties.ElasticsearchProperties properties() {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setReindex("0 0 * * * *");
        properties.setIndex(Map.of(
                DataConfigurationProperties.ElasticsearchProperties.PETRI_NET_INDEX, "petri-net-index",
                DataConfigurationProperties.ElasticsearchProperties.CASE_INDEX, "case-index",
                DataConfigurationProperties.ElasticsearchProperties.TASK_INDEX, "task-index"));
        return properties;
    }
}
