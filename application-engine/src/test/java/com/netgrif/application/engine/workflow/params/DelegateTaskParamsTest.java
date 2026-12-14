package com.netgrif.application.engine.workflow.params;

import com.netgrif.application.engine.objects.auth.domain.AbstractUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DelegateTaskParamsTest {

    @Test
    void builderCopiesIdAndRealmIdFromNewAssigneeAndDelegator() {
        AbstractUser newAssignee = mock(AbstractUser.class);
        when(newAssignee.getStringId()).thenReturn("assigneeId");
        when(newAssignee.getRealmId()).thenReturn("assigneeRealm");
        AbstractUser delegator = mock(AbstractUser.class);
        when(delegator.getStringId()).thenReturn("delegatorId");
        when(delegator.getRealmId()).thenReturn("delegatorRealm");

        DelegateTaskParams params = DelegateTaskParams.with()
                .newAssignee(newAssignee)
                .delegator(delegator)
                .build();

        assertEquals("assigneeId", params.getNewAssigneeId());
        assertEquals("assigneeRealm", params.getNewAssigneeRealmId());
        assertEquals("delegatorId", params.getDelegatorId());
        assertEquals("delegatorRealm", params.getDelegatorRealmId());
    }

    @Test
    void builderKeepsExplicitIdsWithoutRealm() {
        DelegateTaskParams params = DelegateTaskParams.with()
                .newAssigneeId("assigneeId")
                .newAssigneeRealmId("otherRealm")
                .build();

        assertEquals("assigneeId", params.getNewAssigneeId());
        assertEquals("otherRealm", params.getNewAssigneeRealmId());
        assertNull(params.getDelegatorRealmId());
    }
}
