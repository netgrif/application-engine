package com.netgrif.application.engine.workflow.web

import com.netgrif.application.engine.TestHelper
import com.netgrif.application.engine.auth.context.OriginFilter
import com.netgrif.application.engine.auth.service.RealmService
import com.netgrif.application.engine.adapter.spring.auth.domain.User
import com.netgrif.application.engine.objects.auth.domain.AbstractUser
import com.netgrif.application.engine.objects.auth.domain.ActorTransformer
import com.netgrif.application.engine.objects.auth.domain.Authority
import com.netgrif.application.engine.objects.auth.domain.enums.UserState
import com.netgrif.application.engine.objects.petrinet.domain.PetriNet
import com.netgrif.application.engine.objects.petrinet.domain.VersionType
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole
import com.netgrif.application.engine.objects.workflow.domain.Case
import com.netgrif.application.engine.petrinet.params.ImportPetriNetParams
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService
import com.netgrif.application.engine.startup.ImportHelper
import com.netgrif.application.engine.startup.runner.SuperCreatorRunner
import com.netgrif.application.engine.workflow.service.interfaces.IDataService
import com.netgrif.application.engine.workflow.service.interfaces.ITaskService
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.hateoas.MediaTypes
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.junit.jupiter.SpringExtension
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

import static org.hamcrest.Matchers.containsString
import static org.hamcrest.Matchers.not
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * End-to-end test of the authorization of {@code GET /api/task/{id}/data} and {@code GET /api/public/task/{id}/data}.
 * The whole request goes through the security filter chain, {@code @PreAuthorize} and the real
 * {@code TaskAuthorizationService}, which resolves the permissions of the roles and user refs stored on the task.
 */
@SpringBootTest
@ActiveProfiles(["test"])
@ExtendWith(SpringExtension.class)
class TaskGetDataEndpointAuthorizationTest {

    private static final String DATA_URL = "/api/task/%s/data"
    private static final String PUBLIC_DATA_URL = "/api/task/public/%s/data"
    private static final String ASSIGN_URL = "/api/task/assign/%s"

    /** Initial value of the text field, it must be present in the response only when the access was granted. */
    private static final String DATA_MARKER = "secret-data-text"
    private static final String SUCCESS_MESSAGE = "Get data groups successful"

    private MockMvc mvc

    private PetriNet net
    private Case useCase

    private Authentication adminAuth
    private Authentication viewRoleAuth
    private Authentication viewNegRoleAuth
    private Authentication assignOnlyRoleAuth
    private Authentication assignViewNegRoleAuth
    private Authentication otherAssignViewNegRoleAuth
    private Authentication noRoleAuth
    private Authentication grantedRefAuth
    private Authentication deniedRefAuth
    private Authentication viewRoleAndDeniedRefAuth
    private Authentication unlistedAuth

    @Autowired
    private WebApplicationContext wac

    @Autowired
    private ImportHelper importHelper

    @Autowired
    private IPetriNetService petriNetService

    @Autowired
    private SuperCreatorRunner superCreator

    @Autowired
    private TestHelper testHelper

    @Autowired
    private IWorkflowService workflowService

    @Autowired
    private ITaskService taskService

    @Autowired
    private IDataService dataService

    @Autowired
    private RealmService realmService

