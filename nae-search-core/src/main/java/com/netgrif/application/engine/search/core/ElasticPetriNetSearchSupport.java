package com.netgrif.application.engine.search.core;

import co.elastic.clients.elasticsearch._types.query_dsl.*;
import com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import org.springframework.data.domain.*;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import java.util.*;

import static org.springframework.data.elasticsearch.client.elc.Queries.termQuery;

public abstract class ElasticPetriNetSearchSupport<R> extends AbstractSearchSupport {
    protected ElasticPetriNetSearchSupport(ElasticsearchOperations template) { super(template); }

    protected PetriNetSearchCriteria criteria(R request) { return (PetriNetSearchCriteria) request; }

    public List<String> fullTextFields() { return List.of("title.textValue^2", "identifier^1"); }

    public Page<ElasticPetriNet> searchIndexed(R request, LoggedUser user, Pageable pageable, Locale locale, Boolean intersection) {
        if (request == null) throw new IllegalArgumentException("Request can not be null!");
        return searchDocuments(executableQuery(request, user, pageable, locale, intersection), ElasticPetriNet.class, pageable);
    }

    public long countIndexed(R request, LoggedUser user, Locale locale, Boolean intersection) {
        if (request == null) throw new IllegalArgumentException("Request can not be null!");
        return countDocuments(executableQuery(request, user, countPageable(), locale, intersection), ElasticPetriNet.class);
    }

    protected StringQuery buildQuery(R request, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        Query query = combinedQuery(request, user, locale, isIntersection);
        return query == null ? null : paged(stringQueryBuilder(query), pageable);
    }

    protected BaseQuery executableQuery(R request, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        Query query = combinedQuery(request, user, locale, isIntersection);
        return query == null ? null : paged(executableQueryBuilder(query), pageable);
    }

    private Query combinedQuery(R request, LoggedUser user, Locale locale, Boolean isIntersection) {
        List<BoolQuery.Builder> singleQueries = new ArrayList<>();
        singleQueries.add(buildSingleQuery(request, user, locale));
        return combineQueries(singleQueries, isIntersection);
    }

    protected BoolQuery.Builder buildSingleQuery(R request, LoggedUser user, Locale locale) {
        BoolQuery.Builder query = new BoolQuery.Builder();
        buildFullTextQuery(request, query);
        return buildGroupQuery(request, user, locale, query) ? null : query;
    }

    protected void buildFullTextQuery(R request, BoolQuery.Builder query) {
        String title = criteria(request).getTitle();
        if (title == null || title.isEmpty()) return;
        query.must(QueryStringQuery.of(builder -> builder.fields(fullTextFields()).query("*" + title + "*"))._toQuery());
    }

    protected boolean buildGroupQuery(R request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        List<String> groups = criteria(request).getGroup();
        if (groups == null || groups.isEmpty()) return false;
        List<GroupProcess> processes = resolveGroups(groups, user, locale);
        if (processes.isEmpty()) return true;
        BoolQuery.Builder groupQuery = new BoolQuery.Builder();
        processes.stream().map(GroupProcess::identifier).map(identifier -> termQuery("identifier", identifier)).forEach(term -> groupQuery.should(term._toQuery()));
        query.filter(groupQuery.build()._toQuery());
        return false;
    }
}
