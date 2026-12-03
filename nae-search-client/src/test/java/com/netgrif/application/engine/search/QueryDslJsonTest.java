package com.netgrif.application.engine.search;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.QueryBuilders;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QueryDslJsonTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void serialisesTermQuery() {
        Query query = QueryBuilders.term(term -> term.field("title").value("alpha"));

        assertEquals(mapper.readTree("{\"term\":{\"title\":{\"value\":\"alpha\"}}}"), parse(query));
    }

    @Test
    void serialisesNestedBoolQueryWithAllClauseTypes() {
        Query query = new BoolQuery.Builder()
                .must(QueryBuilders.queryString(queryString -> queryString.query("title:alpha*").allowLeadingWildcard(true)))
                .filter(QueryBuilders.terms(terms -> terms.field("_id").terms(t -> t.value(List.of(FieldValue.of("case-1"), FieldValue.of("case-2"))))))
                .should(QueryBuilders.wildcard(wildcard -> wildcard.field("title").value("*a*").caseInsensitive(true).boost(2.0f)))
                .mustNot(QueryBuilders.exists(exists -> exists.field("viewRoles")))
                .minimumShouldMatch("1")
                .build()
                ._toQuery();

        JsonNode expected = mapper.readTree("""
                {"bool":{
                  "filter":[{"terms":{"_id":["case-1","case-2"]}}],
                  "minimum_should_match":"1",
                  "must":[{"query_string":{"allow_leading_wildcard":true,"query":"title:alpha*"}}],
                  "must_not":[{"exists":{"field":"viewRoles"}}],
                  "should":[{"wildcard":{"title":{"boost":2.0,"case_insensitive":true,"value":"*a*"}}}]
                }}
                """);

        assertEquals(expected, parse(query));
    }

    @Test
    void serialisesEmptyBoolQuery() {
        assertEquals(mapper.readTree("{\"bool\":{}}"), parse(new BoolQuery.Builder().build()._toQuery()));
    }

    private JsonNode parse(Query query) {
        return mapper.readTree(QueryDslJson.toJson(query));
    }
}
