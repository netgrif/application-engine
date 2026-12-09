package com.netgrif.application.engine.configuration.web.config;

import com.netgrif.application.engine.configuration.properties.LegacyJsonConverterProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyJsonConverterConfigurationTest {

    private static final MediaType HAL_JSON = MediaType.parseMediaType("application/hal+json");

    private final List<HttpMessageConverter<?>> converters = buildConverters();

    private static List<HttpMessageConverter<?>> buildConverters() {
        HttpMessageConverters.ServerBuilder builder = HttpMessageConverters.forServer().registerDefaults();
        new LegacyJsonConverterConfiguration(new LegacyJsonConverterProperties()).configureMessageConverters(builder);
        List<HttpMessageConverter<?>> result = new ArrayList<>();
        builder.build().forEach(result::add);
        return result;
    }

    private int indexOf(Class<?> converterType, boolean exact) {
        for (int index = 0; index < converters.size(); index++) {
            Class<?> actual = converters.get(index).getClass();
            if (exact ? converterType.equals(actual) : converterType.isAssignableFrom(actual)) {
                return index;
            }
        }
        return -1;
    }

    @Test
    void legacyConverterHandlesOnlyJsonAndProblemJson() {
        HttpMessageConverter<?> legacy = converters.get(indexOf(LegacyJsonHttpMessageConverter.class, true));

        assertThat(legacy.canWrite(Map.class, MediaType.APPLICATION_JSON)).isTrue();
        assertThat(legacy.canWrite(ProblemDetail.class, MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(legacy.canWrite(Map.class, HAL_JSON)).isFalse();
    }

    @Test
    void defaultJsonConverterKeepsHypermediaTypes() {
        HttpMessageConverter<?> defaultJson = converters.get(indexOf(JacksonJsonHttpMessageConverter.class, true));

        assertThat(defaultJson).isNotInstanceOf(LegacyJsonHttpMessageConverter.class);
        assertThat(defaultJson.canWrite(Map.class, HAL_JSON)).isTrue();
    }

    @Test
    void legacyConverterIsPlacedBetweenStringAndDefaultJsonConverters() {
        int legacyIndex = indexOf(LegacyJsonHttpMessageConverter.class, true);

        assertThat(indexOf(StringHttpMessageConverter.class, true)).isLessThan(legacyIndex);
        assertThat(legacyIndex + 1).isEqualTo(indexOf(JacksonJsonHttpMessageConverter.class, true));
    }
}