    @BeforeEach
    void before() {
        testHelper.truncateDbs()

        mvc = MockMvcBuilders
                .webAppContextSetup(wac)
                .apply(springSecurity())
                // switches the @Authorize aspect on, it only checks calls which originate from a request
                .addFilters(new OriginFilter())
                .build()

        def realm = realmService.getDefaultRealm().get()
        realm.setPublicAccess(true)
        realmService.updateRealm(realm.getName(), realm)

        def importOutcome = petriNetService.importPetriNet(ImportPetriNetParams.with()
                .xmlFile(new FileInputStream("src/test/resources/task_get_data_authorization_test.xml"))
                .releaseType(VersionType.MAJOR)
                .author(superCreator.getLoggedSuper())
                .build())
        assert importOutcome.getNet() != null
        net = importOutcome.getNet()

        def auths = importHelper.createAuthorities(["user": Authority.user, "admin": Authority.admin])
        ProcessRole viewPosRole = role("view_pos_role")
        ProcessRole viewNegRole = role("view_neg_role")
        ProcessRole assignOnlyRole = role("assign_only_role")
        ProcessRole assignViewNegRole = role("assign_view_neg_role")

        AbstractUser admin = createUser("gda_admin", [auths.get("admin")], [])
        AbstractUser viewRoleUser = createUser("gda_view_role", [auths.get("user")], [viewPosRole])
        AbstractUser viewNegRoleUser = createUser("gda_view_neg_role", [auths.get("user")], [viewNegRole])
        AbstractUser assignOnlyRoleUser = createUser("gda_assign_only_role", [auths.get("user")], [assignOnlyRole])
        AbstractUser assignViewNegRoleUser = createUser("gda_assign_view_neg_role", [auths.get("user")], [assignViewNegRole])
        AbstractUser otherAssignViewNegRoleUser = createUser("gda_other_assign_view_neg_role", [auths.get("user")], [assignViewNegRole])
        AbstractUser noRoleUser = createUser("gda_no_role", [auths.get("user")], [])
        AbstractUser grantedRefUser = createUser("gda_granted_ref", [auths.get("user")], [viewNegRole])
        AbstractUser deniedRefUser = createUser("gda_denied_ref", [auths.get("user")], [])
        AbstractUser viewRoleAndDeniedRefUser = createUser("gda_view_role_denied_ref", [auths.get("user")], [viewPosRole])
        AbstractUser unlistedUser = createUser("gda_unlisted", [auths.get("user")], [])

        adminAuth = authOf(admin)
        viewRoleAuth = authOf(viewRoleUser)
        viewNegRoleAuth = authOf(viewNegRoleUser)
        assignOnlyRoleAuth = authOf(assignOnlyRoleUser)
        assignViewNegRoleAuth = authOf(assignViewNegRoleUser)
        otherAssignViewNegRoleAuth = authOf(otherAssignViewNegRoleUser)
        noRoleAuth = authOf(noRoleUser)
        grantedRefAuth = authOf(grantedRefUser)
        deniedRefAuth = authOf(deniedRefUser)
        viewRoleAndDeniedRefAuth = authOf(viewRoleAndDeniedRefUser)
        unlistedAuth = authOf(unlistedUser)

        useCase = importHelper.createCaseAsSuper("Get data authorization", net)
        fillActorLists(grantedRefUser.stringId, [deniedRefUser.stringId, viewRoleAndDeniedRefUser.stringId])
    }

    // ---------------------------------------------------------------- authenticated endpoint, roles

    @Test
    void adminCanGetDataOfAnyTask() {
        ["ViewRoles", "RefGrant", "RefDeny", "NoPermissions", "AnonymousView", "AnonymousDeny"].each {
            expectGranted(getData(it, adminAuth))
        }
    }

    @Test
    void userWithViewRoleCanGetData() {
        expectGranted(getData("ViewRoles", viewRoleAuth))
    }

    @Test
    void userWithDeniedViewRoleCannotGetData() {
        expectDenied(getData("ViewRoles", viewNegRoleAuth))
    }

    @Test
    void userWithRoleWithoutViewPermissionCannotGetData() {
        expectDenied(getData("ViewRoles", assignOnlyRoleAuth))
    }

    @Test
    void userWithoutRoleCannotGetData() {
        expectDenied(getData("ViewRoles", noRoleAuth))
    }

    @Test
    void userCannotGetDataOfTaskWithoutAnyPermissions() {
        expectDenied(getData("NoPermissions", viewRoleAuth))
        expectDenied(getData("NoPermissions", noRoleAuth))
    }

    @Test
    void viewRoleOfOneTaskDoesNotGrantAccessToTaskOfAnotherPermissionSet() {
        // view_pos_role is not referenced on the task, nor does the user stand in its actor list
        expectDenied(getData("RefGrant", viewRoleAuth))
    }

