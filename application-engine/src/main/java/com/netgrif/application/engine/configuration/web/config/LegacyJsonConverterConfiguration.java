package com.netgrif.application.engine.configuration.web.config;

import com.netgrif.application.engine.configuration.properties.LegacyJsonConverterProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
@EnableConfigurationProperties(LegacyJsonConverterProperties.class)
@ConditionalOnProperty(value = "netgrif.engine.web.legacy-json-converter.enabled", havingValue = "true")
public class LegacyJsonConverterConfiguration implements WebMvcConfigurer {

    private final LegacyJsonConverterProperties properties;

    public LegacyJsonConverterConfiguration(LegacyJsonConverterProperties properties) {
        this.properties = properties;
    }

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        HttpMessageConverter<?> legacyConverter = new LegacyJsonHttpMessageConverter(LegacyJsonMapperFactory.create(properties));
        builder.configureMessageConvertersList(converters -> insertBeforeDefaultJsonConverter(converters, legacyConverter));
    }

    private static void insertBeforeDefaultJsonConverter(List<HttpMessageConverter<?>> converters, HttpMessageConverter<?> converter) {
        int index = 0;
        while (index < converters.size() && !JacksonJsonHttpMessageConverter.class.equals(converters.get(index).getClass())) {
            index++;
        }
        converters.add(index, converter);
    }
}
