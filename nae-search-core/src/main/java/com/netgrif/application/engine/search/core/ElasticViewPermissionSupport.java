package com.netgrif.application.engine.search.core;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.*;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

public abstract class ElasticViewPermissionSupport {
    protected void buildViewPermissionQuery(BoolQuery.Builder query, LoggedUser user) {
        BoolQuery.Builder viewPermsExists = new BoolQuery.Builder()
                .should(should -> should.exists(ExistsQuery.of(builder -> builder.field("viewRoles"))))
                .should(should -> should.exists(ExistsQuery.of(builder -> builder.field("viewActorRefs"))));
        BoolQuery viewPermNotExists = new BoolQuery.Builder().mustNot(mustNot -> mustNot.bool(viewPermsExists.build())).build();
        BoolQuery positiveViewRole = buildPositiveViewRoleQuery(viewPermNotExists, user);
        BoolQuery negativeViewRole = buildNegativeViewRoleQuery(user);
        BoolQuery positiveRoleSetMinusNegativeRole = setMinus(positiveViewRole, negativeViewRole);
        BoolQuery positiveViewActor = buildPositiveViewActor(viewPermNotExists, user);
        BoolQuery roleSetMinusPositiveActorList = union(positiveRoleSetMinusNegativeRole, positiveViewActor);
        BoolQuery negativeViewActor = buildNegativeViewActor(user);
        BoolQuery permissionQuery = setMinus(roleSetMinusPositiveActorList, negativeViewActor);
        query.filter(permissionQuery._toQuery());
    }

    private BoolQuery buildPositiveViewRoleQuery(BoolQuery viewPermNotExists, LoggedUser user) {
        TermsQueryField roleIds = roleIds(user);
        BoolQuery positiveViewRoleQuery = new BoolQuery.Builder().should(QueryBuilders.terms(term -> term.field("viewRoles").terms(roleIds))).build();
        return new BoolQuery.Builder().should(viewPermNotExists._toQuery()).should(positiveViewRoleQuery._toQuery()).build();
    }

    private BoolQuery buildNegativeViewRoleQuery(LoggedUser user) {
        TermsQueryField roleIds = roleIds(user);
        BoolQuery negativeViewRoleQuery = new BoolQuery.Builder().should(QueryBuilders.terms(term -> term.field("negativeViewRoles").terms(roleIds))).build();
        return new BoolQuery.Builder().mustNot(negativeViewRoleQuery._toQuery()).build();
    }

    private TermsQueryField roleIds(LoggedUser user) {
        return new TermsQueryField.Builder().value(user.getProcessRoles().stream().map(ProcessRole::getStringId).map(FieldValue::of).collect(Collectors.toList())).build();
    }

    private BoolQuery buildPositiveViewActor(BoolQuery viewPermNotExists, LoggedUser user) {
        TermsQueryField actorIds = buildTermsQueryFieldOfUser(user);
        return new BoolQuery.Builder().should(viewPermNotExists._toQuery()).filter(QueryBuilders.terms(term -> term.field("viewActors").terms(actorIds))).build();
    }

    private BoolQuery buildNegativeViewActor(LoggedUser user) {
        TermsQueryField actorIds = buildTermsQueryFieldOfUser(user);
        return new BoolQuery.Builder().mustNot(QueryBuilders.terms(term -> term.field("negativeViewActors").terms(actorIds))).build();
    }

    private TermsQueryField buildTermsQueryFieldOfUser(LoggedUser user) {
        Set<String> actorIds = user.getGroupIds() == null ? new HashSet<>() : new HashSet<>(user.getGroupIds());
        actorIds.add(user.getStringId());
        return new TermsQueryField.Builder().value(actorIds.stream().map(FieldValue::of).toList()).build();
    }

    private BoolQuery setMinus(BoolQuery positive, BoolQuery negative) {
        return new BoolQuery.Builder().must(positive._toQuery()).must(negative._toQuery()).build();
    }

    private BoolQuery union(BoolQuery a, BoolQuery b) {
        return new BoolQuery.Builder().should(a._toQuery()).should(b._toQuery()).minimumShouldMatch("1").build();
    }
}
