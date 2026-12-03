package com.netgrif.application.engine.search.core;

import co.elastic.clients.elasticsearch._types.query_dsl.*;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticTask;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import org.springframework.data.domain.*;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import java.util.*;

import static org.springframework.data.elasticsearch.client.elc.Queries.termQuery;

public abstract class ElasticTaskSearchSupport<R extends TaskSearchCriteria> extends AbstractSearchSupport {
    protected List<String> fullTextFieldMap = List.of("title^1f", "caseTitle^1f");
    protected List<String> caseTitledMap = List.of("caseTitle^1f");

    protected ElasticTaskSearchSupport(ElasticsearchOperations template) { super(template); }

    public List<String> fullTextFields() { return fullTextFieldMap; }

    public Page<ElasticTask> searchIndexed(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean intersection) {
        return searchDocuments(executableQuery(requests, user, pageable, locale, intersection), ElasticTask.class, pageable);
    }

    public long countIndexed(List<? extends R> requests, LoggedUser user, Locale locale, Boolean intersection) {
        return countDocuments(executableQuery(requests, user, countPageable(), locale, intersection), ElasticTask.class);
    }

    protected StringQuery buildQuery(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        Query query = combinedQuery(requests, user, locale, isIntersection);
        return query == null ? null : paged(stringQueryBuilder(query), pageable);
    }

    protected BaseQuery executableQuery(List<? extends R> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        Query query = combinedQuery(requests, user, locale, isIntersection);
        return query == null ? null : paged(executableQueryBuilder(query), pageable);
    }

    private Query combinedQuery(List<? extends R> requests, LoggedUser user, Locale locale, Boolean isIntersection) {
        return combineQueries(requests.stream().map(request -> buildSingleQuery(request, user, locale)).toList(), isIntersection);
    }

    protected BoolQuery.Builder buildSingleQuery(R request, LoggedUser user, Locale locale) {
        if (request == null) throw new IllegalArgumentException("Request can not be null!");
        addRolesQueryConstraint(request, user);
        BoolQuery.Builder query = new BoolQuery.Builder();
        buildViewPermissionQuery(query, user);
        buildCaseQuery(request, query);
        buildTitleQuery(request, query);
        buildUserQuery(request, query);
        buildProcessQuery(request, query);
        buildFullTextQuery(request, query);
        buildTransitionQuery(request, query);
        buildTagsQuery(request, query);
        buildStringQuery(request, query, user);
        return buildGroupQuery(request, user, locale, query) ? null : query;
    }

    protected void addRolesQueryConstraint(R request, LoggedUser user) {
    }

    protected void buildCaseQuery(R request, BoolQuery.Builder query) {
        if (request.getUseCase() == null || request.getUseCase().isEmpty()) return;
        BoolQuery.Builder cases = new BoolQuery.Builder();
        request.getUseCase().stream().map(this::caseRequestQuery).filter(Objects::nonNull).forEach(cases::should);
        query.filter(cases.build()._toQuery());
    }

    protected Query caseRequestQuery(TaskSearchCriteria.UseCase request) {
        if (request.getId() != null) return termQuery("caseId", request.getId())._toQuery();
        if (request.getTitle() != null) return QueryStringQuery.of(builder -> builder.fields(caseTitledMap).query("*" + request.getTitle() + "*"))._toQuery();
        return null;
    }

    protected void buildTitleQuery(R request, BoolQuery.Builder query) {
        if (request.getTitle() == null || request.getTitle().isEmpty()) return;
        BoolQuery.Builder titles = new BoolQuery.Builder();
        request.getTitle().forEach(title -> titles.should(termQuery("title", title)._toQuery()));
        query.filter(titles.build()._toQuery());
    }

    protected void buildUserQuery(R request, BoolQuery.Builder query) {
        if (request.getUser() == null || request.getUser().isEmpty()) return;
        BoolQuery.Builder users = new BoolQuery.Builder();
        request.getUser().forEach(user -> users.should(termQuery("userId", user)._toQuery()));
        query.filter(users.build()._toQuery());
    }

    protected void buildProcessQuery(R request, BoolQuery.Builder query) {
        if (request.getProcess() == null || request.getProcess().isEmpty()) return;
        TermsQueryField processIds = terms(request.getProcess().stream().map(TaskSearchCriteria.Process::getIdentifier).toList());
        BoolQuery.Builder processes = new BoolQuery.Builder();
        if (!processIds.value().isEmpty()) processes.should(QueryBuilders.terms(term -> term.field("processId").terms(processIds)));
        query.filter(processes.build()._toQuery());
    }

    protected void buildFullTextQuery(R request, BoolQuery.Builder query) {
        if (request.getFullText() == null || request.getFullText().isEmpty()) return;
        query.must(QueryStringQuery.of(builder -> builder.fields(fullTextFields()).query("*" + request.getFullText() + "*"))._toQuery());
    }

    protected void buildTransitionQuery(R request, BoolQuery.Builder query) {
        if (request.getTransitionId() == null || request.getTransitionId().isEmpty()) return;
        BoolQuery.Builder transitions = new BoolQuery.Builder();
        request.getTransitionId().forEach(id -> transitions.should(termQuery("transitionId", id)._toQuery()));
        query.filter(transitions.build()._toQuery());
    }

    protected void buildTagsQuery(R request, BoolQuery.Builder query) {
        if (request.getTags() == null || request.getTags().isEmpty()) return;
        BoolQuery.Builder tags = new BoolQuery.Builder();
        request.getTags().forEach((key, value) -> tags.must(termQuery("tags." + key, value)._toQuery()));
        query.filter(tags.build()._toQuery());
    }

    protected void buildStringQuery(R request, BoolQuery.Builder query, LoggedUser user) {
        if (request.getQuery() == null || request.getQuery().isEmpty()) return;
        String populated = request.getQuery().replaceAll(ElasticQueryConstants.USER_ID_TEMPLATE, user.getStringId());
        query.must(QueryStringQuery.of(builder -> builder.query(populated))._toQuery());
    }

    protected boolean buildGroupQuery(R request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        if (request.getGroup() == null || request.getGroup().isEmpty()) return false;
        List<GroupProcess> processes = resolveGroups(request.getGroup(), user, locale);
        if (processes.isEmpty()) return true;
        query.filter(QueryBuilders.terms(term -> term.field("processId").terms(terms(processes.stream().map(GroupProcess::processId).toList()))));
        return false;
    }
}
