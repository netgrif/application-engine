package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.search.SearchAutoConfigurationExclusions;
import com.netgrif.application.engine.search.SearchEngineType;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NetgrifEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String SEARCH_ENGINE_PROPERTY = "netgrif.engine.data.search.engine";
    private static final String SPRING_AUTOCONFIGURE_EXCLUDE = "spring.autoconfigure.exclude";
    private static final String NETGRIF_AUTOCONFIGURE_EXCLUDE = "netgrif.engine.main.autoconfigure-exclude";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> override = new HashMap<>();

        putProperty(environment, override, "spring.main.allow-bean-definition-overriding", "netgrif.engine.main.allow-bean-definition-overriding");
        putProperty(environment, override, "spring.main.allow-circular-references", "netgrif.engine.main.allow-circular-references");
        putProperty(environment, override, SPRING_AUTOCONFIGURE_EXCLUDE, NETGRIF_AUTOCONFIGURE_EXCLUDE);
        excludeElasticsearchAutoConfigurationsForOpenSearch(environment, override);

        replacePrefix(environment, override, "logging", "netgrif.engine.logging");
        replacePrefix(environment, override, "management", "netgrif.engine.management");
        replacePrefix(environment, override, "spring.servlet.multipart", "netgrif.engine.servlet.multipart");
        replacePrefix(environment, override, "spring.jackson", "netgrif.engine.jackson");

        environment.getPropertySources().addFirst(new MapPropertySource("netgrifEngineProperties", override));
    }

    protected void excludeElasticsearchAutoConfigurationsForOpenSearch(ConfigurableEnvironment environment, Map<String, Object> override) {
        String engine = environment.getProperty(SEARCH_ENGINE_PROPERTY);
        if (engine == null || !SearchEngineType.OPENSEARCH.name().equalsIgnoreCase(engine.trim())) {
            return;
        }
        Binder binder = Binder.get(environment);
        List<String> existing = new ArrayList<>(bindList(binder, SPRING_AUTOCONFIGURE_EXCLUDE));
        existing.addAll(bindList(binder, NETGRIF_AUTOCONFIGURE_EXCLUDE));
        override.put(SPRING_AUTOCONFIGURE_EXCLUDE, String.join(",", SearchAutoConfigurationExclusions.mergedFor(SearchEngineType.OPENSEARCH, existing)));
    }

    private List<String> bindList(Binder binder, String name) {
        return binder.bind(name, Bindable.listOf(String.class)).orElse(List.of());
    }

    protected void putProperty(ConfigurableEnvironment environment, Map<String, Object> override, String originalPropertyName, String customPropertyName) {
        String property = environment.getProperty(customPropertyName);
        if (property != null) {
            override.put(originalPropertyName, property);
        }
    }

    protected void replacePrefix(ConfigurableEnvironment environment, Map<String, Object> override, String originalPrefix, String customPrefix) {
        environment.getPropertySources().stream().forEach(propertySource -> {
            if (propertySource instanceof MapPropertySource) {
                Map<String, Object> map = ((MapPropertySource) propertySource).getSource();
                map.keySet().stream()
                        .filter(key -> key.startsWith(customPrefix))
                        .forEach(key -> {
                            String property = environment.getProperty(key);
                            if (property != null) {
                                override.put(originalPrefix + key.substring(customPrefix.length()), property);
                            }
                        });
            }
        });
    }

}
