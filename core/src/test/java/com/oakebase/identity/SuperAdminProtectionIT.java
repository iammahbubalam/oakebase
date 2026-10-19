package com.oakebase.identity;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * An organization administrator must not be able to touch the super admin (security audit of 2026-10-20).
 *
 * <p>The setup is the production shape: the super admin account lives <em>inside</em> an organization (the bootstrap creates it in
 * the first one) with the SUPER_ADMIN role granted at that organization's scope, and the organization's own administrator holds
 * every user, role and session permission at the organization scope - what the {@code ORG_ADMIN} role of the Acme Dairy organization
 * grants. Every test names the super admin as the target and expects a refusal (403 or 404) <strong>and</strong> an unchanged
 * database; the controls at the end prove the organization admin is otherwise able to administer (so a refusal is not an accident of
 * the fixture).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("an organization admin cannot touch the super admin")
class SuperAdminProtectionIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID organization;
    private UUID superAdmin;
    private UUID superAdminAssignment;
    private UUID staff;
    private UUID orgAdmin;
    private UUID orgAdminRole;
    private String orgAdminBearer;
    private String superAdminBearer;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "SAP");

        // The super admin: an account of the organization, SUPER_ADMIN granted at the organization (as BootstrapAdminService does).
        superAdmin = TestIdentities.account(jdbc, "root", organization);
        UUID superRole = TestIdentities.superAdminRole(jdbc);
        TestIdentities.assign(jdbc, superAdmin, superRole, "ORGANIZATION", organization);
        superAdminAssignment = jdbc.queryForObject(
                "SELECT id FROM identity.role_assignment WHERE account_id = ?", UUID.class, superAdmin);

        // The organization admin: every identity permission, at the organization.
        orgAdmin = TestIdentities.account(jdbc, "orgadmin", organization);
        orgAdminRole = TestIdentities.role(jdbc, "ORGADM", "Organization admin", organization,
                "IDENTITY.USER_READ", "IDENTITY.USER_MANAGE", "IDENTITY.ROLE_READ", "IDENTITY.ROLE_MANAGE",
                "IDENTITY.ROLE_ASSIGN", "IDENTITY.SESSION_REVOKE");
        TestIdentities.assign(jdbc, orgAdmin, orgAdminRole, "ORGANIZATION", organization);
        superAdminBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, superAdmin);
        orgAdminBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, orgAdmin);

        staff = TestIdentities.account(jdbc, "staff", organization);
    }

    // ---------------------------------------------------------------- the attacks

    @Test
    @DisplayName("cannot reset the super admin's password (that is taking the account over)")
    void cannotResetPassword() throws Exception {
        String before = passwordHash(superAdmin);

        MvcResult result = post("/api/v1/users/%s/password?organizationId=%s".formatted(superAdmin, organization),
                "{\"password\":\"Takeover-Passw0rd-93\"}");

        assertRefused(result);
        assertThat(passwordHash(superAdmin)).as("the super admin's password hash").isEqualTo(before);
    }

    @Test
    @DisplayName("cannot disable the super admin")
    void cannotDisable() throws Exception {
        MvcResult result = post("/api/v1/users/%s/disable?organizationId=%s".formatted(superAdmin, organization), null);

        assertRefused(result);
        assertThat(status(superAdmin)).as("the super admin's account status").isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("cannot end the super admin's sessions")
    void cannotRevokeSessions() throws Exception {
        MvcResult result = post("/api/v1/users/%s/revoke-sessions?organizationId=%s".formatted(superAdmin, organization), null);

        assertRefused(result);
    }

    @Test
    @DisplayName("cannot remove the super admin's SUPER_ADMIN role assignment")
    void cannotRevokeTheSuperAdminRole() throws Exception {
        MvcResult result = mvc.perform(delete("/api/v1/users/%s/roles/%s".formatted(superAdmin, superAdminAssignment))
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer)).andReturn();

        assertRefused(result);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.role_assignment WHERE id = ?", Integer.class,
                superAdminAssignment)).as("the SUPER_ADMIN assignment row").isEqualTo(1);
    }

    @Test
    @DisplayName("does not see the super admin in the organization's user list (design decision D2)")
    void superAdminIsNotListed() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/users?organizationId=" + organization + "&limit=100")
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer)).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("items").toString())
                .doesNotContain(superAdmin.toString());
    }

    @Test
    @DisplayName("a clerk who may manage users cannot take over a MORE privileged administrator (the same hole, not only for super admins)")
    void clerkCannotTakeOverAMorePrivilegedAdmin() throws Exception {
        UUID clerk = TestIdentities.account(jdbc, "clerk", organization);
        UUID clerkRole = TestIdentities.role(jdbc, "CLERK", "User clerk", organization,
                "IDENTITY.USER_READ", "IDENTITY.USER_MANAGE");
        TestIdentities.assign(jdbc, clerk, clerkRole, "ORGANIZATION", organization);
        String before = passwordHash(orgAdmin);

        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/v1/users/%s/password?organizationId=%s".formatted(orgAdmin, organization))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(PrincipalType.STAFF, clerk))
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Clerk-Takeover-Pw-58\"}");
        MvcResult result = mvc.perform(request).andReturn();

        assertRefused(result);
        assertThat(passwordHash(orgAdmin)).as("the more privileged admin's password hash").isEqualTo(before);
    }

    @Test
    @DisplayName("cannot re-enable a DISABLED super admin, nor reset its password (a disabled account must not be a back door)")
    void disabledSuperAdminStaysUntouchable() throws Exception {
        jdbc.update("UPDATE identity.account SET status = 'DISABLED' WHERE id = ?", superAdmin);
        String before = passwordHash(superAdmin);

        assertRefused(post("/api/v1/users/%s/enable?organizationId=%s".formatted(superAdmin, organization), null));
        assertRefused(post("/api/v1/users/%s/password?organizationId=%s".formatted(superAdmin, organization),
                "{\"password\":\"Takeover-Passw0rd-93\"}"));

        assertThat(status(superAdmin)).isEqualTo("DISABLED");
        assertThat(passwordHash(superAdmin)).isEqualTo(before);
    }

    @Test
    @DisplayName("sees the super admin neither by id, nor by its role list, nor as a target for a new role")
    void superAdminIsNotFoundDirectly() throws Exception {
        MvcResult byId = mvc.perform(get("/api/v1/users/%s?organizationId=%s".formatted(superAdmin, organization))
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer)).andReturn();
        MvcResult roles = mvc.perform(get("/api/v1/users/%s/roles?organizationId=%s".formatted(superAdmin, organization))
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer)).andReturn();
        MvcResult assign = post("/api/v1/users/%s/roles".formatted(superAdmin),
                "{\"roleId\":\"%s\",\"scopeType\":\"ORGANIZATION\",\"scopeId\":\"%s\"}".formatted(orgAdminRole, organization));

        for (MvcResult result : new MvcResult[]{byId, roles, assign}) {
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(404);
            assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").stringValue())
                    .as("the same code as an account that never existed")
                    .startsWith("IDENTITY.ACCOUNT_NOT_FOUND");
        }
    }

    @Test
    @DisplayName("the refusal is audited: an attack on the owner's account leaves a trail")
    void refusalIsAudited() throws Exception {
        Integer before = jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.ADMINISTER_REFUSED' "
                + "AND entity_id = ?", Integer.class, superAdmin);

        post("/api/v1/users/%s/disable?organizationId=%s".formatted(superAdmin, organization), null);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.ADMINISTER_REFUSED' "
                + "AND entity_id = ?", Integer.class, superAdmin)).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("the list tells each caller which accounts they may administer ('manageable')")
    void listCarriesTheManageableFlag() throws Exception {
        // A third administrator holding MORE than the organization admin (an accounting power it does not have).
        UUID bigRole = TestIdentities.role(jdbc, "BIGADM", "Bigger admin", organization,
                "IDENTITY.USER_READ", "IDENTITY.USER_MANAGE", "IDENTITY.ROLE_READ", "IDENTITY.ROLE_MANAGE",
                "IDENTITY.ROLE_ASSIGN", "IDENTITY.SESSION_REVOKE", "ACCOUNTING.POST");
        UUID bigger = TestIdentities.account(jdbc, "bigger", organization);
        TestIdentities.assign(jdbc, bigger, bigRole, "ORGANIZATION", organization);

        JsonNode asOrgAdmin = list(orgAdminBearer);
        assertThat(flagOf(asOrgAdmin, staff)).as("an ordinary staff account").isTrue();
        assertThat(flagOf(asOrgAdmin, orgAdmin)).as("oneself (equal power)").isTrue();
        assertThat(flagOf(asOrgAdmin, bigger)).as("an administrator who holds more").isFalse();

        JsonNode asSuperAdmin = list(superAdminBearer);
        assertThat(flagOf(asSuperAdmin, superAdmin)).as("a super admin sees itself, manageable").isTrue();
        assertThat(flagOf(asSuperAdmin, bigger)).isTrue();
        assertThat(asSuperAdmin.toString()).as("a super admin sees the super admin").contains(superAdmin.toString());
    }

    @Test
    @DisplayName("an administrator cannot reset the password of a MORE powerful (non-super) administrator, but may of an equal peer")
    void dominanceNotSeniority() throws Exception {
        UUID bigRole = TestIdentities.role(jdbc, "BIGADM", "Bigger admin", organization,
                "IDENTITY.USER_READ", "IDENTITY.USER_MANAGE", "ACCOUNTING.POST");
        UUID bigger = TestIdentities.account(jdbc, "bigger", organization);
        TestIdentities.assign(jdbc, bigger, bigRole, "ORGANIZATION", organization);
        UUID peer = TestIdentities.account(jdbc, "peer", organization);
        TestIdentities.assign(jdbc, peer, orgAdminRole, "ORGANIZATION", organization);
        String biggerBefore = passwordHash(bigger);

        assertRefused(post("/api/v1/users/%s/password?organizationId=%s".formatted(bigger, organization),
                "{\"password\":\"Peer-Takeover-Pw-41\"}"));
        assertThat(passwordHash(bigger)).isEqualTo(biggerBefore);

        UUID biggerAssignment = jdbc.queryForObject("SELECT id FROM identity.role_assignment WHERE account_id = ?", UUID.class, bigger);
        MvcResult stripRole = mvc.perform(delete("/api/v1/users/%s/roles/%s".formatted(bigger, biggerAssignment))
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer)).andReturn();
        assertRefused(stripRole);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.role_assignment WHERE id = ?", Integer.class, biggerAssignment))
                .as("the more powerful administrator keeps its role").isEqualTo(1);

        MvcResult peerReset = post("/api/v1/users/%s/password?organizationId=%s".formatted(peer, organization),
                "{\"password\":\"Peer-Reset-Pw-52-ok\"}");
        assertThat(peerReset.getResponse().getStatus()).as("an equal peer may be administered").isEqualTo(204);
    }

    // ---------------------------------------------------------------- controls: the fixture lets the organization admin act

    @Test
    @DisplayName("control: the organization admin can still administer an ordinary staff account")
    void controlCanAdministerStaff() throws Exception {
        MvcResult reset = post("/api/v1/users/%s/password?organizationId=%s".formatted(staff, organization),
                "{\"password\":\"Staff-Passw0rd-71\"}");
        assertThat(reset.getResponse().getStatus()).as(reset.getResponse().getContentAsString()).isEqualTo(204);

        MvcResult disable = post("/api/v1/users/%s/disable?organizationId=%s".formatted(staff, organization), null);
        assertThat(disable.getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName("control: the SUPER admin still administers everyone - reset, disable, end sessions, revoke a role")
    void controlSuperAdminKeepsFullPower() throws Exception {
        UUID assignment = jdbc.queryForObject("SELECT id FROM identity.role_assignment WHERE account_id = ?", UUID.class, orgAdmin);

        assertThat(asSuper("POST", "/api/v1/users/%s/password?organizationId=%s".formatted(orgAdmin, organization),
                "{\"password\":\"Owner-Reset-Pw-77-ok\"}")).isEqualTo(204);
        assertThat(asSuper("POST", "/api/v1/users/%s/revoke-sessions?organizationId=%s".formatted(orgAdmin, organization), null)).isEqualTo(200);
        assertThat(asSuper("DELETE", "/api/v1/users/%s/roles/%s".formatted(orgAdmin, assignment), null)).isEqualTo(204);
        assertThat(asSuper("POST", "/api/v1/users/%s/disable?organizationId=%s".formatted(orgAdmin, organization), null)).isEqualTo(204);
    }

    @Test
    @DisplayName("control: the organization admin cannot grant SUPER_ADMIN (rule R4 already holds)")
    void controlCannotGrantSuperAdmin() throws Exception {
        UUID superRole = TestIdentities.superAdminRole(jdbc);
        MvcResult result = post("/api/v1/users/%s/roles".formatted(staff),
                "{\"roleId\":\"%s\",\"scopeType\":\"ORGANIZATION\",\"scopeId\":\"%s\"}".formatted(superRole, organization));

        assertForbidden(result);
    }

    // ---------------------------------------------------------------- helpers

    private MvcResult post(String path, String body) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .header(HttpHeaders.AUTHORIZATION, orgAdminBearer).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        return mvc.perform(request).andReturn();
    }

    /**
     * Refused the way rule 16 demands: 404 with the not-found code of the thing named - the same answer as an id that never
     * existed. (Was "403 or 404, anything but success": a refusal that said 403 would have confirmed the account exists and
     * still passed - found by a mutation check in the audit of core plan 38.)
     */
    private void assertRefused(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as("answered %s: %s", result.getResponse().getStatus(), body).isEqualTo(404);
        assertThat(json.readTree(body).get("code").stringValue())
                .as("the code of a missing thing: " + body).isIn("IDENTITY.ACCOUNT_NOT_FOUND", "IDENTITY.ASSIGNMENT_NOT_FOUND");
    }

    /** Refused with a 403 - the answer to a rule the caller is allowed to learn about (granting SUPER_ADMIN, R4). */
    private static void assertForbidden(MvcResult result) {
        assertThat(result.getResponse().getStatus()).as("answered %s", result.getResponse().getStatus()).isEqualTo(403);
    }

    private int asSuper(String method, String path, String body) throws Exception {
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                        org.springframework.http.HttpMethod.valueOf(method), path)
                .header(HttpHeaders.AUTHORIZATION, superAdminBearer).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            builder.content(body);
        }
        return mvc.perform(builder).andReturn().getResponse().getStatus();
    }

    private JsonNode list(String bearer) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/users?organizationId=" + organization + "&limit=100")
                .header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static boolean flagOf(JsonNode page, UUID account) {
        for (JsonNode item : page.get("items")) {
            if (item.get("id").stringValue().equals(account.toString())) {
                return item.get("manageable").asBoolean();
            }
        }
        throw new AssertionError("account " + account + " is not in the list: " + page);
    }

    private String passwordHash(UUID account) {
        return jdbc.queryForObject("SELECT password_hash FROM identity.account WHERE id = ?", String.class, account);
    }

    private String status(UUID account) {
        return jdbc.queryForObject("SELECT status FROM identity.account WHERE id = ?", String.class, account);
    }
}
