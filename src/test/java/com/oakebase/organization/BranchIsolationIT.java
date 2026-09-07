package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <strong>Test 6 of the nine mandatory tests.</strong> A user scoped to branch A cannot read or
 * mutate branch B by supplying its id directly.
 *
 * <p>This is the specific hazard of a multi-branch system, and the one a permission check alone
 * does not catch: the caller genuinely holds {@code BRANCH_READ}, so any check that asks only
 * "do they hold this permission" lets them through. The scope is what refuses them.
 *
 * <p><strong>404, never 403.</strong> A 403 answers "that exists and you may not have it", which
 * tells a branch manager exactly which of their competitors' branch ids are real. The response for
 * a branch outside your scope is indistinguishable from one for a branch that was never created.
 */
@DisplayName("branch isolation")
@AutoConfigureMockMvc
class BranchIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID branchA;
    private UUID branchB;
    private UUID warehouseB;

    /** Holds BRANCH_READ and BRANCH_MANAGE, but only at branch A. */
    private String managerOfA;

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Test Org')
                RETURNING id
                """, UUID.class, "O" + (System.nanoTime() % 100000000L));

        branchA = branch("A");
        branchB = branch("B");
        warehouseB = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Warehouse B') RETURNING id
                """, UUID.class, organization, "W" + (System.nanoTime() % 100000000L));

        UUID account = TestIdentities.account(jdbc, "manager");
        UUID role = TestIdentities.role(jdbc, "BM", "Branch Manager",
                OrganizationPermission.BRANCH_READ.code(),
                OrganizationPermission.BRANCH_MANAGE.code(),
                OrganizationPermission.WAREHOUSE_READ.code());
        TestIdentities.assign(jdbc, account, role, "BRANCH", branchA);

        managerOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private UUID branch(String label) {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, organization, label + (System.nanoTime() % 100000000L),
                "Branch " + label);
    }

    private ResultActions asManager(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, managerOfA));
    }

    // ---------------------------------------------------------------- the test

    @Test
    @DisplayName("can read their own branch")
    void readsOwnBranch() throws Exception {
        // The control. Without it, every assertion below would pass for a user who simply has no
        // access at all, and the test would prove nothing about scope.
        asManager(get("/api/v1/branches/" + branchA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(branchA.toString()));
    }

    @Test
    @DisplayName("reading another branch by direct id is 404, not 403")
    void cannotReadAnotherBranch() throws Exception {
        asManager(get("/api/v1/branches/" + branchB))
                .andExpect(status().isNotFound());
    }

    /**
     * <strong>Regression test, added 2026-09-06.</strong> Before the fix, {@code requireRead}
     * denied through {@code AuthorizationService.has(...)} (so an out-of-scope caller gets 404, not
     * 403 — the rule this whole class exists to prove) without ever calling {@code require(...)},
     * the only method that writes {@code SECURITY.PERMISSION_DENIED}. Measured by the
     * definition-of-done audit at zero rows before and after a real out-of-scope attempt — the
     * exact attack this module exists to catch left no trace. This asserts the trace now exists.
     */
    @Test
    @DisplayName("an out-of-scope read attempt is written to the audit log")
    void outOfScopeReadIsAudited() throws Exception {
        Integer before = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'
                """, Integer.class);

        asManager(get("/api/v1/branches/" + branchB)).andExpect(status().isNotFound());

        Integer after = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'
                """, Integer.class);

        assertThat(after).as("the denial must leave a trace, even though the response is a 404")
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("a branch outside scope is indistinguishable from one that does not exist")
    void outOfScopeLooksLikeAbsent() throws Exception {
        // The property that makes 404 worth the inconvenience: identical status *and* identical
        // error code. If they differed, the pair of responses would still reveal which ids are real.
        String outOfScope = asManager(get("/api/v1/branches/" + branchB))
                .andReturn().getResponse().getContentAsString();
        String neverExisted = asManager(get("/api/v1/branches/" + UUID.randomUUID()))
                .andReturn().getResponse().getContentAsString();

        assertThat(code(outOfScope)).isEqualTo(code(neverExisted));
    }

    @Test
    @DisplayName("updating another branch by direct id is 404, not 403")
    void cannotUpdateAnotherBranch() throws Exception {
        asManager(put("/api/v1/branches/" + branchB)
                .header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Renamed By Someone Else"}
                        """))
                .andExpect(status().isNotFound());

        String name = jdbc.queryForObject(
                "SELECT name FROM organization.branch WHERE id = ?", String.class, branchB);
        assertThat(name).as("and nothing was written").isEqualTo("Branch B");
    }

    @Test
    @DisplayName("archiving another branch by direct id is 404, not 403")
    void cannotArchiveAnotherBranch() throws Exception {
        asManager(post("/api/v1/branches/" + branchB + "/archive"))
                .andExpect(status().isNotFound());

        String status = jdbc.queryForObject(
                "SELECT status FROM organization.branch WHERE id = ?", String.class, branchB);
        assertThat(status).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("branch scope does not reach a warehouse — they are siblings")
    void branchScopeDoesNotReachWarehouses() throws Exception {
        // Branch and warehouse both hang off the organization; neither contains the other.
        // Assuming otherwise would hand every branch manager the whole company's stock.
        asManager(get("/api/v1/warehouses/" + warehouseB))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("listing the organization returns only the branch actually held, not a 403 or everything")
    void listShowsOnlyTheBranchHeld() throws Exception {
        // A list endpoint is the other way scope leaks: refusing direct reads while letting the
        // list return everything would make the direct-read rule pointless. But a blanket refusal
        // over-corrected the same bug from the other side — BranchService.listFor used to demand
        // BRANCH_READ at the *organization*, so a manager holding it only at their own branch (the
        // ordinary case, and the one this whole class exists to test) got a flat 403 trying to list
        // the one branch they actually have. The endpoint should filter, the way the direct-read
        // endpoints already refuse per row; it should not be unusable for the caller with the most
        // legitimate reason to call it.
        String body = asManager(get("/api/v1/organizations/" + organization + "/branches"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids)
                .as("branch A, held, must be there; branch B, not held, must not")
                .containsExactly(branchA.toString());
    }

    @Test
    @DisplayName("creating a branch in the organization is refused")
    void cannotCreateInTheOrganization() throws Exception {
        // BRANCH_MANAGE at one branch is not authority over the organization that contains it —
        // grants do not cascade upward.
        asManager(post("/api/v1/branches")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","code":"NEW1","name":"New Branch"}
                        """.formatted(organization)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401, not 404")
    void unauthenticatedIsUnauthorized() throws Exception {
        // 404 is for "you may not know". 401 is for "say who you are first" — conflating them
        // would leave a client unable to tell that it simply needs to sign in.
        mvc.perform(get("/api/v1/branches/" + branchA))
                .andExpect(status().isUnauthorized());
    }

    private static String code(String body) {
        return body == null || body.isBlank() ? "" : com.jayway.jsonpath.JsonPath.read(body, "$.code");
    }
}
