package com.netgrif.application.engine.workflow.service;

import com.netgrif.application.engine.adapter.spring.workflow.domain.Task;
import com.netgrif.application.engine.objects.auth.domain.ActorTransformer;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole;
import com.netgrif.application.engine.objects.petrinet.domain.roles.RolePermission;
import com.netgrif.application.engine.petrinet.domain.throwable.IllegalTaskStateException;
import com.netgrif.application.engine.workflow.service.interfaces.ITaskService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static com.netgrif.application.engine.workflow.service.AuthorizationTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;

/**
 * Unit tests of {@link TaskAuthorizationService}. The task service is mocked, all domain objects are real.
 */
@ExtendWith(MockitoExtension.class)
class TaskAuthorizationServiceTest {

    @Mock
    private ITaskService taskService;

    @InjectMocks
    private TaskAuthorizationService service;

    private Task task;

    @BeforeEach
    void setUp() {
        task = new Task();
        task.setRoles(new HashMap<>());
        task.setActorRefs(new HashMap<>());
        task.setActors(new HashMap<>());
        lenient().when(taskService.findById(task.getStringId())).thenReturn(task);
    }

    private String taskId() {
        return task.getStringId();
    }

    /**
     * Assigns the task the same way the task service does. Only the persisted assignee reference is set, the transient
     * task user is deliberately left unloaded, because the authorization must not depend on it.
     */
    private void assignTo(LoggedUser user) {
        task.setAssignee(ActorTransformer.toActorRef(user));
    }

    /**
     * Declares an actor-ref field on the task (so user-list permissions are evaluated) and gives the actor the permissions.
     */
    private void actorPermissions(String actorId, Map<String, Boolean> permissions) {
        task.getActorRefs().putIfAbsent("someActorRefField", new HashMap<>());
        task.getActors().put(actorId, permissions);
    }

    @Nested
    class CanCallGetData {

        @Test
        void adminIsAlwaysAllowed() {
            assertTrue(service.canCallGetData(admin(), taskId()));
        }

        @Test
        void adminIsAllowedEvenWhenViewIsDeniedForEveryone() {
            LoggedUser admin = admin();
            ProcessRole role = roleOf(admin);
            task.getRoles().put(role.getStringId(), perms("view", false));
            actorPermissions(admin.getStringId(), perms("view", false));

            assertTrue(service.canCallGetData(admin, taskId()));
        }

