package com.netgrif.application.engine.configuration.properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OpensearchProfileConfigurationTest {

    private static final String TOTAL_FIELDS_LIMIT = "mapping.total_fields.limit";

    @Test
    void caseTotalFieldsLimitDefaultsToNumberWhenEnvironmentVariableIsUnset() throws IOException {
        DataConfigurationProperties.ElasticsearchProperties properties = bind(Map.of());

        assertEquals("5000", String.valueOf(properties.getClassSpecificSettings("ElasticCase").get(TOTAL_FIELDS_LIMIT)));
    }

    @Test
    void caseTotalFieldsLimitUsesEnvironmentVariableWhenSet() throws IOException {
        DataConfigurationProperties.ElasticsearchProperties properties = bind(Map.of("NETGRIF_ENGINE_DATA_LIMIT", "7000"));

        assertEquals("7000", String.valueOf(properties.getClassSpecificSettings("ElasticCase").get(TOTAL_FIELDS_LIMIT)));
    }

    private DataConfigurationProperties.ElasticsearchProperties bind(Map<String, Object> environment) throws IOException {
        List<PropertySource<?>> yamlSources = new YamlPropertySourceLoader()
                .load("application-opensearch", new ClassPathResource("application-opensearch.yaml"));
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        yamlSources.forEach(sources::addLast);
        Binder binder = new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
        return binder.bind("netgrif.engine.data.elasticsearch", DataConfigurationProperties.ElasticsearchProperties.class).get();
    }
}
