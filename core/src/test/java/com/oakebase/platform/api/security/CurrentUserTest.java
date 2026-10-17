package com.oakebase.platform.api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link CurrentUser#holds} is the authorization decision. Every test here is an attempt to make
 * it answer <em>true</em> when the answer should be <em>no</em>.
 *
 * <p>It is a pure function on purpose — the caller resolves the scope hierarchy and passes the
 * result in — which is what lets the decision be tested exhaustively with no Spring, no database
 * and no HTTP.
 */
@DisplayName("CurrentUser")
class CurrentUserTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID STORE = UUID.randomUUID();
    private static final UUID STOCK_LOCATION = UUID.randomUUID();

    /** Test-only permissions. Real ones live in the modules that declare them. */
    private enum TestPermission implements Permission {
        ADJUST("INVENTORY.ADJUST"),
        READ("INVENTORY.READ"),
        POST("ACCOUNTING.POST");

        private final String code;

        TestPermission(String code) {
            this.code = code;
        }

        @Override public String code()        { return code; }
        @Override public String description() { return "test permission"; }
    }

    private static CurrentUser userWith(Grant... grants) {
        return new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF, "Test User",
                false, Set.of(grants));
    }

    @Nested
    @DisplayName("allows")
    class Allows {

        @Test
        @DisplayName("an exact scope match, with no ancestors needed")
        void exactScope() {
            // A location-scoped grant on a location target. The hierarchy is irrelevant here,
            // which is why an empty ancestor set must still allow it.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), Set.of()))
                    .isTrue();
        }

        @Test
        @DisplayName("a grant at a containing scope")
        void ancestorScope() {
            // Granted at the organization; acting on a location. The caller has already resolved
            // the location's ancestors and passed both in.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.organization(ORG)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION),
                    Set.of(ScopeRef.organization(ORG)))).isTrue();
        }

        @Test
        @DisplayName("when any one of several grants matches")
        void oneOfSeveral() {
            CurrentUser user = userWith(
                    Grant.of(TestPermission.READ, ScopeRef.location(STORE)),
                    Grant.of(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION)),
                    Grant.of(TestPermission.POST, ScopeRef.organization(ORG)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), Set.of()))
                    .isTrue();
        }
    }

    @Nested
    @DisplayName("denies")
    class Denies {

        @Test
        @DisplayName("the right scope with the wrong permission")
        void wrongPermission() {
            CurrentUser user = userWith(Grant.of(TestPermission.READ, ScopeRef.location(STOCK_LOCATION)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("the right permission in the wrong scope")
        void wrongScope() {
            // The cross-location leak this whole design exists to prevent.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.location(STORE)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(UUID.randomUUID()), Set.of())).isFalse();
        }

        @Test
        @DisplayName("the same id under a different scope type")
        void scopeTypeIsPartOfIdentity() {
            // ORG_UNIT:x must never satisfy LOCATION:x. UUIDs make a collision improbable, but the
            // type belongs to the scope's identity - not to a comment.
            UUID shared = UUID.randomUUID();
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.orgUnit(shared)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(shared), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("a narrower grant against a wider target")
        void doesNotCascadeUpward() {
            // Location scope does not confer organization scope. Cascade runs downward only.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.organization(ORG), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("a wider grant when the hierarchy resolved nothing")
        void unresolvedAncestorsDeny() {
            // ScopeHierarchy returns no ancestors for a deleted or unknown target. A grant held at
            // the organization then has no path to the location, and must not reach it.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.organization(ORG)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("null ancestors behave as none, never as a wildcard")
        void nullAncestorsDeny() {
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.organization(ORG)));

            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), null))
                    .isFalse();
        }

        @Test
        @DisplayName("requires a target — a caller cannot omit the thing being acted on")
        void targetIsRequired() {
            // The reason target and ancestors are separate parameters. With one combined set, a
            // caller passing only hierarchy.ancestorsOf(target) would silently deny every exact
            // grant, and nothing would say so.
            CurrentUser user = userWith(Grant.of(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION)));

            assertThatThrownBy(() -> user.holds(TestPermission.ADJUST, null, Set.of()))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("a user with no grants at all")
        void noGrants() {
            assertThat(userWith().holds(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("a super administrator — the bypass is not decided here")
        void superAdminIsNotShortCircuited() {
            // Deliberate. The bypass belongs to AuthorizationService, where it is also audited.
            // A value object answering "yes to everything" would be a bypass hidden in a record.
            CurrentUser owner = new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF,
                    "Owner", true, Set.of());

            assertThat(owner.holds(TestPermission.ADJUST, ScopeRef.organization(ORG), Set.of()))
                    .isFalse();
            assertThat(owner.superAdmin()).isTrue();
        }
    }

    @Nested
    @DisplayName("construction")
    class Construction {

        @Test
        @DisplayName("rejects a null permission rather than treating it as a wildcard")
        void nullPermissionThrows() {
            assertThatThrownBy(() -> userWith().holds(null, ScopeRef.organization(ORG), Set.of()))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("requires an identity and a display name")
        void requiredFields() {
            assertThatThrownBy(() -> new CurrentUser(null, PrincipalType.STAFF, "n", false, Set.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new CurrentUser(UUID.randomUUID(), null, "n", false, Set.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF, "  ",
                    false, Set.of())).hasMessageContaining("displayName");
        }

        @Test
        @DisplayName("treats null grants as none, never as unrestricted")
        void nullGrantsMeansNone() {
            CurrentUser user = new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF,
                    "Test", false, null);

            assertThat(user.grants()).isEmpty();
            assertThat(user.holds(TestPermission.ADJUST, ScopeRef.organization(ORG), Set.of()))
                    .isFalse();
        }

        @Test
        @DisplayName("the grant set cannot be mutated after construction")
        void grantsAreImmutable() {
            CurrentUser user = userWith(Grant.of(TestPermission.READ, ScopeRef.location(STORE)));

            assertThatThrownBy(() -> user.grants()
                    .add(Grant.of(TestPermission.POST, ScopeRef.organization(ORG))))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Nested
    @DisplayName("scopesHolding - the input a list gives LocationReachQuery")
    class ScopesHolding {

        private final UUID unit = UUID.randomUUID();
        private final UUID location = UUID.randomUUID();

        @Test
        @DisplayName("returns the scope of every grant of any of the permissions, and no other")
        void anyOfThePermissions() {
            CurrentUser user = userWith(
                    Grant.of(TestPermission.READ, ScopeRef.orgUnit(unit)),
                    Grant.of(TestPermission.ADJUST, ScopeRef.location(location)),
                    Grant.of(TestPermission.POST, ScopeRef.organization(ORG)));

            assertThat(user.scopesHolding(java.util.List.of(TestPermission.READ, TestPermission.ADJUST)))
                    .containsExactlyInAnyOrder(ScopeRef.orgUnit(unit), ScopeRef.location(location));
        }

        @Test
        @DisplayName("is empty when the caller holds none of them")
        void none() {
            CurrentUser user = userWith(Grant.of(TestPermission.POST, ScopeRef.organization(ORG)));

            assertThat(user.scopesHolding(java.util.List.of(TestPermission.READ))).isEmpty();
        }

        @Test
        @DisplayName("a scope held through two of the permissions appears once")
        void deduplicated() {
            CurrentUser user = userWith(
                    Grant.of(TestPermission.READ, ScopeRef.orgUnit(unit)),
                    Grant.of(TestPermission.ADJUST, ScopeRef.orgUnit(unit)));

            assertThat(user.scopesHolding(java.util.List.of(TestPermission.READ, TestPermission.ADJUST)))
                    .containsExactly(ScopeRef.orgUnit(unit));
        }
    }

    @Nested
    @DisplayName("scopesOfAnyGrant - where the caller acts, whatever the permission (plan 29)")
    class ScopesOfAnyGrant {

        private final UUID unit = UUID.randomUUID();
        private final UUID location = UUID.randomUUID();

        @Test
        @DisplayName("is the scope of every grant, each once, whatever its permission")
        void everyScopeOnce() {
            CurrentUser user = userWith(
                    Grant.of(TestPermission.READ, ScopeRef.orgUnit(unit)),
                    Grant.of(TestPermission.ADJUST, ScopeRef.orgUnit(unit)),
                    Grant.of(TestPermission.POST, ScopeRef.location(location)),
                    Grant.of(TestPermission.POST, ScopeRef.organization(ORG)));

            assertThat(user.scopesOfAnyGrant()).containsExactlyInAnyOrder(
                    ScopeRef.orgUnit(unit), ScopeRef.location(location), ScopeRef.organization(ORG));
        }

        @Test
        @DisplayName("is empty for a caller with no grants - a super admin's bypass is the caller's to apply, not this method's")
        void none() {
            assertThat(userWith().scopesOfAnyGrant()).isEmpty();
            CurrentUser superAdmin = new CurrentUser(UUID.randomUUID(), PrincipalType.STAFF, "Admin", true, Set.of());
            assertThat(superAdmin.scopesOfAnyGrant()).isEmpty();
        }
    }

    @Nested
    @DisplayName("reporting")
    class Reporting {

        @Test
        @DisplayName("permissionCodes lists each code once, for the UI")
        void permissionCodes() {
            CurrentUser user = userWith(
                    Grant.of(TestPermission.READ, ScopeRef.location(STORE)),
                    Grant.of(TestPermission.READ, ScopeRef.location(STOCK_LOCATION)),
                    Grant.of(TestPermission.ADJUST, ScopeRef.location(STOCK_LOCATION)));

            assertThat(user.permissionCodes())
                    .containsExactlyInAnyOrder("INVENTORY.READ", "INVENTORY.ADJUST");
        }

        @Test
        @DisplayName("toString does not dump the grant set")
        void toStringIsSummary() {
            // Grants belong in an audit entry, not in every log line that mentions a user.
            CurrentUser user = userWith(Grant.of(TestPermission.POST, ScopeRef.organization(ORG)));

            assertThat(user.toString()).contains("STAFF").contains("grants=1")
                    .doesNotContain("ACCOUNTING.POST");
        }
    }
}