        @Test
        void roleWithViewIsAllowed() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void roleWithExplicitlyDeniedViewIsDenied() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void roleWithoutViewPermissionIsDenied() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("assign", true, "finish", true));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void roleNotHeldByUserIsDenied() {
            LoggedUser user = user();
            task.getRoles().put(role().getStringId(), perms("view", true));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void oneDeniedRoleWinsOverGrantedRole() {
            LoggedUser user = user();
            ProcessRole granted = roleOf(user);
            ProcessRole denied = roleOf(user);
            task.getRoles().put(granted.getStringId(), perms("view", true));
            task.getRoles().put(denied.getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void viewGrantedByOneRoleAndNotMentionedByAnotherIsAllowed() {
            LoggedUser user = user();
            ProcessRole granted = roleOf(user);
            ProcessRole other = roleOf(user);
            task.getRoles().put(granted.getStringId(), perms("view", true));
            task.getRoles().put(other.getStringId(), perms("assign", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void taskWithoutAnyPermissionsIsDeniedForRegularUser() {
            assertFalse(service.canCallGetData(user(), taskId()));
        }

        @Test
        void userRefWithViewIsAllowed() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("view", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void userRefWithDeniedViewIsDenied() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void userRefOverridesRolePermissions() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", true));
            actorPermissions(user.getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void userRefGrantOverridesDeniedRole() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", false));
            actorPermissions(user.getStringId(), perms("view", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void userRefWithoutViewFallsBackToRoles() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", true));
            actorPermissions(user.getStringId(), perms("assign", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void actorRefOfAnotherUserFallsBackToRoles() {
            LoggedUser user = user();
            ProcessRole role = roleOf(user);
            task.getRoles().put(role.getStringId(), perms("view", true));
            actorPermissions(new ObjectId().toString(), perms("view", false));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void actorRefOfAnotherUserDoesNotGrantAccess() {
            actorPermissions(new ObjectId().toString(), perms("view", true));

            assertFalse(service.canCallGetData(user(), taskId()));
        }

        @Test
        void groupWithViewIsAllowed() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(groupId, perms("view", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void groupWithDeniedViewIsDenied() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(groupId, perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void deniedGroupWinsOverGrantedUser() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(user.getStringId(), perms("view", true));
            task.getActors().put(groupId, perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void deniedUserWinsOverGrantedGroup() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(user.getStringId(), perms("view", false));
            task.getActors().put(groupId, perms("view", true));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void actorsAreIgnoredWhenTaskHasNoActorRefs() {
            LoggedUser user = user();
            task.getActors().put(user.getStringId(), perms("view", true));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeOfTaskWithoutAnyPermissionsIsAllowed() {
            LoggedUser user = user();
            assignTo(user);

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeWhoseRolesDoNotMentionViewIsAllowed() {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true, "finish", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeWithoutAnyMatchingRoleIsAllowed() {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(role().getStringId(), perms("view", true));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeWithExplicitlyDeniedViewRoleIsStillAllowed() {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("view", false));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeWithDeniedViewUserRefIsStillAllowed() {
            LoggedUser user = user();
            assignTo(user);
            actorPermissions(user.getStringId(), perms("view", false));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void assigneeWithDeniedViewRoleAndUserRefIsStillAllowed() {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("view", false));
            actorPermissions(user.getStringId(), perms("view", false));

            assertTrue(service.canCallGetData(user, taskId()));
        }

        @Test
        void explicitlyDeniedViewStillDeniesUserWhoIsNotTheAssignee() {
            LoggedUser user = user();
            assignTo(user());
            task.getRoles().put(roleOf(user).getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(user, taskId()));
        }

        @Test
        void taskAssignedToDeletedUserWhoseUserIsNotLoadedDoesNotFailTheCheck() {
            // task.getUser() stays null, as when the assigned user no longer exists
            assignTo(user());

            assertFalse(service.canCallGetData(user(), taskId()));
            assertFalse(service.canCallGetData(anonymousUser(), taskId()));
        }

        @Test
        void userOfTaskAssignedToSomeoneElseIsDenied() {
            assignTo(user());

            assertFalse(service.canCallGetData(user(), taskId()));
        }

        @Test
        void anonymousUserWithViewRoleIsAllowed() {
            LoggedUser anonymous = anonymousUser();
            task.getRoles().put(roleOf(anonymous).getStringId(), perms("view", true));

            assertTrue(service.canCallGetData(anonymous, taskId()));
        }

        @Test
        void anonymousUserWithoutViewPermissionIsDenied() {
            LoggedUser anonymous = anonymousUser();
            task.getRoles().put(roleOf(anonymous).getStringId(), perms("assign", true));

            assertFalse(service.canCallGetData(anonymous, taskId()));
        }

        @Test
        void anonymousUserWithDeniedViewRoleIsDenied() {
            LoggedUser anonymous = anonymousUser();
            task.getRoles().put(roleOf(anonymous).getStringId(), perms("view", false));

            assertFalse(service.canCallGetData(anonymous, taskId()));
        }

        @Test
        void anonymousUserAssignedAsAnotherAnonymousUserWithoutPermissionsIsAllowed() {
            LoggedUser anonymous = anonymousUser();
            assignTo(anonymousUser());

            assertTrue(service.canCallGetData(anonymous, taskId()));
        }

        @Test
        void anonymousUserIsDeniedTaskAssignedToRegularUser() {
            assignTo(user());

            assertFalse(service.canCallGetData(anonymousUser(), taskId()));
        }
    }

    @Nested
    class CanCallAssign {

        @Test
        void adminIsAllowed() {
            assertTrue(service.canCallAssign(admin(), taskId()));
        }

        @Test
        void roleWithAssignIsAllowed() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true));

            assertTrue(service.canCallAssign(user, taskId()));
        }

        @Test
        void roleWithDeniedAssignIsDenied() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", false));

            assertFalse(service.canCallAssign(user, taskId()));
        }

        @Test
        void viewPermissionDoesNotAllowAssign() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("view", true));

            assertFalse(service.canCallAssign(user, taskId()));
        }

        @Test
        void userRefWithAssignIsAllowed() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("assign", true));

            assertTrue(service.canCallAssign(user, taskId()));
        }

        @Test
        void userRefOverridesRoles() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true));
            actorPermissions(user.getStringId(), perms("assign", false));

            assertFalse(service.canCallAssign(user, taskId()));
        }

        @Test
        void taskWithoutPermissionsIsDenied() {
            assertFalse(service.canCallAssign(user(), taskId()));
        }
    }

    @Nested
    class CanCallDelegate {

        @Test
        void adminIsAllowed() {
            assertTrue(service.canCallDelegate(admin(), taskId()));
        }

        @Test
        void roleWithDelegateIsAllowed() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("delegate", true));

            assertTrue(service.canCallDelegate(user, taskId()));
        }

        @Test
        void roleWithDeniedDelegateIsDenied() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("delegate", false));

            assertFalse(service.canCallDelegate(user, taskId()));
        }

        @Test
        void userRefOverridesRoles() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("delegate", false));
            actorPermissions(user.getStringId(), perms("delegate", true));

            assertTrue(service.canCallDelegate(user, taskId()));
        }

        @Test
        void taskWithoutPermissionsIsDenied() {
            assertFalse(service.canCallDelegate(user(), taskId()));
        }
    }

    @Nested
    class CanCallFinish {

        @Test
        void unassignedTaskThrowsEvenForAdmin() {
            assertThrows(IllegalTaskStateException.class, () -> service.canCallFinish(admin(), taskId()));
        }

        @Test
        void adminIsAllowedWithoutBeingAssignee() throws IllegalTaskStateException {
            assignTo(user());

            assertTrue(service.canCallFinish(admin(), taskId()));
        }

        @Test
        void nonAssigneeIsDeniedEvenWithFinishRole() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user());
            task.getRoles().put(roleOf(user).getStringId(), perms("finish", true));

            assertFalse(service.canCallFinish(user, taskId()));
        }

        @Test
        void assigneeWithFinishRoleIsAllowed() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("finish", true));

            assertTrue(service.canCallFinish(user, taskId()));
        }

