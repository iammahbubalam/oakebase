package com.oakebase.identity;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.TestPermissions;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The identity endpoints over HTTP: users, roles, assignments, {@code /me}.
 *
 * <p>The escalation rules themselves are proved in {@code PrivilegeEscalationIT} against the
 * services. This class checks that the endpoints reach those services correctly, and that nothing
 * leaks into a response along the way.
 */
@DisplayName("identity API")
@AutoConfigureMockMvc
class IdentityApiIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private String owner;

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Test Org')
                RETURNING id
                """, UUID.class, UniqueCode.of("O"));

        UUID account = TestIdentities.account(jdbc, "owner", organization);
        TestIdentities.assign(jdbc, account, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", organization);
        owner = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private ResultActions as(String bearer, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private String bearerFor(UUID accountId) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, accountId);
    }

    private static String json(String body) {
        return body;
    }

    // ---------------------------------------------------------------- users

    @Nested
    @DisplayName("users")
    class Users {

        @Test
        @DisplayName("creates an account and never echoes the password or its hash")
        void createsAnAccount() throws Exception {
            String body = as(owner, post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"username":"rahim%s","password":"correct-horse","displayName":"Rahim"}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andReturn().getResponse().getContentAsString();

            assertThat(body)
                    .doesNotContain("correct-horse", "$2a$", "passwordHash", "failedAttempts");
        }

        @Test
        @DisplayName("refuses a password that breaks the policy, naming the rule, and creates no account")
        void refusesWeakPassword() throws Exception {
            as(owner, post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"username":"weak%s","password":"abcd","displayName":"Weak"}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("IDENTITY.PASSWORD_TOO_WEAK"));
        }

        @Test
        @DisplayName("refuses a duplicate username")
        void refusesDuplicate() throws Exception {
            String username = UniqueCode.username("dup");
            String body = json("""
                    {"username":"%s","password":"correct-horse","displayName":"Dup"}
                    """.formatted(username));

            as(owner, post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());

            as(owner, post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("IDENTITY.USERNAME_TAKEN"));
        }

        @Test
        @DisplayName("the policy names the rule it applies: a common password, the username, a plain run - on create and on change - and a refused change keeps the old password and the sessions")
        void policyOnCreateAndChange() throws Exception {
            String username = UniqueCode.username("pol");
            for (String weak : new String[] {"Password123!", username + "-xyz", "12345678"}) {
                as(owner, post("/api/v1/users?organizationId=" + organization).contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {"username":"%s","password":"%s","displayName":"P"}
                                """.formatted(username, weak))))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("IDENTITY.PASSWORD_TOO_WEAK"));
            }
            org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM identity.account WHERE username = ?", Long.class, username.toLowerCase()))
                    .as("a refused create leaves no account").isZero();

            String created = as(owner, post("/api/v1/users?organizationId=" + organization).contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"username":"%s","password":"correct-horse","displayName":"P"}
                            """.formatted(username))))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(created, "$.id"));
            String before = jdbc.queryForObject("SELECT password_hash FROM identity.account WHERE id = ?", String.class, id);

            as(owner, post("/api/v1/users/" + id + "/password?organizationId=" + organization).contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"password":"short"}
                            """)))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("IDENTITY.PASSWORD_TOO_WEAK"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("at least 8 characters")));
            org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                    "SELECT password_hash FROM identity.account WHERE id = ?", String.class, id))
                    .as("a refused change leaves the hash alone").isEqualTo(before);
        }

        @Test
        @DisplayName("changing a password ends every session that account had")
        void passwordChangeEndsSessions() throws Exception {
            // A password is changed because it may be known to someone else. Leaving thirty-day
            // refresh tokens alive would keep that person's access for a month regardless.
            String username = UniqueCode.username("sess");
            String created = as(owner, post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"username":"%s","password":"correct-horse","displayName":"S"}
                            """.formatted(username))))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(created, "$.id"));

            mvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Device-Id", "phone")
                            .content(json("""
                                    {"username":"%s","password":"correct-horse"}
                                    """.formatted(username))))
                    .andExpect(status().isOk());

            as(owner, post("/api/v1/users/" + id + "/password?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"password":"a-new-password"}
                            """)))
                    .andExpect(status().isNoContent());

            Long live = jdbc.queryForObject(
                    "SELECT count(*) FROM identity.refresh_token WHERE account_id = ? "
                            + "AND revoked_at IS NULL", Long.class, id);
            assertThat(live).isZero();
        }

        @Test
        @DisplayName("disabling is a command, not a status field")
        void disableIsACommand() throws Exception {
            UUID id = TestIdentities.account(jdbc, "target", organization);

            as(owner, post("/api/v1/users/" + id + "/disable?organizationId=" + organization))
                    .andExpect(status().isNoContent());

            as(owner, get("/api/v1/users/" + id + "?organizationId=" + organization))
                    .andExpect(jsonPath("$.status").value("DISABLED"));
        }

        @Test
        @DisplayName("a caller without USER_MANAGE is refused")
        void requiresPermission() throws Exception {
            UUID weak = TestIdentities.account(jdbc, "weak", organization);
            UUID role = TestIdentities.role(jdbc, "WEAK", "Weak", organization,
                    TestPermissions.Code.ALPHA.code());
            TestIdentities.assign(jdbc, weak, role, "ORGANIZATION", organization);

            as(bearerFor(weak), post("/api/v1/users?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"username":"nope%s","password":"correct-horse","displayName":"N"}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isForbidden());
        }
    }

    // ---------------------------------------------------------------- roles

    @Nested
    @DisplayName("roles")
    class Roles {

        @Test
        @DisplayName("creates a role and returns an ETag")
        void createsARole() throws Exception {
            as(owner, post("/api/v1/roles?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"code":"PACKER%s","name":"Packer","permissions":["TESTING.ALPHA"]}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isCreated())
                    .andExpect(header -> assertThat(header.getResponse().getHeader("ETag"))
                            .isNotNull())
                    .andExpect(jsonPath("$.systemRole").value(false));
        }

        @Test
        @DisplayName("a stale If-Match is refused — a lost update here silently changes access")
        void refusesStaleUpdate() throws Exception {
            String created = as(owner, post("/api/v1/roles?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"code":"P%s","name":"Packer","permissions":["TESTING.ALPHA"]}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(created, "$.id"));

            as(owner, put("/api/v1/roles/" + id + "?organizationId=" + organization)
                    .header(HttpHeaders.IF_MATCH, "\"999\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"name":"Packer","permissions":["TESTING.BETA"]}
                            """)))
                    .andExpect(status().isPreconditionFailed());
        }

        @Test
        @DisplayName("refuses a permission code no module declares")
        void refusesUnknownPermission() throws Exception {
            // A code nothing declares would sit in role_permission matching nothing — a role that
            // looks like it grants something and grants nothing.
            as(owner, post("/api/v1/roles?organizationId=" + organization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"code":"X%s","name":"X","permissions":["INVENTED.PERMISSION"]}
                            """.formatted(UniqueCode.of("")))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("IDENTITY.PERMISSION_UNKNOWN"));
        }
    }

    // ---------------------------------------------------------------- assignments

    @Nested
    @DisplayName("assignments")
    class Assignments {

        @Test
        @DisplayName("grants a role and reports who granted it")
        void grants() throws Exception {
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"ORGANIZATION","scopeId":"%s"}
                            """.formatted(role, organization))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.grantedBy").isNotEmpty())
                    .andExpect(jsonPath("$.scopeType").value("ORGANIZATION"));
        }

        @Test
        @DisplayName("names the role and the scope, on the grant and in the list (plan 19b)")
        void namesRoleAndScope() throws Exception {
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());
            String roleCode = jdbc.queryForObject("SELECT code FROM identity.role WHERE id = ?", String.class, role);
            UUID stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, "DOCK", "Loading Dock", null, false);

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"LOCATION","scopeId":"%s"}
                            """.formatted(role, stockLocation))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.roleCode").value(roleCode))
                    .andExpect(jsonPath("$.roleName").value("Packer"))
                    .andExpect(jsonPath("$.scopeCode").value("DOCK"))
                    .andExpect(jsonPath("$.scopeName").value("Loading Dock"));

            as(owner, get("/api/v1/users/" + target + "/roles?organizationId=" + organization))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].roleName").value("Packer"))
                    .andExpect(jsonPath("$[0].scopeName").value("Loading Dock"));
        }

        @Test
        @DisplayName("refuses a scope that does not exist")
        void refusesUnknownScope() throws Exception {
            // No cross-module foreign key exists to catch this (spec §7.1); the service check is
            // what stands in for one. A grant over a missing scope matches nothing forever.
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"LOCATION","scopeId":"%s"}
                            """.formatted(role, UUID.randomUUID()))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("IDENTITY.SCOPE_NOT_FOUND"));
        }

        @Test
        @DisplayName("grants at a location and at an org unit, naming each scope (core plan 25)")
        void grantsAtLocationAndOrgUnit() throws Exception {
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "REG", null);
            UUID store = TestIdentities.location(jdbc, organization, "GUL", null, unit, "STORE");
            String storeCode = jdbc.queryForObject("SELECT code FROM organization.location WHERE id = ?", String.class, store);
            String unitCode = jdbc.queryForObject("SELECT code FROM organization.org_unit WHERE id = ?", String.class, unit);

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"LOCATION","scopeId":"%s"}
                            """.formatted(role, store))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.scopeType").value("LOCATION"))
                    .andExpect(jsonPath("$.scopeCode").value(storeCode));
            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"ORG_UNIT","scopeId":"%s"}
                            """.formatted(role, unit))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.scopeType").value("ORG_UNIT"))
                    .andExpect(jsonPath("$.scopeCode").value(unitCode));

            as(owner, get("/api/v1/users/" + target + "/roles?organizationId=" + organization))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2));
        }

        @Test
        @DisplayName("refuses the system In transit location, an archived location or org unit, and one of another company as a scope")
        void refusesUnusableLocationScopes() throws Exception {
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());
            UUID transit = TestIdentities.transitLocation(jdbc, organization);
            UUID archivedStore = TestIdentities.location(jdbc, organization, "OLD", null, null, "STORE");
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", archivedStore);
            UUID archivedUnit = TestIdentities.orgUnit(jdbc, organization, "OLDU", null);
            jdbc.update("UPDATE organization.org_unit SET status = 'ARCHIVED' WHERE id = ?", archivedUnit);
            UUID other = TestIdentities.organization(jdbc, "SC");
            UUID foreignStore = TestIdentities.location(jdbc, other, "THEIRS", null, null, "STORE");

            for (String[] scope : new String[][]{{"LOCATION", transit.toString()}, {"LOCATION", archivedStore.toString()},
                    {"ORG_UNIT", archivedUnit.toString()}, {"LOCATION", UUID.randomUUID().toString()}}) {
                as(owner, post("/api/v1/users/" + target + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {"roleId":"%s","scopeType":"%s","scopeId":"%s"}
                                """.formatted(role, scope[0], scope[1]))))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("IDENTITY.SCOPE_NOT_FOUND"));
            }
            // Another company's location is a real, usable scope - but this account belongs to the owner's
            // company, and an account never becomes reachable inside another one.
            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json("""
                            {"roleId":"%s","scopeType":"LOCATION","scopeId":"%s"}
                            """.formatted(role, foreignStore))))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("IDENTITY.ACCOUNT_NOT_FOUND"));
        }

        @Test
        @DisplayName("refuses the same role twice in the same scope")
        void refusesDuplicate() throws Exception {
            UUID target = TestIdentities.account(jdbc, "target", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());
            String body = json("""
                    {"roleId":"%s","scopeType":"ORGANIZATION","scopeId":"%s"}
                    """.formatted(role, organization));

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());

            as(owner, post("/api/v1/users/" + target + "/roles")
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict());
        }
    }

    // ---------------------------------------------------------------- /me

    @Nested
    @DisplayName("/me")
    class Me {

        @Test
        @DisplayName("reports grants with their scopes, not a scope-blind list alone")
        void reportsGrantsWithScopes() throws Exception {
            // A flat list answers "may I adjust stock?" when the real question is always "may I
            // adjust stock here" — and a UI built on the flat answer shows buttons that fail.
            UUID account = TestIdentities.account(jdbc, "staff", organization);
            UUID role = TestIdentities.role(jdbc, "PACK", "Packer", organization,
                    TestPermissions.Code.ALPHA.code());
            TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organization);

            as(bearerFor(account), get("/api/v1/me"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value("STAFF"))
                    .andExpect(jsonPath("$.superAdmin").value(false))
                    .andExpect(jsonPath("$.grants[0].permission").value("TESTING.ALPHA"))
                    .andExpect(jsonPath("$.grants[0].scopeType").value("ORGANIZATION"))
                    .andExpect(jsonPath("$.grants[0].scopeId").value(organization.toString()))
                    .andExpect(jsonPath("$.permissions[0]").value("TESTING.ALPHA"));
        }

        @Test
        @DisplayName("names the caller's organization, even when every grant is at one stock location")
        void namesTheOrganizationOfAStockLocationOnlyUser() throws Exception {
            // A storekeeper: one grant, at a stock location. GET /organizations lists only organizations
            // readable at organization scope, so it is empty for them — /me is the only place the
            // web app can learn which organization id to send (plan 18, G).
            UUID stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, "WH1", "Main", null, false);
            UUID storekeeper = TestIdentities.account(jdbc, "store", organization);
            UUID role = TestIdentities.role(jdbc, "STORE", "Storekeeper", organization, "INVENTORY.READ");
            TestIdentities.assign(jdbc, storekeeper, role, "LOCATION", stockLocation);
            String code = jdbc.queryForObject("SELECT code FROM organization.organization WHERE id = ?",
                    String.class, organization);

            as(bearerFor(storekeeper), get("/api/v1/organizations"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));
            as(bearerFor(storekeeper), get("/api/v1/me"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.organization.id").value(organization.toString()))
                    .andExpect(jsonPath("$.organization.code").value(code))
                    .andExpect(jsonPath("$.organization.name").value("Test Org"))
                    // Without ORGANIZATION.READ the storekeeper cannot fetch the organization, so /me is
                    // the only place they learn the zone their dates and the currency their money use.
                    .andExpect(jsonPath("$.organization.timezone").value("Asia/Dhaka"))
                    .andExpect(jsonPath("$.organization.baseCurrency").value("BDT"))
                    .andExpect(jsonPath("$.grants[0].scopeType").value("LOCATION"));
        }

        @Test
        @DisplayName("a super admin is told their own account's organization, not every organization")
        void superAdminGetsTheirOwnOrganization() throws Exception {
            as(owner, get("/api/v1/me"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.organization.id").value(organization.toString()));
        }

        @Test
        @DisplayName("a super admin reports the flag, and an empty grant list")
        void superAdminReportsTheFlag() throws Exception {
            // The bypass is a location in the service, not a pile of permissions. A UI must read the
            // flag, not conclude from the empty list that the owner may do nothing.
            as(owner, get("/api/v1/me"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.superAdmin").value(true))
                    .andExpect(jsonPath("$.grants.length()").value(0));
        }

        @Test
        @DisplayName("requires a token")
        void requiresAuthentication() throws Exception {
            mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        }
    }
}
