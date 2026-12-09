package com.netgrif.application.engine.configuration.web.config;

import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

final class LegacyJsonHttpMessageConverter extends JacksonJsonHttpMessageConverter {

    LegacyJsonHttpMessageConverter(JsonMapper mapper) {
        super(mapper);
        setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON));
    }
}
