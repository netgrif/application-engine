package com.netgrif.application.engine.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SearchEngineTypeBindingTest {

    @ParameterizedTest
    @CsvSource({
            "opensearch, OPENSEARCH",
            "OPENSEARCH, OPENSEARCH",
            "OpenSearch, OPENSEARCH",
            "elasticsearch, ELASTICSEARCH",
            "ELASTICSEARCH, ELASTICSEARCH"
    })
    void propertyValuesBindToEngineType(String value, SearchEngineType expected) {
        assertEquals(expected, bind(value).getEngine());
    }

    @Test
    void unknownEngineFailsToBind() {
        assertThrows(BindException.class, () -> bind("solr"));
    }

    @Test
    void engineDefaultsToElasticsearchWhenPropertyIsAbsent() {
        Binder binder = new Binder(new MapConfigurationPropertySource(Map.of()));

        assertEquals(SearchEngineType.ELASTICSEARCH, binder.bind("search", Bindable.of(Holder.class)).orElseGet(Holder::new).getEngine());
    }

    private Holder bind(String value) {
        Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("search.engine", value)));
        return binder.bind("search", Bindable.of(Holder.class)).get();
    }

    public static class Holder {

        private SearchEngineType engine = SearchEngineType.ELASTICSEARCH;

        public SearchEngineType getEngine() {
            return engine;
        }

        public void setEngine(SearchEngineType engine) {
            this.engine = engine;
        }
    }
}
