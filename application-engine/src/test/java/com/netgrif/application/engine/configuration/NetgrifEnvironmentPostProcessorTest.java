package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.search.SearchAutoConfigurationExclusions;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NetgrifEnvironmentPostProcessorTest {

    private static final String SELECTOR = "netgrif.engine.data.search.engine";
    private static final String NETGRIF_EXCLUDE = "netgrif.engine.main.autoconfigure-exclude";
    private static final String SPRING_EXCLUDE = "spring.autoconfigure.exclude";

    @Test
    void elasticsearchByDefaultAddsNoExclusions() {
        assertNull(process(Map.of()).getProperty(SPRING_EXCLUDE));
    }

    @Test
    void explicitElasticsearchAddsNoExclusionsAndKeepsTheUserOnes() {
        ConfigurableEnvironment environment = process(Map.of(SELECTOR, "elasticsearch", NETGRIF_EXCLUDE, "user.First,user.Second"));

        assertEquals(List.of("user.First", "user.Second"), exclusions(environment));
    }

    @Test
    void openSearchAddsEverySearchExclusion() {
        assertEquals(SearchAutoConfigurationExclusions.OPENSEARCH, exclusions(process(Map.of(SELECTOR, "opensearch"))));
    }

    @Test
    void openSearchSelectorIsMatchedCaseInsensitivelyAndAfterPlaceholderResolution() {
        assertEquals(SearchAutoConfigurationExclusions.OPENSEARCH, exclusions(process(Map.of(SELECTOR, "OpenSearch"))));
        assertEquals(SearchAutoConfigurationExclusions.OPENSEARCH, exclusions(process(Map.of(SELECTOR, "${UNSET_SEARCH_ENGINE_VARIABLE:opensearch}"))));
    }

    @Test
    void openSearchMergesWithTheUsersNetgrifExclusions() {
        List<String> expected = new ArrayList<>(List.of("user.First", "user.Second"));
        expected.addAll(SearchAutoConfigurationExclusions.OPENSEARCH);

        assertEquals(expected, exclusions(process(Map.of(SELECTOR, "opensearch", NETGRIF_EXCLUDE, "user.First, user.Second"))));
    }

    @Test
    void openSearchMergesWithIndexedSpringExclusionsWithoutDuplicates() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(SELECTOR, "opensearch");
        properties.put(SPRING_EXCLUDE + "[0]", "user.Indexed");
        properties.put(SPRING_EXCLUDE + "[1]", SearchAutoConfigurationExclusions.OPENSEARCH.getFirst());
        properties.put(NETGRIF_EXCLUDE, "user.Netgrif");

        List<String> expected = new ArrayList<>(List.of("user.Indexed", SearchAutoConfigurationExclusions.OPENSEARCH.getFirst(), "user.Netgrif"));
        SearchAutoConfigurationExclusions.OPENSEARCH.stream().skip(1).forEach(expected::add);
        assertEquals(expected, exclusions(process(properties)));
    }

    @Test
    void selectorSetThroughTheRealEnvironmentVariableIsHonoured() {
        ConfigurableEnvironment environment = environmentWithoutProcessSources();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment",
                Map.of("NETGRIF_ENGINE_DATA_SEARCH_ENGINE", "opensearch")));

        new NetgrifEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertEquals(SearchAutoConfigurationExclusions.OPENSEARCH, exclusions(environment));
    }

    @Test
    void environmentVariablesForTheSelectorAndUserExclusionsAreMerged() {
        ConfigurableEnvironment environment = environmentWithoutProcessSources();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                "NETGRIF_ENGINE_DATA_SEARCH_ENGINE", "opensearch",
                "NETGRIF_ENGINE_MAIN_AUTOCONFIGURE_EXCLUDE", "user.First")));

        new NetgrifEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        List<String> expected = new ArrayList<>(List.of("user.First"));
        expected.addAll(SearchAutoConfigurationExclusions.OPENSEARCH);
        assertEquals(expected, exclusions(environment));
    }

    @Test
    void elasticsearchEnvironmentVariableAddsNoExclusions() {
        ConfigurableEnvironment environment = environmentWithoutProcessSources();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment",
                Map.of("NETGRIF_ENGINE_DATA_SEARCH_ENGINE", "elasticsearch")));

        new NetgrifEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertNull(environment.getProperty(SPRING_EXCLUDE));
    }

    private ConfigurableEnvironment environmentWithoutProcessSources() {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        return environment;
    }

    private ConfigurableEnvironment process(Map<String, Object> properties) {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        new NetgrifEnvironmentPostProcessor().postProcessEnvironment(environment, null);
        return environment;
    }

    private List<String> exclusions(ConfigurableEnvironment environment) {
        String value = environment.getProperty(SPRING_EXCLUDE);
        return value == null ? List.of() : List.of(value.split(","));
    }
}
