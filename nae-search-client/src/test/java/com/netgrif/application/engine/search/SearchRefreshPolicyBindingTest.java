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

class SearchRefreshPolicyBindingTest {

    @ParameterizedTest
    @CsvSource({
            "false, FALSE",
            "true, TRUE",
            "wait_for, WAIT_FOR",
            "wait-for, WAIT_FOR",
            "WAIT_FOR, WAIT_FOR"
    })
    void existingPropertyValuesBindToPolicy(String value, SearchRefreshPolicy expected) {
        assertEquals(expected, bind(value).getRefreshPolicy());
    }

    @Test
    void unknownValueFailsToBind() {
        assertThrows(BindException.class, () -> bind("sometimes"));
    }

    private Holder bind(String value) {
        Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("queue.refresh-policy", value)));
        return binder.bind("queue", Bindable.of(Holder.class)).get();
    }

    public static class Holder {

        private SearchRefreshPolicy refreshPolicy = SearchRefreshPolicy.FALSE;

        public SearchRefreshPolicy getRefreshPolicy() {
            return refreshPolicy;
        }

        public void setRefreshPolicy(SearchRefreshPolicy refreshPolicy) {
            this.refreshPolicy = refreshPolicy;
        }
    }
}
