package com.netgrif.application.engine.configuration.web.config;

import com.netgrif.application.engine.configuration.properties.LegacyJsonConverterProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@Order(Ordered.LOWEST_PRECEDENCE)
@EnableConfigurationProperties(LegacyJsonConverterProperties.class)
@ConditionalOnProperty(value = "netgrif.engine.web.legacy-json-converter.enabled", havingValue = "true")
public class LegacyJsonConverterConfiguration implements WebMvcConfigurer {

    private final LegacyJsonConverterProperties properties;

    public LegacyJsonConverterConfiguration(LegacyJsonConverterProperties properties) {
        this.properties = properties;
    }

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.withJsonConverter(new JacksonJsonHttpMessageConverter(LegacyJsonMapperFactory.create(properties)));
    }
}
