package com.netgrif.application.engine.search.core;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AbstractSearchSupportTest {

    private static final String REASON = "too_many_nested_clauses";
    private static final String RESPONSE_BODY = "{\"error\":{\"root_cause\":[{\"type\":\"" + REASON + "\",\"reason\":\"Query contains too many nested clauses; maximum allowed is 1024\"}]},\"status\":400}";

    private final ElasticsearchOperations template = mock(ElasticsearchOperations.class);
    private final AbstractSearchSupport support = new AbstractSearchSupport(template) {
        @Override
        protected IndexCoordinates indexCoordinates() {
            return IndexCoordinates.of("case-index");
        }

        @Override
        protected List<GroupProcess> resolveGroupProcesses(PetriNetSearch criteria, LoggedUser user, Locale locale) {
            return List.of();
        }
    };
    private final BaseQuery query = new StringQuery("{\"match_all\":{}}");
    private final Pageable pageable = PageRequest.of(0, 10);

    @Test
    void failedSearchLogsTheResponseBodyAndRethrowsTheSameException() {
        UncategorizedElasticsearchException failure = new UncategorizedElasticsearchException("search failed", 400, RESPONSE_BODY, null);
        when(template.search(any(BaseQuery.class), any(Class.class), any(IndexCoordinates.class))).thenThrow(failure);

        List<ILoggingEvent> events = captureLogs(() -> assertSame(failure, assertThrows(UncategorizedElasticsearchException.class,
                () -> support.searchDocuments(query, Object.class, pageable))));

        assertWarnContains(events, "case-index", "search failed", REASON);
    }

    @Test
    void failedCountLogsTheResponseBodyAndRethrowsTheSameException() {
        UncategorizedElasticsearchException failure = new UncategorizedElasticsearchException("count failed", 400, RESPONSE_BODY, null);
        when(template.count(any(BaseQuery.class), any(Class.class))).thenThrow(failure);

        List<ILoggingEvent> events = captureLogs(() -> assertSame(failure, assertThrows(UncategorizedElasticsearchException.class,
                () -> support.countDocuments(query, Object.class))));

        assertWarnContains(events, "Object", "count failed", REASON);
    }

    @Test
    void otherDataAccessFailuresAreLoggedWithoutResponseBodyAndRethrown() {
        DataAccessResourceFailureException failure = new DataAccessResourceFailureException("connection refused");
        when(template.search(any(BaseQuery.class), any(Class.class), any(IndexCoordinates.class))).thenThrow(failure);

        List<ILoggingEvent> events = captureLogs(() -> assertSame(failure, assertThrows(DataAccessResourceFailureException.class,
                () -> support.searchDocuments(query, Object.class, pageable))));

        assertWarnContains(events, "case-index", "connection refused", "Response body: null");
    }

    private List<ILoggingEvent> captureLogs(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(AbstractSearchSupport.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
        return appender.list;
    }

    private void assertWarnContains(List<ILoggingEvent> events, String... fragments) {
        List<ILoggingEvent> warnings = events.stream().filter(event -> event.getLevel().equals(Level.WARN)).toList();
        assertEquals(1, warnings.size());
        for (String fragment : fragments) {
            assertTrue(warnings.get(0).getFormattedMessage().contains(fragment), "missing '" + fragment + "' in: " + warnings.get(0).getFormattedMessage());
        }
    }
}
