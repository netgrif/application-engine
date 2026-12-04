package com.netgrif.application.engine.workflow.web.responsebodies;

import com.netgrif.application.engine.objects.auth.domain.ActorRef;
import lombok.Data;

@Data
public class ActorRefDto {

    private String id;

    private String realmId;

    private String identifier;

    private String displayName;

    public ActorRefDto() {}

    public ActorRefDto(ActorRef actorRef) {
        this();
        this.id = actorRef.getId();
        this.realmId = actorRef.getRealmId();
        this.identifier = actorRef.getIdentifier();
        this.displayName = actorRef.getDisplayName();
    }

    public String getUsername() {
        return identifier;
    }

    public String getFullName() {
        return displayName;
    }
}
