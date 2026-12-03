package com.netgrif.application.engine.startup.runner;

import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticCase;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticTask;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticIndexService;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.SearchEngineType;
import com.netgrif.application.engine.search.SearchServerInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ElasticsearchRunnerTest {

    private DataConfigurationProperties.ElasticsearchProperties properties;
    private IElasticIndexService indexService;
    private SearchEngineOperations searchEngineOperations;

    @BeforeEach
    void setUp() {
        properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setDrop(false);
        properties.setVerifyServer(false);
        indexService = mock(IElasticIndexService.class);
        searchEngineOperations = mock(SearchEngineOperations.class);
        when(searchEngineOperations.type()).thenReturn(SearchEngineType.OPENSEARCH);
        when(indexService.indexExists(any())).thenReturn(true);
    }

    @Test
    void openSearchModeFailsStartupWhenAMappingIsNotApplied() {
        when(indexService.putMapping(ElasticPetriNet.class)).thenReturn(true);
        when(indexService.putMapping(ElasticCase.class)).thenReturn(false);

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> runner().run(new DefaultApplicationArguments()));

        assertTrue(exception.getMessage().contains("could not be applied to the search engine opensearch"));
        assertTrue(exception.getMessage().contains("[case-index]"));
        verify(indexService, never()).putMapping(ElasticTask.class);
    }

    @Test
    void openSearchModeFailsStartupWhenTheFirstMappingIsRejected() {
        when(indexService.putMapping(any())).thenReturn(false);

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> runner().run(new DefaultApplicationArguments()));

        assertTrue(exception.getMessage().contains("could not be applied to the search engine opensearch"));
        assertTrue(exception.getMessage().contains("[petri-net-index]"));
    }

    @Test
    void elasticsearchModeIgnoresMappingFailuresAsBefore() {
        when(searchEngineOperations.type()).thenReturn(SearchEngineType.ELASTICSEARCH);
        when(searchEngineOperations.serverInfo()).thenReturn(new SearchServerInfo("elasticsearch", "8.19.15"));
        when(indexService.putMapping(any())).thenReturn(false);

        assertDoesNotThrow(() -> runner().run(new DefaultApplicationArguments()));

        verify(indexService).putMapping(ElasticPetriNet.class);
        verify(indexService).putMapping(ElasticCase.class);
        verify(indexService).putMapping(ElasticTask.class);
    }

    @Test
    void openSearchModeAcceptsSuccessfulMappings() {
        when(indexService.putMapping(any())).thenReturn(true);

        assertDoesNotThrow(() -> runner().run(new DefaultApplicationArguments()));

        assertEquals(3, mockingDetails(indexService).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("putMapping")).count());
    }

    @Test
    void openSearchModeVerifiesTheServerBeforeTouchingIndices() {
        properties.setVerifyServer(true);
        when(searchEngineOperations.serverInfo()).thenReturn(new SearchServerInfo("elasticsearch", "8.19.15"));

        assertThrows(IllegalStateException.class, () -> runner().run(new DefaultApplicationArguments()));

        verifyNoInteractions(indexService);
    }

    private ElasticsearchRunner runner() {
        return new ElasticsearchRunner(properties, indexService, searchEngineOperations, "petri-net-index", "case-index", "task-index");
    }
}
