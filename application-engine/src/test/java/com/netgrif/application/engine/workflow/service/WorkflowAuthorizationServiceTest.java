package com.netgrif.application.engine.workflow.service;

import com.netgrif.application.engine.adapter.spring.petrinet.domain.PetriNet;
import com.netgrif.application.engine.adapter.spring.workflow.domain.Case;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRolePermission;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;

import static com.netgrif.application.engine.workflow.service.AuthorizationTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;

/**
 * Unit tests of {@link WorkflowAuthorizationService}. Workflow and Petri net services are mocked, all domain objects are real.
 */
@ExtendWith(MockitoExtension.class)
class WorkflowAuthorizationServiceTest {

    private static final String CASE_ID = "caseId";
    private static final String NET_ID = "netId";

    @Mock
    private IWorkflowService workflowService;

    @Mock
    private IPetriNetService petriNetService;

    @InjectMocks
    private WorkflowAuthorizationService service;

    private PetriNet net;
    private Case useCase;

    @BeforeEach
    void setUp() {
        net = new PetriNet();
        net.setPermissions(new HashMap<>());
        useCase = new Case();
        useCase.setPetriNet(net);
        lenient().when(petriNetService.getPetriNet(NET_ID)).thenReturn(net);
        lenient().when(workflowService.findOneProjected(CASE_ID, List.of())).thenReturn(useCase);
    }

    private void actorPermissions(String actorId, java.util.Map<String, Boolean> permissions) {
        useCase.getActorRefs().putIfAbsent("someActorRefField", new HashMap<>());
        useCase.getActors().put(actorId, permissions);
    }

    @Nested
    class CanCallCreate {

        @Test
        void adminIsAllowed() {
            assertTrue(service.canCallCreate(admin(), NET_ID));
        }

        @Test
        void roleWithCreateIsAllowed() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("create", true));

            assertTrue(service.canCallCreate(user, NET_ID));
        }

        @Test
        void roleWithDeniedCreateIsDenied() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("create", false));

            assertFalse(service.canCallCreate(user, NET_ID));
        }

        @Test
        void oneDeniedRoleWinsOverGrantedRole() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("create", true));
            net.getPermissions().put(roleOf(user).getStringId(), perms("create", false));

            assertFalse(service.canCallCreate(user, NET_ID));
        }

        @Test
        void roleWithoutCreatePermissionIsDeniedInsteadOfThrowing() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true));

            assertFalse(service.canCallCreate(user, NET_ID));
        }

        @Test
        void roleNotHeldByUserIsDenied() {
            net.getPermissions().put(role().getStringId(), perms("create", true));

            assertFalse(service.canCallCreate(user(), NET_ID));
        }

        @Test
        void netWithoutPermissionsIsDeniedInsteadOfThrowing() {
            assertFalse(service.canCallCreate(user(), NET_ID));
        }
    }

    @Nested
    class CanCallDelete {

        @Test
        void adminIsAllowed() {
            assertTrue(service.canCallDelete(admin(), CASE_ID));
        }

        @Test
        void netRoleWithDeleteIsAllowed() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true));

            assertTrue(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void netRoleWithDeniedDeleteIsDenied() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", false));

            assertFalse(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void netRoleWithoutDeleteIsDenied() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("create", true));

            assertFalse(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void netWithoutPermissionsIsDenied() {
            assertFalse(service.canCallDelete(user(), CASE_ID));
        }

        @Test
        void userRefWithDeleteIsAllowed() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("delete", true));

            assertTrue(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void userRefWithDeniedDeleteIsDenied() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("delete", false));

            assertFalse(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void userRefOverridesNetRoles() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true));
            actorPermissions(user.getStringId(), perms("delete", false));

            assertFalse(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void userRefGrantOverridesDeniedNetRole() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", false));
            actorPermissions(user.getStringId(), perms("delete", true));

            assertTrue(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void userRefWithoutDeleteFallsBackToNetRoles() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true));
            actorPermissions(user.getStringId(), perms("view", true));

            assertTrue(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void groupWithDeleteIsAllowed() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(groupId, perms("delete", true));

            assertTrue(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void deniedGroupWinsOverGrantedUser() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(user.getStringId(), perms("delete", true));
            useCase.getActors().put(groupId, perms("delete", false));

            assertFalse(service.canCallDelete(user, CASE_ID));
        }

        @Test
        void actorRefOfAnotherUserDoesNotGrantAccess() {
            actorPermissions(new ObjectId().toString(), perms("delete", true));

            assertFalse(service.canCallDelete(user(), CASE_ID));
        }
    }

    @Nested
    class PermissionLookups {

        @Test
        void rolePermissionIsNullWhenNoRoleMatches() {
            net.getPermissions().put(role().getStringId(), perms("create", true));

            assertNull(service.userHasAtLeastOneRolePermission(user(), net, ProcessRolePermission.CREATE));
        }

        @Test
        void rolePermissionIsTrueWhenAtLeastOneRequestedPermissionIsGranted() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true));

            assertEquals(Boolean.TRUE, service.userHasAtLeastOneRolePermission(user, net,
                    ProcessRolePermission.CREATE, ProcessRolePermission.DELETE));
        }

        @Test
        void rolePermissionIsFalseWhenAnyRequestedPermissionIsDenied() {
            LoggedUser user = user();
            net.getPermissions().put(roleOf(user).getStringId(), perms("delete", true, "create", false));

            assertEquals(Boolean.FALSE, service.userHasAtLeastOneRolePermission(user, net,
                    ProcessRolePermission.CREATE, ProcessRolePermission.DELETE));
        }

        @Test
        void rolePermissionsAreAggregatedOverAllUserRoles() {
            LoggedUser user = user();
            ProcessRole granting = roleOf(user);
            ProcessRole denying = roleOf(user);
            net.getPermissions().put(granting.getStringId(), perms("delete", true));
            net.getPermissions().put(denying.getStringId(), perms("delete", false));

            assertEquals(Boolean.FALSE, service.userHasAtLeastOneRolePermission(user, net, ProcessRolePermission.DELETE));
        }

        @Test
        void userListPermissionIsNullWhenCaseHasNoActorRefs() {
            assertNull(service.userHasUserListPermission(user(), useCase, ProcessRolePermission.DELETE));
        }

        @Test
        void userListPermissionIsNullWhenUserIsNotListed() {
            actorPermissions(new ObjectId().toString(), perms("delete", true));

            assertNull(service.userHasUserListPermission(user(), useCase, ProcessRolePermission.DELETE));
        }

        @Test
        void userListPermissionReflectsGrantAndDenial() {
            LoggedUser granted = user();
            LoggedUser denied = user();
            actorPermissions(granted.getStringId(), perms("delete", true));
            actorPermissions(denied.getStringId(), perms("delete", false));

            assertEquals(Boolean.TRUE, service.userHasUserListPermission(granted, useCase, ProcessRolePermission.DELETE));
            assertEquals(Boolean.FALSE, service.userHasUserListPermission(denied, useCase, ProcessRolePermission.DELETE));
        }
    }
}
