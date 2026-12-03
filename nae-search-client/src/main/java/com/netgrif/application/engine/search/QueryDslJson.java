package com.netgrif.application.engine.search;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.json.JsonpUtils;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

public final class QueryDslJson {

    private static final Jackson3JsonpMapper JSONP_MAPPER = new Jackson3JsonpMapper();

    private QueryDslJson() {
    }

    public static String toJson(Query query) {
        return JsonpUtils.toJsonString(query, JSONP_MAPPER);
    }
}
