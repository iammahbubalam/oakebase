package com.oakebase.identity;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The rules of "administer only what you dominate" (R5/R6) that {@link SuperAdminProtectionIT} does not reach - written after the
 * audit of core plan 38 found each of them could be broken without a test going red: the search endpoint, the success paths,
 * scope inheritance, the audit trail of every refused change, the granter's id leaking the hidden account, a role archived
 * underneath the rule, and the cost of a page.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("administering accounts: the rules around the rule")
class AdministerRulesIT extends AbstractIntegrationTest {

    private static final String[] SEVEN = {"IDENTITY.USER_READ", "IDENTITY.USER_MANAGE", "IDENTITY.ROLE_READ",
            "IDENTITY.ROLE_MANAGE", "IDENTITY.ROLE_ASSIGN", "IDENTITY.SESSION_REVOKE", "ACCOUNTING.POST"};

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private UUID organization;
    private UUID location;
    private UUID superAdmin;
    private UUID superRole;
    private UUID orgAdmin;
    private UUID staff;
    private UUID staffRole;
    private String superBearer;
    private String adminBearer;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "ADM");
        location = TestIdentities.location(jdbc, organization, "L", null, null, "STORE");

        superRole = TestIdentities.superAdminRole(jdbc);
        superAdmin = TestIdentities.account(jdbc, "owner", organization);
        TestIdentities.assign(jdbc, superAdmin, superRole, "ORGANIZATION", organization);

        // Everything the clerks below may hold, plus the identity powers: an organization-wide administrator.
        UUID adminRole = TestIdentities.role(jdbc, "ORGADM", "Organization admin", organization, SEVEN);
        orgAdmin = TestIdentities.account(jdbc, "boss", organization);
        TestIdentities.assign(jdbc, orgAdmin, adminRole, "ORGANIZATION", organization);

        staffRole = TestIdentities.role(jdbc, "STAFF", "Staff", organization, "IDENTITY.USER_READ");
        staff = TestIdentities.account(jdbc, "worker", organization);
        TestIdentities.assign(jdbc, staff, staffRole, "ORGANIZATION", organization);

        superBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, superAdmin);
        adminBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, orgAdmin);
    }

    // ---------------------------------------------------------------- R6 on the search endpoint

    @Test
    @DisplayName("the search box does not find the super admin - the query the owner would be found by")
    void searchHidesTheSuperAdmin() throws Exception {
        String username = jdbc.queryForObject("SELECT username FROM identity.account WHERE id = ?", String.class, superAdmin);

        String forAdmin = send(HttpMethod.GET, adminBearer, "/api/v1/users?organizationId=%s&q=%s".formatted(organization, username), null)
                .getResponse().getContentAsString();
        String forSuper = send(HttpMethod.GET, superBearer, "/api/v1/users?organizationId=%s&q=%s".formatted(organization, username), null)
                .getResponse().getContentAsString();
        String ordinary = send(HttpMethod.GET, adminBearer, "/api/v1/users?organizationId=%s&q=worker".formatted(organization), null)
                .getResponse().getContentAsString();

        assertThat(forAdmin).as("the organization admin searching for the owner's username").doesNotContain(superAdmin.toString());
        assertThat(forSuper).as("a super admin searching for the same").contains(superAdmin.toString());
        assertThat(ordinary).as("control: an ordinary account is found").contains(staff.toString());
    }

    // ---------------------------------------------------------------- R5, the success paths and the hierarchy

    @Test
    @DisplayName("a dominating administrator CAN end the sessions of and strip a role from the staff below (the rule refuses only what it should)")
    void successPaths() throws Exception {
        UUID assignment = jdbc.queryForObject("SELECT id FROM identity.role_assignment WHERE account_id = ?", UUID.class, staff);

        assertThat(send(HttpMethod.POST, adminBearer, "/api/v1/users/%s/revoke-sessions?organizationId=%s".formatted(staff, organization), null)
                .getResponse().getStatus()).as("end sessions").isEqualTo(200);
        assertThat(send(HttpMethod.DELETE, adminBearer, "/api/v1/users/%s/roles/%s".formatted(staff, assignment), null)
                .getResponse().getStatus()).as("revoke a role").isEqualTo(204);
    }

    @Test
    @DisplayName("an organization-wide grant covers a clerk whose grants are at a location - and not one who holds a power the administrator lacks")
    void organizationGrantCoversLocationGrants() throws Exception {
        UUID clerkRole = TestIdentities.role(jdbc, "CLERK", "Clerk", organization, "IDENTITY.USER_READ", "ACCOUNTING.POST");
        UUID clerk = TestIdentities.account(jdbc, "clerk", organization);
        TestIdentities.assign(jdbc, clerk, clerkRole, "LOCATION", location);

        UUID strongRole = TestIdentities.role(jdbc, "STRONG", "Strong", organization, "IDENTITY.USER_READ", "INVENTORY.ADJUST");
        UUID strong = TestIdentities.account(jdbc, "strong", organization);
        TestIdentities.assign(jdbc, strong, strongRole, "LOCATION", location);

        JsonNode page = json.readTree(send(HttpMethod.GET, adminBearer,
                "/api/v1/users?organizationId=%s&limit=100".formatted(organization), null).getResponse().getContentAsString());

        assertThat(flag(page, clerk)).as("grants at a location, held org-wide by the administrator").isTrue();
        assertThat(flag(page, strong)).as("a power the administrator does not hold, at the same location").isFalse();
        assertThat(send(HttpMethod.POST, adminBearer, "/api/v1/users/%s/password?organizationId=%s".formatted(clerk, organization),
                "{\"password\":\"Clerk-Reset-Pw-64-ok\"}").getResponse().getStatus()).isEqualTo(204);
        assertThat(send(HttpMethod.POST, adminBearer, "/api/v1/users/%s/password?organizationId=%s".formatted(strong, organization),
                "{\"password\":\"Strong-Reset-Pw-64-ok\"}").getResponse().getStatus()).isEqualTo(404);
    }

    // ---------------------------------------------------------------- the audit trail

    @Test
    @DisplayName("every refused CHANGE aimed at the owner is on record: password, disable, enable, end sessions, remove a role, grant a role")
    void everyRefusedChangeIsAudited() throws Exception {
        UUID ownerAssignment = jdbc.queryForObject("SELECT id FROM identity.role_assignment WHERE account_id = ?", UUID.class, superAdmin);
        String org = "organizationId=" + organization;
        Object[][] attempts = {
                {HttpMethod.POST, "/api/v1/users/%s/password?%s".formatted(superAdmin, org), "{\"password\":\"Takeover-Passw0rd-93\"}"},
                {HttpMethod.POST, "/api/v1/users/%s/disable?%s".formatted(superAdmin, org), null},
                {HttpMethod.POST, "/api/v1/users/%s/enable?%s".formatted(superAdmin, org), null},
                {HttpMethod.POST, "/api/v1/users/%s/revoke-sessions?%s".formatted(superAdmin, org), null},
                {HttpMethod.DELETE, "/api/v1/users/%s/roles/%s".formatted(superAdmin, ownerAssignment), null},
                {HttpMethod.POST, "/api/v1/users/%s/roles".formatted(superAdmin),
                        "{\"roleId\":\"%s\",\"scopeType\":\"ORGANIZATION\",\"scopeId\":\"%s\"}".formatted(staffRole, organization)},
        };
        for (Object[] attempt : attempts) {
            int before = refusals(superAdmin);

            MvcResult result = send((HttpMethod) attempt[0], adminBearer, (String) attempt[1], (String) attempt[2]);

            assertThat(result.getResponse().getStatus()).as("%s %s", attempt[0], attempt[1]).isEqualTo(404);
            assertThat(refusals(superAdmin)).as("refusals on record after %s %s", attempt[0], attempt[1]).isEqualTo(before + 1);
        }
    }

    // ---------------------------------------------------------------- what the answers leak

    @Test
    @DisplayName("a role granted by the super admin does not name the super admin to anyone else")
    void granterIsHiddenFromTheOrganizationAdmin() throws Exception {
        UUID byOwner = TestIdentities.role(jdbc, "BYOWNER", "Granted by the owner", organization, "ACCOUNTING.POST");
        UUID byBoss = TestIdentities.role(jdbc, "BYBOSS", "Granted by the boss", organization, "ACCOUNTING.POST");
        grant(superBearer, staff, byOwner);
        grant(adminBearer, staff, byBoss);

        JsonNode asBoss = json.readTree(send(HttpMethod.GET, adminBearer,
                "/api/v1/users/%s/roles?organizationId=%s".formatted(staff, organization), null).getResponse().getContentAsString());
        JsonNode asOwner = json.readTree(send(HttpMethod.GET, superBearer,
                "/api/v1/users/%s/roles?organizationId=%s".formatted(staff, organization), null).getResponse().getContentAsString());

        assertThat(grantedBy(asBoss, byOwner)).as("the owner's grant, seen by the boss").isNull();
        assertThat(grantedBy(asBoss, byBoss)).as("the boss's own grant, seen by the boss").isEqualTo(orgAdmin.toString());
        assertThat(grantedBy(asOwner, byOwner)).as("the owner's grant, seen by the owner").isEqualTo(superAdmin.toString());
        assertThat(asBoss.toString()).doesNotContain(superAdmin.toString());
    }

    @Test
    @DisplayName("a super admin stays hidden and untouchable even if SUPER_ADMIN is archived underneath (the flag does not depend on the status)")
    void archivedRoleDoesNotUnmaskTheOwner() throws Exception {
        jdbc.update("UPDATE identity.role SET status = 'ARCHIVED' WHERE id = ?", superRole);
        try {
            MvcResult byId = send(HttpMethod.GET, adminBearer, "/api/v1/users/%s?organizationId=%s".formatted(superAdmin, organization), null);
            MvcResult reset = send(HttpMethod.POST, adminBearer, "/api/v1/users/%s/password?organizationId=%s".formatted(superAdmin, organization),
                    "{\"password\":\"Takeover-Passw0rd-93\"}");

            assertThat(byId.getResponse().getStatus()).as(byId.getResponse().getContentAsString()).isEqualTo(404);
            assertThat(reset.getResponse().getStatus()).as(reset.getResponse().getContentAsString()).isEqualTo(404);
        } finally {
            jdbc.update("UPDATE identity.role SET status = 'ACTIVE' WHERE id = ?", superRole);
        }
    }

    // ---------------------------------------------------------------- self-lockout

    @Test
    @DisplayName("nobody disables their own account - not the only super admin, not an organization admin")
    void cannotDisableYourself() throws Exception {
        for (Object[] who : new Object[][]{{superAdmin, superBearer}, {orgAdmin, adminBearer}}) {
            MvcResult result = send(HttpMethod.POST, (String) who[1], "/api/v1/users/%s/disable?organizationId=%s".formatted(who[0], organization), null);

            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(403);
            assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").stringValue()).isEqualTo("IDENTITY.CANNOT_DISABLE_SELF");
            assertThat(jdbc.queryForObject("SELECT status FROM identity.account WHERE id = ?", String.class, who[0])).isEqualTo("ACTIVE");
        }
    }

    // ---------------------------------------------------------------- cost

    @Test
    @DisplayName("listing accounts costs the same number of statements for 3 accounts as for 30 (it was 6 + 10 per account)")
    void listCostDoesNotGrowWithTheNumberOfAccounts() throws Exception {
        UUID clerkRole = TestIdentities.role(jdbc, "CLERKS", "Clerk", organization, SEVEN);
        for (int i = 0; i < 30; i++) {
            TestIdentities.assign(jdbc, TestIdentities.account(jdbc, "clerk", organization), clerkRole, "LOCATION", location);
        }
        send(HttpMethod.GET, adminBearer, "/api/v1/users?organizationId=%s&limit=3".formatted(organization), null);   // warm-up

        long small = statementsFor("/api/v1/users?organizationId=%s&limit=3".formatted(organization));
        long big = statementsFor("/api/v1/users?organizationId=%s&limit=30".formatted(organization));

        assertThat(big).as("statements for 30 accounts (%d) against 3 accounts (%d)", big, small).isLessThanOrEqualTo(small + 3);
    }

    // ---------------------------------------------------------------- helpers

    private long statementsFor(String path) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        MvcResult result = send(HttpMethod.GET, adminBearer, path, null);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return statistics.getPrepareStatementCount();
    }

    private void grant(String bearer, UUID account, UUID role) throws Exception {
        MvcResult result = send(HttpMethod.POST, bearer, "/api/v1/users/%s/roles".formatted(account),
                "{\"roleId\":\"%s\",\"scopeType\":\"ORGANIZATION\",\"scopeId\":\"%s\"}".formatted(role, organization));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
    }

    private int refusals(UUID account) {
        return jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.ADMINISTER_REFUSED' AND entity_id = ?",
                Integer.class, account);
    }

    private static boolean flag(JsonNode page, UUID account) {
        for (JsonNode item : page.get("items")) {
            if (item.get("id").stringValue().equals(account.toString())) {
                return item.get("manageable").asBoolean();
            }
        }
        throw new AssertionError("account " + account + " is not in the list: " + page);
    }

    /** {@code grantedBy} of the assignment of this role, or null when absent / null in the JSON. */
    private static String grantedBy(JsonNode assignments, UUID role) {
        for (JsonNode item : assignments) {
            if (item.get("roleId").stringValue().equals(role.toString())) {
                JsonNode granter = item.get("grantedBy");
                return granter == null || granter.isNull() ? null : granter.stringValue();
            }
        }
        throw new AssertionError("no assignment of role " + role + " in " + assignments);
    }

    private MvcResult send(HttpMethod method, String bearer, String path, String body) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        return mvc.perform(request).andReturn();
    }
}
