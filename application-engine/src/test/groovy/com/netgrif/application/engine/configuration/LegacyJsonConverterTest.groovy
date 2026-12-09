package com.netgrif.application.engine.configuration

import com.netgrif.application.engine.configuration.web.config.LegacyJsonConverterConfiguration
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.hateoas.MediaTypes
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.junit.jupiter.SpringExtension
import org.springframework.test.web.servlet.ResultActions

import static org.hamcrest.Matchers.containsString
import static org.hamcrest.Matchers.isA
import static org.hamcrest.Matchers.matchesPattern
import static org.hamcrest.Matchers.not
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

abstract class LegacyJsonConverterTestBase extends WebMvcAutoConfigurationTestBase {

    protected static final String LOGGED_USER_URL = "/api/users/me"

    protected ResultActions loggedUser() {
        return mvc.perform(get(LOGGED_USER_URL)
                .accept(MediaType.APPLICATION_JSON)
                .with(authentication(this.adminAuth)))
    }
}

@ExtendWith(SpringExtension.class)
@ActiveProfiles(["test"])
@SpringBootTest
class LegacyJsonConverterDisabledTest extends LegacyJsonConverterTestBase {

    @Test
    void legacyConverterConfigurationIsNotRegistered() {
        assert wac.getBeansOfType(LegacyJsonConverterConfiguration).isEmpty()
    }

    @Test
    void plainJsonDoesNotWriteIsoDatesOrNullFields() {
        loggedUser()
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.createdAt', not(isA(String))))
                .andExpect(content().string(not(containsString('"impersonated":null'))))
    }
}

@ExtendWith(SpringExtension.class)
@ActiveProfiles(["test"])
@SpringBootTest(properties = ["netgrif.engine.web.legacy-json-converter.enabled=true"])
class LegacyJsonConverterEnabledTest extends LegacyJsonConverterTestBase {

    @Test
    void legacyConverterConfigurationIsRegistered() {
        assert wac.getBeansOfType(LegacyJsonConverterConfiguration).size() == 1
    }

    @Test
    void plainJsonWritesIsoDatesAndNullFields() {
        loggedUser()
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.createdAt', matchesPattern('\\d{4}-\\d{2}-\\d{2}T.*')))
                .andExpect(content().string(containsString('"impersonated":null')))
    }

    @Test
    void jsonHasIsoDateWhileHalJsonKeepsArrayDate() {
        loggedUser()
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.createdAt', isA(String)))

        mvc.perform(post(PETRI_NET_SEARCH_URL)
                .accept(MediaTypes.HAL_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .with(authentication(this.adminAuth))
                .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.content[0].createdDate').isArray())
                .andExpect(jsonPath('$.content[0].createdDate[0]', isA(Integer)))
    }
}
