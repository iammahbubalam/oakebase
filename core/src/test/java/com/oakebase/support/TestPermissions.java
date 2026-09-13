package com.oakebase.support;

import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.PermissionCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/**
 * A stand-in for a second module's permissions.
 *
 * <p>Needed because {@code identity} is currently the only module that declares any, so every
 * permission code in the system begins {@code IDENTITY.} — and rule R4 reserves those for a super
 * admin. That makes R2, the subset rule, impossible to exercise: every attempt to test it trips R4
 * first. These codes represent the ordinary business permissions that {@code catalog},
 * {@code inventory} and the rest will declare, and R2 is the rule that will govern them.
 *
 * <p>Registering a {@code PermissionCatalog} bean is also the whole cost of adding a module's
 * permissions — one enum and one bean — so this doubles as proof that the claim is true.
 *
 * <p>Lives in test sources, so it reaches no production build. {@code PermissionCatalogTest} scans
 * production classes only and does not see these.
 */
@Component
public class TestPermissions implements PermissionCatalog {

    @Override
    public Collection<? extends Permission> permissions() {
        return List.of(Code.values());
    }

    /** Deliberately not {@code IDENTITY.*} — that is the entire point. */
    public enum Code implements Permission {

        ALPHA("TESTING.ALPHA", "An ordinary business permission, used to exercise the subset rule."),
        BETA("TESTING.BETA", "A second ordinary permission, so a role can hold one and not another."),
        GAMMA("TESTING.GAMMA", "A third, for the permission an actor deliberately does not hold.");

        private final String code;
        private final String description;

        Code(String code, String description) {
            this.code = code;
            this.description = description;
        }

        @Override
        public String code() {
            return code;
        }

        @Override
        public String module() {
            return "TESTING";
        }

        @Override
        public String description() {
            return description;
        }
    }
}
