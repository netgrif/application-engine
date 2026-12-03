package com.netgrif.application.engine.search.core;

import co.elastic.clients.elasticsearch._types.query_dsl.*;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticCase;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.*;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.query.*;

import java.util.*;
import java.util.stream.Stream;

import static org.springframework.data.elasticsearch.client.elc.Queries.matchQuery;
import static org.springframework.data.elasticsearch.client.elc.Queries.termQuery;

public abstract class ElasticCaseSearchSupport<R extends CaseSearchCriteria> extends AbstractSearchSupport {
    private static final Logger log = LoggerFactory.getLogger(ElasticCaseSearchSupport.class);

    protected ElasticCaseSearchSupport(ElasticsearchOperations template) { super(template); }

    public abstract List<String> fullTextFields();

    public Page<ElasticCase> searchIndexed(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean intersection) {
        return searchIndexed(requests, user, pageable, locale, intersection, sourceFilter());
    }

    public Page<ElasticCase> searchIndexed(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean intersection, SourceFilter sourceFilter) {
        requireRequests(requests);
        return searchDocuments(executableQuery(requests, user, pageable, locale, intersection, sourceFilter), ElasticCase.class, pageable);
    }

    public long countIndexed(List<? extends R> requests, LoggedUser user, Locale locale, Boolean intersection) {
        requireRequests(requests);
        return countDocuments(executableQuery(requests, user, countPageable(), locale, intersection, sourceFilter()), ElasticCase.class);
    }

    private void requireRequests(List<? extends R> requests) {
        if (requests == null) throw new IllegalArgumentException("Request can not be null!");
    }

    protected StringQuery buildQuery(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return buildQuery(requests, user, pageable, locale, isIntersection, sourceFilter());
    }

    protected StringQuery buildQuery(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection, SourceFilter sourceFilter) {
        Query query = combinedQuery(requests, user, locale, isIntersection);
        return query == null ? null : assemble(stringQueryBuilder(query), pageable, sourceFilter);
    }

    protected BaseQuery executableQuery(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection, SourceFilter sourceFilter) {
        Query query = combinedQuery(requests, user, locale, isIntersection);
        return query == null ? null : assemble(executableQueryBuilder(query), pageable, sourceFilter);
    }

    private Query combinedQuery(List<? extends R> requests, LoggedUser user, Locale locale, Boolean isIntersection) {
        return combineQueries(requests.stream().map(request -> buildSingleQuery(request, user, locale)).toList(), isIntersection);
    }

