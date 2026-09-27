package com.oakebase.organization;

import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The cascade rule, against a real database.
 *
 * <p>This decides how far a grant reaches. Getting it wrong in either direction is a real failure:
 * too narrow and a manager cannot do their job, too wide and a branch manager quietly controls the
 * central warehouse. The unhappy paths matter as much as the happy one — every one of them must
 * narrow access, never widen it.
 *
 * <p>Seeded with raw SQL, so a bug in a service cannot make this pass by agreeing with it.
 */
@DisplayName("scope hierarchy")
class ScopeHierarchyIT extends AbstractIntegrationTest {

    @Autowired
    private ScopeHierarchy hierarchy;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID otherOrganization;
    private UUID branch;
    private UUID warehouse;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Acme') RETURNING id
                """, UUID.class, unique("O"));

        otherOrganization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other') RETURNING id
                """, UUID.class, unique("X"));

        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, 'Dhaka') RETURNING id
                """, UUID.class, organization, unique("B"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Central DC') RETURNING id
                """, UUID.class, organization, unique("W"));
    }

    @Test
    @DisplayName("handles the three structural scopes and nothing else")
    void handles() {
        assertThat(hierarchy.handles())
                .containsExactlyInAnyOrder(ScopeType.ORGANIZATION, ScopeType.BRANCH,
                        ScopeType.WAREHOUSE);
    }

    @Test
    @DisplayName("an organization is contained by nothing — it is the outermost scope")
    void organizationHasNoAncestors() {
        assertThat(hierarchy.ancestorsOf(ScopeRef.organization(organization))).isEmpty();
    }

    @Test
    @DisplayName("a branch is contained by its organization")
    void branchAncestors() {
        assertThat(hierarchy.ancestorsOf(ScopeRef.branch(branch)))
                .containsExactly(ScopeRef.organization(organization));
    }

    @Test
    @DisplayName("a warehouse is contained by its organization, not by any branch")
    void warehouseAncestors() {
        // The central DC belongs to the company, not to the branch that happens to draw from it.
        assertThat(hierarchy.ancestorsOf(ScopeRef.warehouse(warehouse)))
                .containsExactly(ScopeRef.organization(organization))
                .noneMatch(scope -> scope.isOfType(ScopeType.BRANCH));
    }

    @Test
    @DisplayName("a branch grant does not reach a warehouse — they are siblings")
    void branchDoesNotContainWarehouse() {
        // The behavioural consequence of the model: a branch manager holding BRANCH scope has no
        // path to the central warehouse, because the warehouse's ancestors never mention a branch.
        assertThat(hierarchy.ancestorsOf(ScopeRef.warehouse(warehouse)))
                .doesNotContain(ScopeRef.branch(branch));
    }

    @Test
    @DisplayName("the ancestor is the owning organization, never merely some organization")
    void ancestorIsTheOwner() {
        assertThat(hierarchy.ancestorsOf(ScopeRef.branch(branch)))
                .doesNotContain(ScopeRef.organization(otherOrganization));
    }

    @Test
    @DisplayName("an unknown id resolves to nothing, so only an exact grant could match it")
    void unknownScopeDenies() {
        // Indistinguishable from a caller guessing an id, and treated the same way.
        assertThat(hierarchy.ancestorsOf(ScopeRef.branch(UUID.randomUUID()))).isEmpty();
        assertThat(hierarchy.ancestorsOf(ScopeRef.warehouse(UUID.randomUUID()))).isEmpty();
        assertThat(hierarchy.ancestorsOf(ScopeRef.organization(UUID.randomUUID()))).isEmpty();
    }

    @Test
    @DisplayName("a null scope resolves to nothing rather than throwing")
    void nullScopeDenies() {
        // Reached on the authorization path. A 500 here would turn a denial into an outage.
        assertThat(hierarchy.ancestorsOf(null)).isEmpty();
    }

    @Test
    @DisplayName("an archived branch still resolves — archiving is not deletion")
    void archivedStillResolves() {
        // Otherwise archiving a branch would silently strip access to its historical documents,
        // which still have to be readable.
        jdbc.update("UPDATE organization.branch SET status = 'ARCHIVED' WHERE id = ?", branch);

        assertThat(hierarchy.ancestorsOf(ScopeRef.branch(branch)))
                .containsExactly(ScopeRef.organization(organization));
    }
}
