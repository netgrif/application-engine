package com.netgrif.application.engine.configuration.web.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netgrif.application.engine.configuration.properties.LegacyJsonConverterProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyJsonMapperFactoryTest {

    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2024, 5, 17, 10, 30, 15);

    enum Shade {
        DARK;

        @Override
        public String toString() {
            return "dark-shade";
        }
    }

    record Sample(String firstName, String lastName, LocalDateTime createdAt, Duration duration, Shade shade) {
    }

    record Dated(Date issued) {
    }

    private static Sample sample() {
        return new Sample("Ada", null, CREATED_AT, Duration.ofMinutes(90), Shade.DARK);
    }

    private static JsonMapper mapperWith(Consumer<LegacyJsonConverterProperties> customizer) {
        LegacyJsonConverterProperties properties = new LegacyJsonConverterProperties();
        customizer.accept(properties);
        return LegacyJsonMapperFactory.create(properties);
    }

    @Test
    void defaultsWriteIsoDatesAndIncludeNulls() {
        String json = mapperWith(properties -> {
        }).writeValueAsString(sample());

        assertThat(json)
                .contains("\"createdAt\":\"2024-05-17T10:30:15\"")
                .contains("\"duration\":\"PT1H30M\"")
                .contains("\"shade\":\"dark-shade\"")
                .contains("\"lastName\":null")
                .doesNotContain("\n");
    }

    @Test
    void writeDatesAsTimestampsWritesArray() {
        String json = mapperWith(properties -> properties.setWriteDatesAsTimestamps(true)).writeValueAsString(sample());

        assertThat(json)
                .contains("\"createdAt\":[2024,5,17,10,30,15")
                .doesNotContain("2024-05-17T10:30:15");
    }

    @Test
    void writeDurationsAsTimestampsWritesNumber() {
        String json = mapperWith(properties -> properties.setWriteDurationsAsTimestamps(true)).writeValueAsString(sample());

        assertThat(json)
                .contains("\"duration\":5400")
                .doesNotContain("PT1H30M");
    }

    @Test
    void nonNullInclusionOmitsNullFields() {
        String json = mapperWith(properties -> properties.setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL))
                .writeValueAsString(sample());

        assertThat(json)
                .doesNotContain("lastName")
                .contains("\"firstName\":\"Ada\"");
    }

    @Test
    void namingStrategyRenamesProperties() {
        String json = mapperWith(properties -> properties.setPropertyNamingStrategy(LegacyJsonConverterProperties.NamingStrategy.SNAKE_CASE))
                .writeValueAsString(sample());

        assertThat(json)
                .contains("\"first_name\":\"Ada\"")
                .contains("\"created_at\"")
                .doesNotContain("firstName");
    }

    @Test
    void prettyPrintIndentsOutput() {
        String json = mapperWith(properties -> properties.setPrettyPrint(true)).writeValueAsString(sample());

        assertThat(json).contains("\n");
    }

    @Test
    void writeEnumsUsingToStringCanBeDisabled() {
        String json = mapperWith(properties -> properties.setWriteEnumsUsingToString(false)).writeValueAsString(sample());

        assertThat(json)
                .contains("\"shade\":\"DARK\"")
                .doesNotContain("dark-shade");
    }

    @Test
    void dateFormatIsAppliedToLegacyDates() {
        Date noon = new GregorianCalendar(2024, 5, 15, 12, 0).getTime();

        String json = mapperWith(properties -> properties.setDateFormat("yyyy/MM/dd")).writeValueAsString(new Dated(noon));

        assertThat(json).contains("\"issued\":\"2024/06/15\"");
    }

    @Test
    void unknownPropertiesAreIgnoredByDefaultAndRejectedWhenConfigured() {
        String json = "{\"firstName\":\"Ada\",\"unexpected\":1}";

        assertThat(mapperWith(properties -> {
        }).readValue(json, Sample.class).firstName()).isEqualTo("Ada");
        assertThatThrownBy(() -> mapperWith(properties -> properties.setFailOnUnknownProperties(true)).readValue(json, Sample.class))
                .isInstanceOf(JacksonException.class);
    }

    @Test
    void useBigDecimalForFloatsChangesUntypedNumbers() {
        String json = "{\"value\":1.1}";

        Object byDefault = mapperWith(properties -> {
        }).readValue(json, Map.class).get("value");
        Object configured = mapperWith(properties -> properties.setUseBigDecimalForFloats(true)).readValue(json, Map.class).get("value");

        assertThat(byDefault).isInstanceOf(Double.class);
        assertThat(configured).isInstanceOf(BigDecimal.class);
    }

    @Test
    void problemDetailMixinFlattensPropertiesUnlessDisabled() {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "bad");
        problemDetail.setProperty("extra", "value");

        String withMixin = mapperWith(properties -> {
        }).writeValueAsString(problemDetail);
        String withoutMixin = mapperWith(properties -> properties.setRegisterProblemDetailMixin(false)).writeValueAsString(problemDetail);

        assertThat(withMixin)
                .contains("\"extra\":\"value\"")
                .doesNotContain("\"properties\"");
        assertThat(withoutMixin).contains("\"properties\":{\"extra\":\"value\"}");
    }

    @Test
    void serializationFeaturesMapAcceptsCaseInsensitiveNames() {
        String json = mapperWith(properties -> properties.getSerializationFeatures().put("indent_output", true)).writeValueAsString(sample());

        assertThat(json).contains("\n");
    }

    @Test
    void deserializationFeaturesMapIsApplied() {
        String json = "{\"firstName\":\"Ada\",\"unexpected\":1}";

        assertThatThrownBy(() -> mapperWith(properties -> properties.getDeserializationFeatures().put("FAIL_ON_UNKNOWN_PROPERTIES", true))
                .readValue(json, Sample.class))
                .isInstanceOf(JacksonException.class);
    }

    @Test
    void mapperFeaturesMapIsApplied() {
        String json = "{\"FIRSTNAME\":\"Ada\"}";

        Sample byDefault = mapperWith(properties -> {
        }).readValue(json, Sample.class);
        Sample configured = mapperWith(properties -> properties.getMapperFeatures().put("ACCEPT_CASE_INSENSITIVE_PROPERTIES", true))
                .readValue(json, Sample.class);

        assertThat(byDefault.firstName()).isNull();
        assertThat(configured.firstName()).isEqualTo("Ada");
    }

    @Test
    void datatypeFeaturesMapOverridesDedicatedFlag() {
        String json = mapperWith(properties -> properties.getDatatypeFeatures().put("WRITE_DATES_AS_TIMESTAMPS", true))
                .writeValueAsString(sample());

        assertThat(json).contains("\"createdAt\":[2024,5,17,10,30,15");
    }

    @Test
    void unknownSerializationFeatureFailsFastWithItsName() {
        assertThatThrownBy(() -> mapperWith(properties -> properties.getSerializationFeatures().put("NOT_A_FEATURE", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NOT_A_FEATURE")
                .hasMessageContaining("serialization-features");
    }

    @Test
    void unknownDatatypeFeatureFailsFastWithItsName() {
        assertThatThrownBy(() -> mapperWith(properties -> properties.getDatatypeFeatures().put("NOT_A_FEATURE", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NOT_A_FEATURE")
                .hasMessageContaining("datatype-features");
    }
}