    @Test
    void notAuthenticatedRequestIsRejected() {
        mvc.perform(get(String.format(DATA_URL, taskId("ViewRoles"))).accept(MediaTypes.HAL_JSON_VALUE))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(not(containsString(DATA_MARKER))))
    }

    // ---------------------------------------------------------------- authenticated endpoint, user refs

    @Test
    void userListedInActorListWithViewCanGetDataDespiteDeniedRole() {
        expectGranted(getData("RefGrant", grantedRefAuth))
    }

    @Test
    void userListedInActorListWithDeniedViewCannotGetData() {
        expectDenied(getData("RefDeny", deniedRefAuth))
    }

    @Test
    void userListedInActorListWithDeniedViewCannotGetDataDespiteViewRole() {
        expectDenied(getData("RefDeny", viewRoleAndDeniedRefAuth))
    }

    @Test
    void userNotListedInActorListFallsBackToRoles() {
        // the actor list of RefDeny is filled, but the user is not in it, so the role decides
        expectDenied(getData("RefDeny", unlistedAuth))
        expectGranted(getData("RefDeny", viewRoleAuth))
    }

    @Test
    void userNotListedInActorListWithDeniedRoleCannotGetData() {
        expectDenied(getData("RefGrant", viewNegRoleAuth))
        expectDenied(getData("RefGrant", unlistedAuth))
    }

    // ---------------------------------------------------------------- other endpoints are untouched

    @Test
    void assigneeCanGetDataOfTheirTaskWithoutExplicitViewPermission() {
        String taskId = taskId("ViewRoles")

        // assign alone is not the view permission, the task is not readable before the user is assigned
        expectDenied(getData("ViewRoles", assignOnlyRoleAuth))

        mvc.perform(get(String.format(ASSIGN_URL, taskId)).with(authentication(assignOnlyRoleAuth)))
                .andExpect(status().isOk())

        // nothing on the task decides about view for the user (explicitly), so the assignee may read it
        expectGranted(getData("ViewRoles", assignOnlyRoleAuth))
        // ...but only the assignee
        expectDenied(getData("ViewRoles", noRoleAuth))
    }

    @Test
    void assigneeCanGetDataEvenWhenViewIsExplicitlyDeniedToTheirRole() {
        String taskId = taskId("AssignViewDenied")

        // both users have the same role, which denies view
        expectDenied(getData("AssignViewDenied", assignViewNegRoleAuth))
        expectDenied(getData("AssignViewDenied", otherAssignViewNegRoleAuth))

        mvc.perform(get(String.format(ASSIGN_URL, taskId)).with(authentication(assignViewNegRoleAuth)))
                .andExpect(status().isOk())

        // the assignee always sees the task, the other user with the very same role does not
        expectGranted(getData("AssignViewDenied", assignViewNegRoleAuth))
        expectDenied(getData("AssignViewDenied", otherAssignViewNegRoleAuth))
    }

    @Test
    void assigneeCanDownloadFilesOfTheirTaskEvenWhenViewIsExplicitlyDenied() {
        String taskId = taskId("AssignViewDenied")
        String url = String.format("/api/task/%s/file?fieldId=text", taskId)

        mvc.perform(get(url).with(authentication(assignViewNegRoleAuth))).andExpect(status().isForbidden())

        mvc.perform(get(String.format(ASSIGN_URL, taskId)).with(authentication(assignViewNegRoleAuth)))
                .andExpect(status().isOk())

        // the request is authorized, the field is not a file field, so the handler fails later and not on the authorization
        int assigneeStatus
        try {
            assigneeStatus = mvc.perform(get(url).with(authentication(assignViewNegRoleAuth))).andReturn().response.status
        } catch (Exception ignored) {
            assigneeStatus = 500
        }
        assert assigneeStatus != 403 && assigneeStatus != 401: "Assignee was rejected with status $assigneeStatus"
        mvc.perform(get(url).with(authentication(otherAssignViewNegRoleAuth))).andExpect(status().isForbidden())
    }

    // ---------------------------------------------------------------- file endpoints use the same permission

    @Test
    void fileDownloadEndpointsRequireTheViewPermissionToo() {
        ["/api/task/%s/file?fieldId=text",
         "/api/task/%s/file_preview?fieldId=text",
         "/api/task/%s/file/named?fieldId=text&fileName=file.txt"].each { String template ->
            String url = String.format(template, taskId("ViewRoles"))

            mvc.perform(get(url).with(authentication(noRoleAuth))).andExpect(status().isForbidden())
            mvc.perform(get(url).with(authentication(viewNegRoleAuth))).andExpect(status().isForbidden())
            mvc.perform(get(url).with(authentication(assignOnlyRoleAuth))).andExpect(status().isForbidden())

            // the field is not a file field, so the handler of an authorized user fails later (as a response or as an
            // exception thrown out of the dispatcher), but never on the authorization
            int granted
            try {
                granted = mvc.perform(get(url).with(authentication(viewRoleAuth))).andReturn().response.status
            } catch (Exception ignored) {
                granted = 500
            }
            assert granted != 403 && granted != 401: "User with the view permission was rejected by $template with status $granted"
        }
    }

    // ---------------------------------------------------------------- public endpoint

    @Test
    void anonymousUserCanGetDataOfTaskViewableByAnonymousRole() {
        expectGranted(mvc.perform(get(String.format(PUBLIC_DATA_URL, taskId("AnonymousView")))
                .accept(MediaTypes.HAL_JSON_VALUE)))
    }

    @Test
    void anonymousUserCannotGetDataOfTaskWithDeniedAnonymousRole() {
        expectDeniedAnonymous(mvc.perform(get(String.format(PUBLIC_DATA_URL, taskId("AnonymousDeny")))
                .accept(MediaTypes.HAL_JSON_VALUE)))
    }

    @Test
    void anonymousUserCannotGetDataOfTaskWithoutAnonymousPermission() {
        expectDeniedAnonymous(mvc.perform(get(String.format(PUBLIC_DATA_URL, taskId("ViewRoles")))
                .accept(MediaTypes.HAL_JSON_VALUE)))
        expectDeniedAnonymous(mvc.perform(get(String.format(PUBLIC_DATA_URL, taskId("NoPermissions")))
                .accept(MediaTypes.HAL_JSON_VALUE)))
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions getData(String taskTitle, Authentication auth) {
        return mvc.perform(get(String.format(DATA_URL, taskId(taskTitle)))
                .accept(MediaTypes.HAL_JSON_VALUE)
                .with(authentication(auth)))
    }

    private static void expectGranted(ResultActions result) {
        result.andExpect(status().isOk())
                .andExpect(jsonPath('$.success').value(SUCCESS_MESSAGE))
                .andExpect(content().string(containsString(DATA_MARKER)))
    }

    private static void expectDenied(ResultActions result) {
        result.andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString(DATA_MARKER))))
    }

    /**
     * Spring answers a denied anonymous caller with the authentication entry point (401) instead of 403.
     */
    private static void expectDeniedAnonymous(ResultActions result) {
        result.andExpect(status().isUnauthorized())
                .andExpect(content().string(not(containsString(DATA_MARKER))))
    }

    private String taskId(String title) {
        return importHelper.getTaskId(title, useCase.stringId)
    }

    private ProcessRole role(String importId) {
        return net.roles.values().find { it.importId == importId }
    }

    private AbstractUser createUser(String name, List<Authority> authorities, List<ProcessRole> roles) {
        String email = "${name}@test.com" as String
        return importHelper.createUser(new User(firstName: name, lastName: "User", username: email, email: email,
                password: "password", state: UserState.ACTIVE), authorities as Authority[], roles as ProcessRole[])
    }

    private static Authentication authOf(AbstractUser user) {
        return new UsernamePasswordAuthenticationToken(ActorTransformer.toLoggedUser(user), "password", user.authoritySet as List)
    }

    /**
     * Fills the actor lists of the case and lets the task service resolve them into the actors of the tasks.
     */
    private void fillActorLists(String grantedUserId, List<String> deniedUserIds) {
        def outcome = dataService.setData(taskId("Setup"), ImportHelper.populateDataset([
                "grant_ul": ["value": [grantedUserId], "type": "actorList"],
                "deny_ul" : ["value": deniedUserIds, "type": "actorList"]
        ] as Map))
        useCase = workflowService.save(outcome.getCase())
        taskService.resolveActorRef(useCase)
    }
}
