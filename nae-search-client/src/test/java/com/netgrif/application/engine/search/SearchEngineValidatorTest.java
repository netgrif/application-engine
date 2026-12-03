package com.netgrif.application.engine.search;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchEngineValidatorTest {

    @Test
    void completeOrAbsentCredentialsAreAccepted() {
        TestConnectionSettings none = new TestConnectionSettings();
        TestConnectionSettings both = new TestConnectionSettings();
        both.setUsername("admin");
        both.setPassword("secret");
        TestConnectionSettings tokenOnly = new TestConnectionSettings();
        tokenOnly.setToken("token");
        TestConnectionSettings blankPair = new TestConnectionSettings();
        blankPair.setUsername(" ");
        blankPair.setPassword("");

        assertDoesNotThrow(() -> SearchEngineValidator.validateCredentials(none));
        assertDoesNotThrow(() -> SearchEngineValidator.validateCredentials(both));
        assertDoesNotThrow(() -> SearchEngineValidator.validateCredentials(tokenOnly));
        assertDoesNotThrow(() -> SearchEngineValidator.validateCredentials(blankPair));
    }

    @Test
    void partialCredentialsAreRejectedWithoutRevealingValues() {
        TestConnectionSettings onlyUsername = new TestConnectionSettings();
        onlyUsername.setUsername("admin");
        TestConnectionSettings onlyPassword = new TestConnectionSettings();
        onlyPassword.setPassword("secret");

        IllegalStateException first = assertThrows(IllegalStateException.class, () -> SearchEngineValidator.validateCredentials(onlyUsername));
        IllegalStateException second = assertThrows(IllegalStateException.class, () -> SearchEngineValidator.validateCredentials(onlyPassword));

        assertTrue(first.getMessage().contains("together"));
        assertTrue(second.getMessage().contains("together"));
        assertTrue(!first.getMessage().contains("admin") && !second.getMessage().contains("secret"));
    }

    @Test
    void openSearchServerMustReportOpenSearchDistribution() {
        SearchEngineOperations operations = operations(SearchEngineType.OPENSEARCH, new SearchServerInfo("opensearch", "2.19.7"));

        assertDoesNotThrow(() -> SearchEngineValidator.verifyServer(operations, new TestConnectionSettings()));
    }

    @Test
    void openSearchModeAgainstElasticsearchServerFailsWithClearMessage() {
        SearchEngineOperations operations = operations(SearchEngineType.OPENSEARCH, new SearchServerInfo("elasticsearch", "8.19.15"));

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> SearchEngineValidator.verifyServer(operations, new TestConnectionSettings()));

        assertTrue(exception.getMessage().contains("opensearch"));
        assertTrue(exception.getMessage().contains("elasticsearch"));
        assertTrue(exception.getMessage().contains("verify-server=false"));
    }

    @Test
    void openSearchServerCheckCanBeDisabled() {
        SearchEngineOperations operations = operations(SearchEngineType.OPENSEARCH, new SearchServerInfo("elasticsearch", "8.19.15"));
        TestConnectionSettings settings = new TestConnectionSettings();
        settings.setVerifyServer(false);

        assertDoesNotThrow(() -> SearchEngineValidator.verifyServer(operations, settings));
        verify(operations, never()).serverInfo();
    }

    @Test
    void openSearchServerThatCannotBeReachedFailsWithClearMessage() {
        SearchEngineOperations operations = mock(SearchEngineOperations.class);
        when(operations.type()).thenReturn(SearchEngineType.OPENSEARCH);
        when(operations.serverInfo()).thenThrow(new DataAccessResourceFailureException("connection refused"));

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> SearchEngineValidator.verifyServer(operations, new TestConnectionSettings()));

        assertTrue(exception.getMessage().contains("could not be verified"));
        assertTrue(exception.getMessage().contains("connection refused"));
    }

    @Test
    void elasticsearchServerIsNeverVerified() {
        SearchEngineOperations operations = operations(SearchEngineType.ELASTICSEARCH, new SearchServerInfo("opensearch", "2.19.7"));

        assertDoesNotThrow(() -> SearchEngineValidator.verifyServer(operations, new TestConnectionSettings()));
        verify(operations, never()).serverInfo();
    }

    private SearchEngineOperations operations(SearchEngineType type, SearchServerInfo info) {
        SearchEngineOperations operations = mock(SearchEngineOperations.class);
        when(operations.type()).thenReturn(type);
        when(operations.serverInfo()).thenReturn(info);
        return operations;
    }
}
