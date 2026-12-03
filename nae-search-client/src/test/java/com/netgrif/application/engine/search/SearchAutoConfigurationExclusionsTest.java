package com.netgrif.application.engine.search;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchAutoConfigurationExclusionsTest {

    @Test
    void openSearchExclusionsListEveryElasticsearchAutoConfiguration() {
        assertEquals(7, SearchAutoConfigurationExclusions.OPENSEARCH.size());
        assertTrue(SearchAutoConfigurationExclusions.OPENSEARCH.stream().allMatch(name -> name.startsWith("org.springframework.boot.")));
        assertTrue(SearchAutoConfigurationExclusions.OPENSEARCH.stream().anyMatch(name -> name.endsWith("ElasticsearchRestHealthContributorAutoConfiguration")));
        assertTrue(SearchAutoConfigurationExclusions.OPENSEARCH.stream().anyMatch(name -> name.endsWith("DataElasticsearchReactiveHealthContributorAutoConfiguration")));
    }

    @Test
    void elasticsearchModeAddsNothing() {
        assertEquals(List.of("user.Exclusion"), SearchAutoConfigurationExclusions.mergedFor(SearchEngineType.ELASTICSEARCH, List.of("user.Exclusion")));
        assertEquals(List.of(), SearchAutoConfigurationExclusions.mergedFor(SearchEngineType.ELASTICSEARCH, List.of()));
    }

    @Test
    void openSearchModeKeepsUserExclusionsFirstAndAppendsTheSearchOnes() {
        List<String> merged = SearchAutoConfigurationExclusions.mergedFor(SearchEngineType.OPENSEARCH, List.of("user.Exclusion"));

        List<String> expected = new ArrayList<>(List.of("user.Exclusion"));
        expected.addAll(SearchAutoConfigurationExclusions.OPENSEARCH);
        assertEquals(expected, merged);
    }

    @Test
    void openSearchModeDoesNotDuplicateExclusionsTheUserAlreadyConfigured() {
        String alreadyExcluded = SearchAutoConfigurationExclusions.OPENSEARCH.getFirst();

        List<String> merged = SearchAutoConfigurationExclusions.mergedFor(SearchEngineType.OPENSEARCH, List.of(alreadyExcluded, "user.Exclusion", alreadyExcluded));

        assertEquals(1 + SearchAutoConfigurationExclusions.OPENSEARCH.size(), merged.size());
        assertEquals(List.of(alreadyExcluded, "user.Exclusion"), merged.subList(0, 2));
    }
}