    private <Q extends BaseQuery> Q assemble(BaseQueryBuilder<Q, ?> builder, Pageable pageable, SourceFilter sourceFilter) {
        builder.withPageable(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        builder.withSort(Sort.by(pageable.getSort().stream().map(this::toUnmappedSafeOrder).toList()));
        builder.withSourceFilter(sourceFilter);
        return builder.build();
    }

    protected SourceFilter sourceFilter() { return new FetchSourceFilterBuilder().withIncludes("id").build(); }

    protected Sort.Order toUnmappedSafeOrder(Sort.Order order) {
        return new Order(order.getDirection(), order.getProperty()).withUnmappedType("keyword").withMissing("_last");
    }

    protected BoolQuery.Builder buildSingleQuery(R request, LoggedUser user, Locale locale) {
        BoolQuery.Builder query = new BoolQuery.Builder();
        buildViewPermissionQuery(query, user);
        buildPetriNetQuery(request, user, query);
        buildAuthorQuery(request, query);
        buildTaskQuery(request, query);
        buildRoleQuery(request, query);
        buildDataQuery(request, query);
        buildFullTextQuery(request, query);
        buildStringQuery(request, query, user);
        buildCaseIdQuery(request, query);
        buildUriNodeIdQuery(request, query);
        buildTagsQuery(request, query);
        boolean resultAlwaysEmpty = buildGroupQuery(request, user, locale, query);
        return resultAlwaysEmpty ? null : query;
    }

    protected void buildPetriNetQuery(R request, LoggedUser user, BoolQuery.Builder query) {
        if (request.getProcess() == null || request.getProcess().isEmpty()) return;
        Set<String> identifiers = new HashSet<>();
        Set<String> processIds = new HashSet<>();
        request.getProcess().forEach(process -> {
            if (process.getIdentifier() != null) identifiers.add(process.getIdentifier());
            if (process.getProcessId() != null) processIds.add(process.getProcessId());
        });
        BoolQuery.Builder processQuery = new BoolQuery.Builder();
        if (!identifiers.isEmpty()) processQuery.should(QueryBuilders.terms(term -> term.field("processIdentifier").terms(terms(identifiers))));
        if (!processIds.isEmpty()) processQuery.should(QueryBuilders.terms(term -> term.field("processId").terms(terms(processIds))));
        query.filter(processQuery.build()._toQuery());
    }

    protected void buildAuthorQuery(R request, BoolQuery.Builder query) {
        if (request.getAuthor() == null || request.getAuthor().isEmpty()) return;
        BoolQuery.Builder authors = new BoolQuery.Builder();
        for (CaseSearchCriteria.Author author : request.getAuthor()) {
            BoolQuery.Builder authorQuery = new BoolQuery.Builder();
            if (author.getId() != null) authorQuery.must(matchQuery("author", author.getId(), null, null)._toQuery());
            if (author.getName() != null) authorQuery.must(termQuery("authorName.keyword", author.getName())._toQuery());
            if (author.getUsername() != null) authorQuery.must(termQuery("authorUsername", author.getUsername())._toQuery());
            if (author.getRealm() != null) authorQuery.must(termQuery("authorRealm", author.getRealm())._toQuery());
            authors.should(authorQuery.build()._toQuery());
        }
        query.filter(authors.build()._toQuery());
    }

    protected void buildTaskQuery(R request, BoolQuery.Builder query) {
        if (request.getTransition() == null || request.getTransition().isEmpty()) return;
        query.filter(QueryBuilders.terms(term -> term.field("taskIds").terms(terms(request.getTransition()))));
    }

    protected void buildRoleQuery(R request, BoolQuery.Builder query) {
        if (request.getRole() == null || request.getRole().isEmpty()) return;
        query.filter(QueryBuilders.terms(term -> term.field("enabledRoles").terms(terms(request.getRole()))));
    }

    protected void buildDataQuery(R request, BoolQuery.Builder query) {
        if (request.getData() == null || request.getData().isEmpty()) return;
        BoolQuery.Builder data = new BoolQuery.Builder();
        for (Map.Entry<String, String> field : request.getData().entrySet()) {
            String path = "dataSet." + field.getKey() + (field.getKey().contains(".") ? "" : ".fulltextValue.keyword");
            data.must(termQuery(path, field.getValue())._toQuery());
        }
        query.filter(data.build()._toQuery());
    }

    protected void buildTagsQuery(R request, BoolQuery.Builder query) {
        if (request.getTags() == null || request.getTags().isEmpty()) return;
        BoolQuery.Builder tags = new BoolQuery.Builder();
        request.getTags().forEach((key, value) -> tags.must(termQuery("tags." + key, value)._toQuery()));
        query.filter(tags.build()._toQuery());
    }

    protected void buildFullTextQuery(R request, BoolQuery.Builder query) {
        if (request.getFullText() == null || request.getFullText().isBlank()) return;
        List<String> fullTextTerms = normalizeFullTextSearch(request.getFullText());
        if (fullTextTerms.isEmpty()) return;
        List<FullTextField> fields = fullTextFields().stream().map(this::parseFullTextField).toList();
        BoolQuery.Builder fullText = new BoolQuery.Builder();
        fullTextTerms.forEach(term -> {
            BoolQuery.Builder termQuery = new BoolQuery.Builder();
            String wildcardValue = "*" + escapeWildcardValue(term) + "*";
            fields.forEach(field -> termQuery.should(QueryBuilders.wildcard(builder -> builder.field(field.field()).value(wildcardValue).caseInsensitive(true).boost(field.boost()))));
            termQuery.minimumShouldMatch("1");
            fullText.must(termQuery.build()._toQuery());
        });
        query.must(fullText.build()._toQuery());
    }

    protected void buildStringQuery(R request, BoolQuery.Builder query, LoggedUser user) {
        if (request.getQuery() == null || request.getQuery().isEmpty()) return;
        String populated = request.getQuery().replaceAll(ElasticQueryConstants.USER_ID_TEMPLATE, user.getId().toString());
        query.must(QueryStringQuery.of(builder -> builder.query(populated).allowLeadingWildcard(true).analyzeWildcard(true))._toQuery());
    }

    protected void buildCaseIdQuery(R request, BoolQuery.Builder query) {
        List<String> ids = Stream.concat(Optional.ofNullable(request.getStringId()).orElse(Collections.emptyList()).stream(),
                        Optional.ofNullable(request.getId()).orElse(Collections.emptyList()).stream())
                .filter(id -> id != null && !id.isBlank()).toList();
        if (ids.isEmpty()) return;
        query.filter(QueryBuilders.terms(term -> term.field("_id").terms(terms(ids))));
    }

    protected void buildUriNodeIdQuery(R request, BoolQuery.Builder query) {
        if (request.getUriNodeId() == null || request.getUriNodeId().isEmpty()) return;
        query.filter(termQuery("uriNodeId", request.getUriNodeId())._toQuery());
    }

    protected boolean buildGroupQuery(R request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        if (request.getGroup() == null || request.getGroup().isEmpty()) return false;
        List<GroupProcess> processes = resolveGroups(request.getGroup(), user, locale);
        if (processes.isEmpty()) return true;
        query.filter(QueryBuilders.terms(term -> term.field("processIdentifier").terms(terms(processes.stream().map(GroupProcess::identifier).toList()))));
        return false;
    }

    protected float normalizeFullTextBoost(float boost) {
        return Float.isFinite(boost) && boost > 0 ? boost : 1.0f;
    }

    private List<String> normalizeFullTextSearch(String fullText) {
        return Arrays.stream(fullText.replace("\\", "").replaceAll("\\s+", " ").trim().split("\\s+"))
                .map(String::trim).map(term -> term.replaceAll("\\\\+$", "")).filter(term -> !term.isBlank()).toList();
    }

    private FullTextField parseFullTextField(String definition) {
        String[] parts = definition.split("\\^", 2);
        float boost = 1.0f;
        if (parts.length == 2 && !parts[1].isBlank()) {
            try {
                boost = normalizeFullTextBoost(Float.parseFloat(parts[1].trim()));
            } catch (NumberFormatException e) {
                log.warn("Invalid boost [{}] in fulltext field definition [{}]. Using default boost 1.0.", parts[1], definition);
            }
        }
        return new FullTextField(parts[0].trim(), boost);
    }

    private String escapeWildcardValue(String value) {
        return value.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?");
    }
}
