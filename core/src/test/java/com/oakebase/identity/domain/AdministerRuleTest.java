package com.oakebase.identity.domain;

import com.oakebase.identity.internal.domain.AccountPrivileges;
import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Grant;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R5 (administer only what you dominate) and R6 (super admins are invisible), decided on their own - no Spring, no database
 * (core plan 38 promised these units; the audit found none). {@code heldAt} stands for "which permission codes the actor holds
 * at this scope", scope inheritance included, which {@code AuthorizationService.permissionCodesAt} answers in the application.
 */
@DisplayName("R5 / R6: whom may an administrator touch")
class AdministerRuleTest {

    private static final ScopeRef ORG = ScopeRef.organization(UUID.fromString("01900000-0000-7000-8000-0000000000a1"));
    private static final ScopeRef SHOP = ScopeRef.location(UUID.fromString("01900000-0000-7000-8000-0000000000b1"));

    private static CurrentUser actor(boolean superAdmin) {
        return new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF, "Actor", superAdmin, Set.of());
    }

    /** The actor holds exactly these codes at these scopes, and nothing anywhere else. */
    private static Function<ScopeRef, Set<String>> holds(Map<ScopeRef, Set<String>> held) {
        return scope -> held.getOrDefault(scope, Set.of());
    }

    private static AccountPrivileges target(boolean superAdmin, Grant... grants) {
        return new AccountPrivileges(superAdmin, Set.of(grants));
    }

    @Test
    @DisplayName("a super admin dominates everyone, other super admins included")
    void superAdminDominatesEveryone() {
        assertThat(PrivilegeRules.mayAdminister(actor(true), target(true), holds(Map.of()))).isTrue();
        assertThat(PrivilegeRules.mayAdminister(actor(true), target(false, new Grant("X.Y", ORG)), holds(Map.of()))).isTrue();
    }

    @Test
    @DisplayName("nobody else dominates a super admin, whatever they hold")
    void nobodyDominatesASuperAdmin() {
        Function<ScopeRef, Set<String>> everything = scope -> Set.of("A.B", "X.Y");
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(true), everything)).isFalse();
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(true, new Grant("A.B", ORG)), everything)).isFalse();
    }

    @Test
    @DisplayName("an account holding nothing can be administered by anyone")
    void accountHoldingNothing() {
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(false), holds(Map.of()))).isTrue();
    }

    @Test
    @DisplayName("the actor must hold EVERY grant of the target, each at its own scope")
    void everyGrantMustBeHeld() {
        Function<ScopeRef, Set<String>> held = holds(Map.of(ORG, Set.of("A.B", "C.D")));

        assertThat(PrivilegeRules.mayAdminister(actor(false), target(false, new Grant("A.B", ORG), new Grant("C.D", ORG)), held)).isTrue();
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(false, new Grant("A.B", ORG), new Grant("E.F", ORG)), held))
                .as("one grant missing is enough to refuse").isFalse();
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(false, new Grant("A.B", SHOP)), held))
                .as("held at the organization, asked at the shop: the caller's function decides (nothing held there here)").isFalse();
    }

    @Test
    @DisplayName("equal peers dominate each other (the accepted, audited residual)")
    void equalPeers() {
        Function<ScopeRef, Set<String>> held = holds(Map.of(ORG, Set.of("A.B")));
        assertThat(PrivilegeRules.mayAdminister(actor(false), target(false, new Grant("A.B", ORG)), held)).isTrue();
    }

    @Test
    @DisplayName("R6: only a super admin may know that a super admin exists")
    void discovery() {
        assertThat(PrivilegeRules.mayDiscover(actor(false), target(true))).isFalse();
        assertThat(PrivilegeRules.mayDiscover(actor(false), target(false))).isTrue();
        assertThat(PrivilegeRules.mayDiscover(actor(true), target(true))).isTrue();
    }
}
