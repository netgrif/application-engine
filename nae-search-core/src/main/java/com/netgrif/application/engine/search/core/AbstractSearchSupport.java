package com.netgrif.application.engine.search.core;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TermsQueryField;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import com.netgrif.application.engine.search.QueryDslJson;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.*;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.BaseQueryBuilder;
import org.springframework.data.elasticsearch.core.query.Order;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.data.elasticsearch.core.query.StringQueryBuilder;

import java.util.*;
import java.util.function.BinaryOperator;

@Slf4j
public abstract class AbstractSearchSupport extends ElasticViewPermissionSupport {
    private static final int MAX_LOGGED_RESPONSE_BODY_LENGTH = 2000;

    protected final ElasticsearchOperations template;

    protected AbstractSearchSupport(ElasticsearchOperations template) {
        this.template = Objects.requireNonNull(template);
    }

    protected abstract IndexCoordinates indexCoordinates();

    protected IndexCoordinates countIndexCoordinates() { return null; }

    protected abstract List<GroupProcess> resolveGroupProcesses(PetriNetSearch criteria, LoggedUser user, Locale locale);

    protected List<GroupProcess> resolveGroups(List<String> groups, LoggedUser user, Locale locale) {
        PetriNetSearch criteria = new PetriNetSearch();
        criteria.setGroup(groups);
        return resolveGroupProcesses(criteria, user, locale);
    }

    protected Query combineQueries(List<BoolQuery.Builder> singleQueries, Boolean intersection) {
        if (intersection && !singleQueries.stream().allMatch(Objects::nonNull)) return null;
        if (!intersection) {
            singleQueries = singleQueries.stream().filter(Objects::nonNull).toList();
            if (singleQueries.isEmpty()) return null;
        }
        BinaryOperator<BoolQuery.Builder> operation = intersection ? (a, b) -> a.must(b.build()._toQuery()) : (a, b) -> a.should(b.build()._toQuery());
        return singleQueries.stream().reduce(new BoolQuery.Builder(), operation).build()._toQuery();
    }

    protected BaseQueryBuilder<?, ?> executableQueryBuilder(Query query) { return stringQueryBuilder(query); }

    protected static StringQueryBuilder stringQueryBuilder(Query query) {
        return StringQuery.builder(QueryDslJson.toJson(query));
    }

    protected static <Q extends BaseQuery> Q paged(BaseQueryBuilder<Q, ?> builder, Pageable pageable) {
        builder.withPageable(pageable);
        return builder.build();
    }

    protected <T> Page<T> searchDocuments(BaseQuery query, Class<T> documentType, Pageable pageable) {
        if (query == null) return new PageImpl<>(Collections.emptyList(), pageable, 0);
        IndexCoordinates coordinates = indexCoordinates();
        SearchHits<T> hits;
        try {
            hits = template.search(query, documentType, coordinates);
        } catch (DataAccessException e) {
            logFailedSearch("search", Arrays.toString(coordinates.getIndexNames()), e);
            throw e;
        }
        return new PageImpl<>(hits.getSearchHits().stream().map(SearchHit::getContent).toList(), pageable, hits.getTotalHits());
    }

    protected long countDocuments(BaseQuery query, Class<?> documentType) {
        if (query == null) return 0;
        IndexCoordinates coordinates = countIndexCoordinates();
        try {
            return coordinates == null ? template.count(query, documentType) : template.count(query, documentType, coordinates);
        } catch (DataAccessException e) {
            logFailedSearch("count", coordinates == null ? documentType.getSimpleName() : Arrays.toString(coordinates.getIndexNames()), e);
            throw e;
        }
    }

    private void logFailedSearch(String operation, String indices, DataAccessException exception) {
        String responseBody = exception instanceof UncategorizedElasticsearchException uncategorized ? uncategorized.getResponseBody() : null;
        log.warn("Search engine {} on {} failed: {}. Response body: {}", operation, indices, exception.getMessage(), StringUtils.abbreviate(responseBody, MAX_LOGGED_RESPONSE_BODY_LENGTH));
    }

    protected Pageable resolveUnmappedSortAttributes(Pageable pageable) {
        List<Sort.Order> orders = pageable.getSort().stream().map(order -> (Sort.Order) new Order(order.getDirection(), order.getProperty()).withUnmappedType("keyword")).toList();
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }

    protected static TermsQueryField terms(Collection<String> values) {
        return new TermsQueryField.Builder().value(values.stream().map(FieldValue::of).toList()).build();
    }

    protected Pageable countPageable() { return PageRequest.of(0, Integer.MAX_VALUE); }
}
