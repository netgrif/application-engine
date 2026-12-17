package com.netgrif.application.engine.workflow.service;

import com.netgrif.application.engine.objects.auth.domain.Authority;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole;
import org.bson.types.ObjectId;

import java.util.HashMap;
import java.util.Map;

/**
 * Plain-object fixtures shared by the authorization service unit tests. No Spring context is needed.
 */
final class AuthorizationTestSupport {

    private AuthorizationTestSupport() {
    }

    static class TestAuthority extends Authority {

        private final ObjectId id = new ObjectId();

        TestAuthority(String name) {
            super(name);
        }

        @Override
        public ObjectId get_id() {
            return id;
        }

        @Override
        public String getStringId() {
            return id.toString();
        }
    }

    static class TestLoggedUser extends LoggedUser {

        TestLoggedUser() {
            super();
            setId(new ObjectId());
        }

        @Override
        public String getPassword() {
            return null;
        }

        @Override
        public void setPassword(String password) {
        }
    }

    static LoggedUser user() {
        return new TestLoggedUser();
    }

    static LoggedUser admin() {
        LoggedUser admin = new TestLoggedUser();
        admin.addAuthority(new TestAuthority(Authority.admin));
        return admin;
    }

    static LoggedUser anonymousUser() {
        LoggedUser anonymous = new TestLoggedUser();
        anonymous.addAuthority(new TestAuthority(Authority.anonymous));
        return anonymous;
    }

    static ProcessRole role() {
        return new com.netgrif.application.engine.adapter.spring.petrinet.domain.roles.ProcessRole();
    }

    /**
     * Creates a new role and assigns it to the given user.
     */
    static ProcessRole roleOf(LoggedUser user) {
        ProcessRole role = role();
        user.addProcessRole(role);
        return role;
    }

    static Map<String, Boolean> perms(Object... keyValues) {
        Map<String, Boolean> result = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            result.put((String) keyValues[i], (Boolean) keyValues[i + 1]);
        }
        return result;
    }
}
