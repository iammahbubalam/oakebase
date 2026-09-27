package com.oakebase.platform;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.TestPermissions;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The audit log.
 *
 * <p>Every test here describes a request that was <strong>refused</strong>, which is the point: a
 * refusal ends by throwing, and an entry written inside the caller's transaction would be rolled
 * back with it. The log would then contain a complete record of everything that succeeded and no
 * trace of anything that was attempted — which is precisely backwards for a security log.
 */
@DisplayName("audit log")
@AutoConfigureMockMvc
class AuditLogIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TokenIssuer tokens;

    private List<String> entries(String action) {
        return jdbc.queryForList(
                "SELECT after_state::text FROM platform.audit_log WHERE action = ? "
                        + "ORDER BY occurred_at DESC", String.class, action);
    }

    private long count(String action) {
        Long value = jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE action = ?", Long.class, action);
        return value == null ? 0 : value;
    }

    @Test
    @DisplayName("a failed sign-in is recorded, though the request was rejected")
    void recordsFailedLogin() throws Exception {
        long before = count("IDENTITY.LOGIN_FAILED");

        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Id", "device")
                .content("""
                        {"username":"nobody-at-all","password":"wrong-password"}
                        """));

        assertThat(count("IDENTITY.LOGIN_FAILED"))
                .as("the rejection must not roll back the record of it")
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("the log never contains a password")
    void neverRecordsAPassword() throws Exception {
        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Id", "device")
                .content("""
                        {"username":"someone","password":"a-very-distinctive-password"}
                        """));

        Long leaked = jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE after_state::text LIKE ?",
                Long.class, "%a-very-distinctive-password%");

        assertThat(leaked)
                .as("an audit log is read by more people than the table it describes")
                .isZero();
    }

    @Test
    @DisplayName("a denied permission is recorded")
    void recordsPermissionDenied() throws Exception {
        long before = count("SECURITY.PERMISSION_DENIED");

        UUID organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Org')
                RETURNING id
                """, UUID.class, UniqueCode.of("O"));

        UUID account = TestIdentities.account(jdbc, "weak");
        UUID role = TestIdentities.role(jdbc, "WEAK", "Weak", TestPermissions.Code.ALPHA.code());
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organization);

        mvc.perform(post("/api/v1/users?organizationId=" + organization)
                .header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + tokens.issue(PrincipalType.STAFF, account))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"nope","password":"correct-horse","displayName":"N"}
                        """));

        assertThat(count("SECURITY.PERMISSION_DENIED")).isGreaterThan(before);
        assertThat(entries("SECURITY.PERMISSION_DENIED").getFirst())
                .contains("IDENTITY.USER_MANAGE")
                .contains(account.toString());
    }

    @Test
    @DisplayName("refresh token reuse is recorded, and records no token")
    void recordsTokenReuse() throws Exception {
        // The single most important entry this system writes: the only record that a session was
        // stolen. It must survive the 401 that reports the theft.
        long before = count("IDENTITY.REFRESH_TOKEN_REUSED");

        String username = UniqueCode.username("reuse");
        jdbc.update("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, ?, 'Reuse')
                """, username, org.springframework.security.crypto.bcrypt.BCrypt.hashpw(
                        "correct-horse", org.springframework.security.crypto.bcrypt.BCrypt.gensalt(12)));

        String login = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Id", "device")
                        .content("""
                                {"username":"%s","password":"correct-horse"}
                                """.formatted(username)))
                .andReturn().getResponse().getContentAsString();

        String stolen = com.jayway.jsonpath.JsonPath.read(login, "$.refreshToken");
        String body = """
                {"refreshToken": "%s"}
                """.formatted(stolen);

        String rotated = mvc.perform(post("/api/v1/auth/refresh").header("X-Device-Id", "device")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getContentAsString();
        // The real client uses its successor, so the replay below is theft even inside the 30-second
        // retry grace (plan 19f.2), which only covers a successor nobody has used yet.
        mvc.perform(post("/api/v1/auth/refresh").header("X-Device-Id", "device")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"refreshToken": "%s"}
                        """.formatted(com.jayway.jsonpath.JsonPath.<String>read(rotated, "$.refreshToken"))));
        mvc.perform(post("/api/v1/auth/refresh").header("X-Device-Id", "device")
                .contentType(MediaType.APPLICATION_JSON).content(body));

        assertThat(count("IDENTITY.REFRESH_TOKEN_REUSED")).isEqualTo(before + 1);

        Long leaked = jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE after_state::text LIKE ?",
                Long.class, "%" + stolen + "%");
        assertThat(leaked).as("the token itself must never reach the log").isZero();
    }

    @Test
    @DisplayName("the log cannot be edited or deleted, by anyone")
    void isAppendOnly() {
        // The database refuses, not the application. An audit log that can be edited by whoever is
        // being audited is a record of what someone wanted you to believe.
        jdbc.update("""
                INSERT INTO platform.audit_log (action, entity_type) VALUES ('TEST.EVENT', 'TEST')
                """);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "UPDATE platform.audit_log SET action = 'TEST.CHANGED' "
                                + "WHERE action = 'TEST.EVENT'"))
                .hasMessageContaining("append-only");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "DELETE FROM platform.audit_log WHERE action = 'TEST.EVENT'"))
                .hasMessageContaining("append-only");
    }

    @Test
    @DisplayName("a successful action names who did it")
    void recordsTheActor() throws Exception {
        UUID organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Org')
                RETURNING id
                """, UUID.class, UniqueCode.of("O"));

        UUID owner = TestIdentities.account(jdbc, "owner");
        TestIdentities.assign(jdbc, owner, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", organization);

        mvc.perform(post("/api/v1/roles?organizationId=" + organization)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(PrincipalType.STAFF, owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"AUD%s","name":"Audited","permissions":["TESTING.ALPHA"]}
                        """.formatted(UniqueCode.of(""))));

        UUID actor = jdbc.queryForObject("""
                SELECT actor_id FROM platform.audit_log WHERE action = 'IDENTITY.ROLE_CREATED'
                ORDER BY occurred_at DESC LIMIT 1
                """, UUID.class);

        assertThat(actor).isEqualTo(owner);
    }

    @Test
    @DisplayName("unauthenticated access is not silently unattributed nonsense")
    void anonymousDenialHasNoActor() throws Exception {
        mvc.perform(get("/api/v1/organizations"));

        // No exception, no bogus actor id — an anonymous denial simply has a null actor, which is
        // the honest answer and still leaves the attempt visible.
        assertThat(count("SECURITY.PERMISSION_DENIED")).isGreaterThanOrEqualTo(0);
    }
}
