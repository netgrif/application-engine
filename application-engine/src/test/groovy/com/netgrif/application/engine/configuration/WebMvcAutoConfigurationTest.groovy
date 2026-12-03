package com.netgrif.application.engine.configuration

import com.netgrif.application.engine.TestHelper
import com.netgrif.application.engine.adapter.spring.auth.domain.AuthorityImpl
import com.netgrif.application.engine.adapter.spring.auth.domain.User
import com.netgrif.application.engine.objects.auth.domain.ActorTransformer
import com.netgrif.application.engine.objects.auth.domain.Authority
import com.netgrif.application.engine.objects.auth.domain.enums.UserState
import com.netgrif.application.engine.objects.petrinet.domain.VersionType
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole
import com.netgrif.application.engine.petrinet.params.ImportPetriNetParams
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService
import com.netgrif.application.engine.startup.ImportHelper
import com.netgrif.application.engine.startup.runner.SuperCreatorRunner
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.hateoas.MediaTypes
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.WebAuthenticationDetails
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.junit.jupiter.SpringExtension
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

import static org.hamcrest.Matchers.containsString
import static org.hamcrest.Matchers.isA
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

abstract class WebMvcAutoConfigurationTestBase {

    protected static final String PETRI_NET_SEARCH_URL = "/api/petrinet/search"
    private static final String ADMIN_EMAIL = "webmvc-admin@test.com"

    protected MockMvc mvc

    @Autowired
    protected WebApplicationContext wac

    @Autowired
    private ImportHelper importHelper

    @Autowired
    private TestHelper testHelper

    @Autowired
    private IPetriNetService petriNetService

    @Autowired
    private SuperCreatorRunner superCreator

    protected Authentication adminAuth

    @BeforeEach
    void before() {
        testHelper.truncateDbs()

        mvc = MockMvcBuilders
                .webAppContextSetup(wac)
                .apply(springSecurity())
                .build()

        def auths = importHelper.createAuthorities(["admin": Authority.admin])
        def adminUser = importHelper.createUser(new User(firstName: "WebMvc", lastName: "Admin", username: ADMIN_EMAIL, email: ADMIN_EMAIL, password: "password", state: UserState.ACTIVE),
                [auths.get("admin")] as Authority[],
                [] as ProcessRole[])
        adminAuth = new UsernamePasswordAuthenticationToken(ActorTransformer.toLoggedUser(adminUser), "password", [auths.get("admin")] as List<AuthorityImpl>)
        adminAuth.setDetails(new WebAuthenticationDetails(new MockHttpServletRequest()))

        def net = petriNetService.importPetriNet(ImportPetriNetParams.with()
                .xmlFile(new FileInputStream("src/test/resources/userrefs_test.xml"))
                .releaseType(VersionType.MAJOR)
                .author(superCreator.getLoggedSuper())
                .build()).getNet()
        assert net
    }

    @Test
    void petriNetSearchSerializesCreatedDateAsArray() {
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

@ExtendWith(SpringExtension.class)
@ActiveProfiles(["test"])
@SpringBootTest
class WebMvcAutoConfigurationTest extends WebMvcAutoConfigurationTestBase {

    private MockMvc unsecuredMvc() {
        return MockMvcBuilders.webAppContextSetup(wac).build()
    }

    @Test
    void apiDocsAreServed() {
        unsecuredMvc().perform(get("/v3/api-docs").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("openapi")))
    }

    @Test
    void swaggerUiIsServedOrRedirected() {
        unsecuredMvc().perform(get("/swagger-ui/index.html"))
                .andExpect(status().is2xxSuccessful())
    }
}

@ExtendWith(SpringExtension.class)
@ActiveProfiles(["test"])
@SpringBootTest(properties = ["netgrif.engine.openapi.enabled=false"])
class WebMvcAutoConfigurationOpenApiDisabledTest extends WebMvcAutoConfigurationTestBase {
}
