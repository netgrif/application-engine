package com.netgrif.application.engine.configuration

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springdoc.webmvc.api.MultipleOpenApiWebMvcResource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.junit.jupiter.SpringExtension

import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertTrue

@ExtendWith(SpringExtension.class)
@ActiveProfiles(["test"])
@SpringBootTest
class OpenApiGenerationTest {

    @Autowired
    private MultipleOpenApiWebMvcResource openApiResource

    private String generate(String group) {
        def request = new MockHttpServletRequest("GET", "/v3/api-docs/" + group)
        request.setServerName("localhost")
        request.setServerPort(80)
        byte[] json = openApiResource.openapiJson(request, "/v3/api-docs", group, Locale.ENGLISH)
        return new String(json, "UTF-8")
    }

    @Test
    void allGroupIsGenerated() {
        String json = generate("all")

        assertFalse(json.isEmpty())
        assertTrue(json.contains("\"openapi\""))
        assertTrue(json.contains("\"/api/"))
        assertTrue(json.contains("/api/workflow/case/search2"))
    }

    @Test
    void publicGroupIsGenerated() {
        String json = generate("public")

        assertFalse(json.isEmpty())
        assertTrue(json.contains("\"openapi\""))
        assertTrue(json.contains("\"/api/"))
    }
}
