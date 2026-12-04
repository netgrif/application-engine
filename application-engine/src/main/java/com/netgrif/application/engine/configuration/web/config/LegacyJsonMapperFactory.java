package com.netgrif.application.engine.configuration.web.config;

import com.netgrif.application.engine.configuration.properties.LegacyJsonConverterProperties;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.cfg.DatatypeFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Stream;

final class LegacyJsonMapperFactory {

    private static final String PROPERTY_PREFIX = "netgrif.engine.web.legacy-json-converter.";

    private static final DatatypeFeature[] DATATYPE_FEATURES = Stream
            .<DatatypeFeature[]>of(DateTimeFeature.values(), EnumFeature.values())
            .flatMap(Arrays::stream)
            .toArray(DatatypeFeature[]::new);

    private LegacyJsonMapperFactory() {
    }

    static JsonMapper create(LegacyJsonConverterProperties properties) {
        JsonMapper.Builder builder = JsonMapper.builder()
                .configure(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS, properties.isWriteDatesAsTimestamps())
                .configure(DateTimeFeature.WRITE_DURATIONS_AS_TIMESTAMPS, properties.isWriteDurationsAsTimestamps())
                .configure(EnumFeature.WRITE_ENUMS_USING_TO_STRING, properties.isWriteEnumsUsingToString())
                .configure(EnumFeature.READ_ENUMS_USING_TO_STRING, properties.isWriteEnumsUsingToString())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, properties.isFailOnUnknownProperties())
                .configure(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, properties.isUseBigDecimalForFloats())
                .configure(SerializationFeature.INDENT_OUTPUT, properties.isPrettyPrint())
                .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(properties.getDefaultPropertyInclusion()));

        if (properties.getPropertyNamingStrategy().getStrategy() != null) {
            builder.propertyNamingStrategy(properties.getPropertyNamingStrategy().getStrategy());
        }
        if (properties.getDateFormat() != null && !properties.getDateFormat().isBlank()) {
            builder.defaultDateFormat(new SimpleDateFormat(properties.getDateFormat()));
        }
        if (properties.isFindAndAddModules()) {
            builder.findAndAddModules();
        }
        if (properties.isRegisterProblemDetailMixin()) {
            builder.addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        }

        properties.getSerializationFeatures().forEach((name, enabled) ->
                builder.configure(resolve(SerializationFeature.class, "serialization-features", name), enabled));
        properties.getDeserializationFeatures().forEach((name, enabled) ->
                builder.configure(resolve(DeserializationFeature.class, "deserialization-features", name), enabled));
        properties.getMapperFeatures().forEach((name, enabled) ->
                builder.configure(resolve(MapperFeature.class, "mapper-features", name), enabled));
        properties.getDatatypeFeatures().forEach((name, enabled) ->
                builder.configure(resolveDatatypeFeature("datatype-features", name), enabled));

        return builder.build();
    }

    private static <E extends Enum<E>> E resolve(Class<E> featureType, String propertyName, String featureName) {
        try {
            return Enum.valueOf(featureType, normalize(featureName));
        } catch (IllegalArgumentException e) {
            throw unknownFeature(propertyName, featureName, Arrays.toString(featureType.getEnumConstants()), e);
        }
    }

    private static DatatypeFeature resolveDatatypeFeature(String propertyName, String featureName) {
        String normalizedName = normalize(featureName);
        return Arrays.stream(DATATYPE_FEATURES)
                .filter(feature -> ((Enum<?>) feature).name().equals(normalizedName))
                .findFirst()
                .orElseThrow(() -> unknownFeature(propertyName, featureName, Arrays.toString(DATATYPE_FEATURES), null));
    }

    private static IllegalStateException unknownFeature(String propertyName, String featureName, String knownFeatures, Throwable cause) {
        return new IllegalStateException("Unknown Jackson feature '" + featureName + "' configured in '" + PROPERTY_PREFIX
                + propertyName + "'. Known features: " + knownFeatures, cause);
    }

    private static String normalize(String featureName) {
        return featureName.trim().replace('-', '_').toUpperCase(Locale.ROOT);
    }
}
