package com.netgrif.application.engine.workflow.service;

import com.netgrif.application.engine.objects.auth.domain.AbstractUser;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNet;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRolePermission;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.objects.workflow.domain.Case;
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowAuthorizationService;
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class WorkflowAuthorizationService extends AbstractAuthorizationService implements IWorkflowAuthorizationService {

    @Autowired
    private IWorkflowService workflowService;

    @Autowired
    private IPetriNetService petriNetService;

    @Override
    public boolean canCallDelete(AbstractUser user, String caseId) {
        // TODO: impersonation user.getSelfOrImpersonated().isAdmin()
        if (user.isAdmin()) {
            return true;
        }

        // only static fields (permissions, actors, petri net) are needed - no data set entries are loaded
        Case requestedCase = workflowService.findOneProjected(caseId, List.of());
        // TODO: impersonation user.getSelfOrImpersonated()
        Boolean userPerm = userHasUserListPermission(user, requestedCase, ProcessRolePermission.DELETE);
        if (userPerm != null) {
            return userPerm;
        }

        // TODO: impersonation user.getSelfOrImpersonated()
        Boolean rolePerm = userHasAtLeastOneRolePermission(user, requestedCase.getPetriNet(), ProcessRolePermission.DELETE);
        return rolePerm != null && rolePerm;
    }

    @Override
    public boolean canCallCreate(AbstractUser user, String netId) {
        // TODO: impersonation
        if (user.isAdmin()) {
            return true;
        }

        PetriNet net = petriNetService.getPetriNet(netId);
        // TODO: impersonation
        Boolean rolePerm = userHasAtLeastOneRolePermission(user, net, ProcessRolePermission.CREATE);
        return rolePerm != null && rolePerm;
    }


    @Override
    public Boolean userHasAtLeastOneRolePermission(AbstractUser user, PetriNet net, ProcessRolePermission... permissions) {
        Map<String, Boolean> aggregatePermissions = getAggregatePermissions(user, net.getPermissions());

        for (ProcessRolePermission permission : permissions) {
            if (hasRestrictedPermission(aggregatePermissions.get(permission.toString()))) {
                return false;
            }
        }

        return checkPermissions(aggregatePermissions, Arrays.stream(permissions).map(ProcessRolePermission::toString).toList());
    }

    @Override
    public Boolean userHasUserListPermission(AbstractUser user, Case useCase, ProcessRolePermission... permissions) {
        if (useCase.getActorRefs() == null || useCase.getActorRefs().isEmpty()) {
            return null;
        }

        Map<String, Boolean> userPermissions = findUserPermissions(useCase, user);
        if (userPermissions == null) {
            return null;
        }

        for (ProcessRolePermission permission : permissions) {
            Boolean perm = userPermissions.get(permission.toString());
            if (hasRestrictedPermission(perm)) {
                return false;
            }
        }
        return checkPermissions(userPermissions, Arrays.stream(permissions).map(ProcessRolePermission::toString).toList());
    }

    private Map<String, Boolean> findUserPermissions(Case useCase, AbstractUser user) {
        return findUserPermissions(useCase.getActors(), user);
    }
}
