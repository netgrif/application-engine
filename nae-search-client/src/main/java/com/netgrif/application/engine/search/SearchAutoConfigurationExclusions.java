package com.netgrif.application.engine.search;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class SearchAutoConfigurationExclusions {

    public static final List<String> OPENSEARCH = List.of(
            "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchClientAutoConfiguration",
            "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchRestClientAutoConfiguration",
            "org.springframework.boot.elasticsearch.autoconfigure.health.ElasticsearchRestHealthContributorAutoConfiguration",
            "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchAutoConfiguration",
            "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchRepositoriesAutoConfiguration",
            "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchReactiveRepositoriesAutoConfiguration",
            "org.springframework.boot.data.elasticsearch.autoconfigure.health.DataElasticsearchReactiveHealthContributorAutoConfiguration"
    );

    private SearchAutoConfigurationExclusions() {
    }

    public static List<String> mergedFor(SearchEngineType engine, Collection<String> existingExclusions) {
        Set<String> merged = new LinkedHashSet<>(existingExclusions);
        if (engine == SearchEngineType.OPENSEARCH) {
            merged.addAll(OPENSEARCH);
        }
        return List.copyOf(merged);
    }
}
