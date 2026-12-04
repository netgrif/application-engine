package com.netgrif.application.engine.configuration.properties;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.PropertyNamingStrategy;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@ConfigurationProperties(prefix = "netgrif.engine.web.legacy-json-converter")
public class LegacyJsonConverterProperties {

    private boolean enabled = false;
    private boolean writeDatesAsTimestamps = false;
    private boolean writeDurationsAsTimestamps = false;

    private JsonInclude.Include defaultPropertyInclusion = JsonInclude.Include.ALWAYS;
    private boolean failOnUnknownProperties = false;
    private boolean prettyPrint = false;
    private boolean findAndAddModules = true;
    private NamingStrategy propertyNamingStrategy = NamingStrategy.NONE;
    private boolean writeEnumsUsingToString = true;
    private boolean useBigDecimalForFloats = false;
    private String dateFormat;
    private Map<String, Boolean> serializationFeatures = new LinkedHashMap<>();
    private Map<String, Boolean> deserializationFeatures = new LinkedHashMap<>();
    private Map<String, Boolean> mapperFeatures = new LinkedHashMap<>();
    private Map<String, Boolean> datatypeFeatures = new LinkedHashMap<>();
    private boolean registerProblemDetailMixin = true;

    @Getter
    @RequiredArgsConstructor
    public enum NamingStrategy {
        NONE(null),
        SNAKE_CASE(PropertyNamingStrategies.SNAKE_CASE),
        LOWER_CAMEL_CASE(PropertyNamingStrategies.LOWER_CAMEL_CASE),
        KEBAB_CASE(PropertyNamingStrategies.KEBAB_CASE),
        UPPER_CAMEL_CASE(PropertyNamingStrategies.UPPER_CAMEL_CASE),
        LOWER_CASE(PropertyNamingStrategies.LOWER_CASE);

        private final PropertyNamingStrategy strategy;
    }
}