        @Test
        void assigneeWithDeniedFinishRoleIsDenied() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("finish", false));

            assertFalse(service.canCallFinish(user, taskId()));
        }

        @Test
        void assigneeWithFinishUserRefIsAllowed() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            actorPermissions(user.getStringId(), perms("finish", true));

            assertTrue(service.canCallFinish(user, taskId()));
        }

        @Test
        void assigneeWithoutAnyFinishPermissionIsDenied() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);

            assertFalse(service.canCallFinish(user, taskId()));
        }

        @Test
        void anonymousUserIsTreatedAsAssigneeOfTaskAssignedToAnotherAnonymousUser() throws IllegalTaskStateException {
            LoggedUser anonymous = anonymousUser();
            assignTo(anonymousUser());
            task.getRoles().put(roleOf(anonymous).getStringId(), perms("finish", true));

            assertTrue(service.canCallFinish(anonymous, taskId()));
        }

        @Test
        void anonymousUserIsNotAssigneeOfTaskAssignedToRegularUser() throws IllegalTaskStateException {
            LoggedUser anonymous = anonymousUser();
            assignTo(user());
            task.getRoles().put(roleOf(anonymous).getStringId(), perms("finish", true));

            assertFalse(service.canCallFinish(anonymous, taskId()));
        }
    }

    @Nested
    class CanCallCancel {

        @Test
        void unassignedTaskThrowsEvenForAdmin() {
            assertThrows(IllegalTaskStateException.class, () -> service.canCallCancel(admin(), taskId()));
        }

        @Test
        void adminIsAllowedWithoutBeingAssignee() throws IllegalTaskStateException {
            assignTo(user());

            assertTrue(service.canCallCancel(admin(), taskId()));
        }

        @Test
        void nonAssigneeIsDenied() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user());
            task.getRoles().put(roleOf(user).getStringId(), perms("cancel", true));

            assertFalse(service.canCallCancel(user, taskId()));
        }

        @Test
        void assigneeWithCancelRoleIsAllowed() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("cancel", true));

            assertTrue(service.canCallCancel(user, taskId()));
        }

        @Test
        void assigneeWithDeniedCancelRoleIsDenied() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("cancel", false));

            assertFalse(service.canCallCancel(user, taskId()));
        }

        @Test
        void assigneeIsDeniedWhenAssignedUserPolicyForbidsCancel() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("cancel", true));
            task.setAssignedUserPolicy(perms("cancel", false));

            assertFalse(service.canCallCancel(user, taskId()));
        }

        @Test
        void assignedUserPolicyDoesNotRestrictAdmin() throws IllegalTaskStateException {
            assignTo(user());
            task.setAssignedUserPolicy(perms("cancel", false));

            assertTrue(service.canCallCancel(admin(), taskId()));
        }

        @Test
        void assigneeWithCancelUserRefOverridesRoles() throws IllegalTaskStateException {
            LoggedUser user = user();
            assignTo(user);
            task.getRoles().put(roleOf(user).getStringId(), perms("cancel", false));
            actorPermissions(user.getStringId(), perms("cancel", true));

            assertTrue(service.canCallCancel(user, taskId()));
        }
    }

    @Nested
    class CanCallSaveDataAndFile {

        @Test
        void adminIsAllowed() {
            assertTrue(service.canCallSaveData(admin(), taskId()));
            assertTrue(service.canCallSaveFile(admin(), taskId()));
        }

        @Test
        void assigneeIsAllowed() {
            LoggedUser user = user();
            assignTo(user);

            assertTrue(service.canCallSaveData(user, taskId()));
            assertTrue(service.canCallSaveFile(user, taskId()));
        }

        @Test
        void nonAssigneeIsDenied() {
            assignTo(user());
            LoggedUser other = user();

            assertFalse(service.canCallSaveData(other, taskId()));
            assertFalse(service.canCallSaveFile(other, taskId()));
        }

        @Test
        void unassignedTaskIsDeniedForRegularUser() {
            LoggedUser user = user();

            assertFalse(service.canCallSaveData(user, taskId()));
            assertFalse(service.canCallSaveFile(user, taskId()));
        }

        @Test
        void viewPermissionDoesNotAllowWriting() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("view", true, "set", true));

            assertFalse(service.canCallSaveData(user, taskId()));
        }
    }

    @Nested
    class IsAssignee {

        @Test
        void unassignedTaskHasNoAssignee() {
            assertFalse(service.isAssignee(user(), task));
        }

        @Test
        void matchingUserIsAssignee() {
            LoggedUser user = user();
            assignTo(user);

            assertTrue(service.isAssignee(user, task));
            assertTrue(service.isAssignee(user, taskId()));
        }

        @Test
        void differentUserIsNotAssignee() {
            assignTo(user());

            assertFalse(service.isAssignee(user(), task));
        }

        @Test
        void anonymousUserIsAssigneeOfTaskAssignedToAnotherAnonymousUser() {
            assignTo(anonymousUser());

            assertTrue(service.isAssignee(anonymousUser(), task));
        }

        @Test
        void anonymousUserIsNotAssigneeOfTaskAssignedToRegularUser() {
            assignTo(user());

            assertFalse(service.isAssignee(anonymousUser(), task));
        }

        @Test
        void assigneeCheckDoesNotNeedTheTransientTaskUser() {
            LoggedUser assignee = user();
            assignTo(assignee);

            assertNull(task.getUser());
            assertTrue(service.isAssignee(assignee, task));
            assertFalse(service.isAssignee(user(), task));
            assertFalse(service.isAssignee(anonymousUser(), task));
        }

        @Test
        void regularUserIsNotAssigneeOfTaskAssignedToAnonymousUser() {
            assignTo(anonymousUser());

            assertFalse(service.isAssignee(user(), task));
        }
    }

    @Nested
    class PermissionLookups {

        @Test
        void rolePermissionIsNullWhenTaskHasNoRoles() {
            assertNull(service.userHasAtLeastOneRolePermission(user(), task, RolePermission.VIEW));
        }

        @Test
        void rolePermissionIsNullWhenUserRolesDoNotMatchRequestedPermission() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true));

            assertNull(service.userHasAtLeastOneRolePermission(user, task, RolePermission.VIEW));
        }

        @Test
        void rolePermissionIsTrueWhenAtLeastOneRequestedPermissionIsGranted() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true));

            assertEquals(Boolean.TRUE, service.userHasAtLeastOneRolePermission(user, task, RolePermission.VIEW, RolePermission.ASSIGN));
        }

        @Test
        void rolePermissionIsFalseWhenAnyRequestedPermissionIsDenied() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("assign", true, "view", false));

            assertEquals(Boolean.FALSE, service.userHasAtLeastOneRolePermission(user, task, RolePermission.VIEW, RolePermission.ASSIGN));
        }

        @Test
        void rolePermissionByTaskIdLoadsTheTask() {
            LoggedUser user = user();
            task.getRoles().put(roleOf(user).getStringId(), perms("view", true));

            assertEquals(Boolean.TRUE, service.userHasAtLeastOneRolePermission(user, taskId(), RolePermission.VIEW));
        }

        @Test
        void userListPermissionIsNullWhenTaskHasNoActorRefs() {
            assertNull(service.userHasUserListPermission(user(), task, RolePermission.VIEW));
        }

        @Test
        void userListPermissionIsNullWhenUserIsNotListed() {
            actorPermissions(new ObjectId().toString(), perms("view", true));

            assertNull(service.userHasUserListPermission(user(), task, RolePermission.VIEW));
        }

        @Test
        void userListPermissionIsNullWhenListedWithoutRequestedPermission() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("assign", true));

            assertNull(service.userHasUserListPermission(user, task, RolePermission.VIEW));
        }

        @Test
        void userListPermissionReflectsGrantAndDenial() {
            LoggedUser granted = user();
            LoggedUser denied = user();
            actorPermissions(granted.getStringId(), perms("view", true));
            actorPermissions(denied.getStringId(), perms("view", false));

            assertEquals(Boolean.TRUE, service.userHasUserListPermission(granted, task, RolePermission.VIEW));
            assertEquals(Boolean.FALSE, service.userHasUserListPermission(denied, task, RolePermission.VIEW));
        }

        @Test
        void userListPermissionByTaskIdLoadsTheTask() {
            LoggedUser user = user();
            actorPermissions(user.getStringId(), perms("view", true));

            assertEquals(Boolean.TRUE, service.userHasUserListPermission(user, taskId(), RolePermission.VIEW));
        }

        @Test
        void userListDoesNotMutateTaskPermissionsWhenMergingGroups() {
            LoggedUser user = user();
            String groupId = new ObjectId().toString();
            user.addGroupId(groupId);
            actorPermissions(user.getStringId(), perms("view", true));
            task.getActors().put(groupId, perms("view", false));

            service.userHasUserListPermission(user, task, RolePermission.VIEW);

            assertEquals(Boolean.TRUE, task.getActors().get(user.getStringId()).get("view"));
        }
    }
}
