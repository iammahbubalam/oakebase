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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The SUPER_ADMIN role is permanent (owner's rule, 2026-10-20): <strong>nobody</strong> - not an organization admin, not another
 * super admin, not the super admin about themselves - can withdraw it through the API, and the role itself can never be edited,
 * archived or deleted. The point is that the platform can never be left without its owner by a click or a stolen session; taking
 * the power away is a deliberate act on the database, not an endpoint.
 *
 * <p>Complements {@link SuperAdminProtectionIT}, which proves the people <em>below</em> a super admin cannot reach one.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("the SUPER_ADMIN role is permanent")
class SuperAdminPermanenceIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID organization;
    private UUID superRole;
    private UUID root;
    private UUID rootAssignment;
    private UUID otherSuper;
    private UUID otherSuperAssignment;
    private String rootBearer;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "PERM");
        superRole = TestIdentities.superAdminRole(jdbc);

        root = TestIdentities.account(jdbc, "root", organization);
        TestIdentities.assign(jdbc, root, superRole, "ORGANIZATION", organization);
        rootAssignment = assignmentOf(root, superRole);

        otherSuper = TestIdentities.account(jdbc, "second", organization);
        TestIdentities.assign(jdbc, otherSuper, superRole, "ORGANIZATION", organization);
        otherSuperAssignment = assignmentOf(otherSuper, superRole);

        rootBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, root);
    }

    @Test
    @DisplayName("a super admin cannot remove his own SUPER_ADMIN assignment")
    void cannotRevokeOwn() throws Exception {
        MvcResult result = send(HttpMethod.DELETE, "/api/v1/users/%s/roles/%s".formatted(root, rootAssignment), null);

        assertPermanent(result);
        assertThat(assignmentRows(rootAssignment)).as("the SUPER_ADMIN assignment row").isEqualTo(1);
        // Still a super admin afterwards: the same token still passes a check only a super admin passes.
        assertThat(send(HttpMethod.GET, "/api/v1/audit-log?limit=1", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("a super admin cannot remove another super admin's SUPER_ADMIN assignment either")
    void cannotRevokeAnothersEither() throws Exception {
        MvcResult result = send(HttpMethod.DELETE, "/api/v1/users/%s/roles/%s".formatted(otherSuper, otherSuperAssignment), null);

        assertPermanent(result);
        assertThat(assignmentRows(otherSuperAssignment)).as("the other super admin's assignment row").isEqualTo(1);
    }

    @Test
    @DisplayName("the SUPER_ADMIN role cannot be edited or archived, even by a super admin")
    void theRoleItselfIsImmutable() throws Exception {
        MvcResult archive = send(HttpMethod.POST, "/api/v1/roles/%s/archive?organizationId=%s".formatted(superRole, organization), null);
        // If-Match is sent so that a 428 "precondition required" cannot stand in for the refusal being tested.
        MvcResult update = mvc.perform(MockMvcRequestBuilders.put("/api/v1/roles/%s?organizationId=%s".formatted(superRole, organization))
                .header(HttpHeaders.AUTHORIZATION, rootBearer).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"SUPER_ADMIN\",\"name\":\"Harmless\",\"description\":\"x\",\"permissions\":[\"IDENTITY.USER_READ\"]}"))
                .andReturn();

        assertThat(archive.getResponse().getStatus()).as("archive answer: " + archive.getResponse().getContentAsString())
                .isIn(404, 409);
        assertThat(update.getResponse().getStatus()).as("update answer: " + update.getResponse().getContentAsString())
                .isIn(404, 409);
        assertThat(jdbc.queryForObject("SELECT status FROM identity.role WHERE id = ?", String.class, superRole))
                .as("the SUPER_ADMIN role's status").isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT name FROM identity.role WHERE id = ?", String.class, superRole))
                .as("the SUPER_ADMIN role's name").isEqualTo("Super Admin");
    }

    @Test
    @DisplayName("control: a super admin can still disable ANOTHER super admin - the way a compromised owner is neutralised")
    void canDisableAnotherSuperAdmin() throws Exception {
        MvcResult result = send(HttpMethod.POST, "/api/v1/users/%s/disable?organizationId=%s".formatted(otherSuper, organization), null);

        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT status FROM identity.account WHERE id = ?", String.class, otherSuper)).isEqualTo("DISABLED");
    }

    @Test
    @DisplayName("control: a super admin can still withdraw an ordinary role - from himself and from others")
    void ordinaryRolesCanStillBeRevoked() throws Exception {
        UUID ordinary = TestIdentities.role(jdbc, "CLERK", "Clerk", organization, "IDENTITY.USER_READ");
        TestIdentities.assign(jdbc, root, ordinary, "ORGANIZATION", organization);
        TestIdentities.assign(jdbc, otherSuper, ordinary, "ORGANIZATION", organization);

        assertThat(send(HttpMethod.DELETE, "/api/v1/users/%s/roles/%s".formatted(root, assignmentOf(root, ordinary)), null)
                .getResponse().getStatus()).as("own ordinary role").isEqualTo(204);
        assertThat(send(HttpMethod.DELETE, "/api/v1/users/%s/roles/%s".formatted(otherSuper, assignmentOf(otherSuper, ordinary)), null)
                .getResponse().getStatus()).as("another's ordinary role").isEqualTo(204);
    }

    // ---------------------------------------------------------------- helpers

    /** 409 with the specific code: a super admin can see the account, so it is told why (a stranger would get a 404 instead). */
    private void assertPermanent(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as("answer: " + body).isEqualTo(409);
        assertThat(json.readTree(body).get("code").stringValue()).isEqualTo("IDENTITY.SUPER_ADMIN_ROLE_PERMANENT");
    }

    private MvcResult send(HttpMethod method, String path, String body) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .header(HttpHeaders.AUTHORIZATION, rootBearer).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private UUID assignmentOf(UUID account, UUID role) {
        return jdbc.queryForObject("SELECT id FROM identity.role_assignment WHERE account_id = ? AND role_id = ?",
                UUID.class, account, role);
    }

    private int assignmentRows(UUID assignment) {
        return jdbc.queryForObject("SELECT count(*) FROM identity.role_assignment WHERE id = ?", Integer.class, assignment);
    }
}
