package com.oakebase.identity;

import com.oakebase.support.TestIdentities;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Signing in, end to end: HTTP, filter chain, service, database, real BCrypt, real RSA.
 *
 * <p>The assertions that matter are about what the system <em>refuses</em> and about what it does
 * not say. A login endpoint is the one door an attacker can always knock on.
 */
@DisplayName("authentication")
@AutoConfigureMockMvc
class AuthenticationIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse";

    /** A stable per-installation id, exactly as a real client would keep one. */
    private static final String DEVICE_ID = "device-under-test";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordHasher passwords;

    @Autowired
    private TokenIssuer tokens;

    private String createAccount(String status) {
        String username = UniqueCode.username("user");
        jdbc.update("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name, status)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, ?, 'Test User', ?)
                """, username, passwords.hash(PASSWORD), status);
        return username;
    }

    private String body(String username, String password) {
        return """
                {"username": "%s", "password": "%s"}
                """.formatted(username, password);
    }

    /** Every sign-in in this class goes through here, so the device header cannot be forgotten. */
    private ResultActions attemptLogin(String username, String password) throws Exception {
        return mvc.perform(loginRequest(username, password, DEVICE_ID));
    }

    private MvcResult login(String username, String password) throws Exception {
        return attemptLogin(username, password).andReturn();
    }

    private MockHttpServletRequestBuilder loginRequest(String username, String password,
                                                       String deviceId) {
        var request = post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(username, password));
        return deviceId == null ? request : request.header("X-Device-Id", deviceId);
    }

    private short failedAttempts(String username) {
        Short value = jdbc.queryForObject(
                "SELECT failed_attempts FROM identity.account WHERE username = ?",
                Short.class, username);
        return value == null ? 0 : value;
    }

    // ---------------------------------------------------------------- the happy path

    @Test
    @DisplayName("a correct password returns a usable access token")
    void loginSucceeds() throws Exception {
        String username = createAccount("ACTIVE");

        MvcResult result = attemptLogin(username, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                // A token must not be cached by a browser or by any proxy in between.
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();

        String token = com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.accessToken");
        UUID accountId = jdbc.queryForObject(
                "SELECT id FROM identity.account WHERE username = ?", UUID.class, username);

        assertThat(tokens.verify(token).id()).isEqualTo(accountId);
    }

    @Test
    @DisplayName("the response never carries the password hash")
    void responseLeaksNoHash() throws Exception {
        String username = createAccount("ACTIVE");

        String response = login(username, PASSWORD).getResponse().getContentAsString();

        assertThat(response).doesNotContain("$2a$", "passwordHash", PASSWORD);
    }

    @Test
    @DisplayName("a successful login clears the failure count")
    void successClearsTheCount() throws Exception {
        String username = createAccount("ACTIVE");
        login(username, "wrong-password");
        assertThat(failedAttempts(username)).isEqualTo((short) 1);

        login(username, PASSWORD);

        assertThat(failedAttempts(username)).isZero();
    }

    // ---------------------------------------------------------------- what it refuses

    @Test
    @DisplayName("every failure answers identically, whatever the real reason")
    void failuresAreIndistinguishable() throws Exception {
        // The whole defence against using this endpoint to enumerate usernames. If these three
        // answers differed in any way, a login form would become a list of who works here.
        String active = createAccount("ACTIVE");
        String disabled = createAccount("DISABLED");

        // Everything except correlationId and timestamp, which differ per request by design and
        // carry nothing about the account.
        String wrongPassword = identifying(login(active, "wrong-password"));
        String noSuchUser = identifying(login("nobody-here-at-all", PASSWORD));
        String disabledAccount = identifying(login(disabled, PASSWORD));

        assertThat(wrongPassword)
                .contains("IDENTITY.INVALID_CREDENTIALS")
                .doesNotContain("locked", "disabled", "exist", "username or password is incorrect."
                        + " Account");
        assertThat(noSuchUser)
                .as("a missing username must not be distinguishable from a wrong password")
                .isEqualTo(wrongPassword);
        assertThat(disabledAccount)
                .as("a disabled account must not be distinguishable either")
                .isEqualTo(wrongPassword);
    }

    /** Status, error code and message — the parts of a response that could reveal anything. */
    private static String identifying(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        return result.getResponse().getStatus()
                + "|" + com.jayway.jsonpath.JsonPath.read(body, "$.code")
                + "|" + com.jayway.jsonpath.JsonPath.read(body, "$.message");
    }

    @Test
    @DisplayName("a failure is 401, and the body names no field")
    void failureIsUnauthorized() throws Exception {
        String username = createAccount("ACTIVE");

        attemptLogin(username, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("IDENTITY.INVALID_CREDENTIALS"));
    }

    @Test
    @DisplayName("a failed attempt is written to the row, so it survives a restart")
    void failuresArePersisted() throws Exception {
        String username = createAccount("ACTIVE");

        login(username, "wrong-password");
        login(username, "wrong-password");

        assertThat(failedAttempts(username))
                .as("an in-memory counter would reset every attacker's progress at each deploy")
                .isEqualTo((short) 2);
    }

    @Test
    @DisplayName("five failures lock the account, and the correct password then fails too")
    void locksAfterFiveFailures() throws Exception {
        String username = createAccount("ACTIVE");

        for (int attempt = 0; attempt < 5; attempt++) {
            login(username, "wrong-password");
        }

        String status = jdbc.queryForObject(
                "SELECT status FROM identity.account WHERE username = ?", String.class, username);
        assertThat(status).isEqualTo("LOCKED");

        attemptLogin(username, PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a disabled account is never locked, however many attempts are made")
    void disabledAccountIsNotLockable() throws Exception {
        // Otherwise watching for a lock would confirm the username exists.
        String username = createAccount("DISABLED");

        for (int attempt = 0; attempt < 8; attempt++) {
            login(username, "wrong-password");
        }

        String status = jdbc.queryForObject(
                "SELECT status FROM identity.account WHERE username = ?", String.class, username);
        assertThat(status).isEqualTo("DISABLED");
        assertThat(failedAttempts(username)).isZero();
    }

    @Test
    @DisplayName("the username is matched case-insensitively")
    void usernameIsCaseInsensitive() throws Exception {
        String username = createAccount("ACTIVE");

        attemptLogin(username.toUpperCase(java.util.Locale.ROOT), PASSWORD)
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("a blank username or password is rejected before anything is looked up")
    void rejectsEmptyInput() throws Exception {
        attemptLogin("", "").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("sign-in without a device id is refused before the password is even checked")
    void deviceIdIsRequired() throws Exception {
        // A refresh token bound to nothing is not bound. Checking it after the password would mean
        // a correct password followed by a failure, which reads to the user as a wrong password.
        String username = createAccount("ACTIVE");

        mvc.perform(loginRequest(username, PASSWORD, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY.DEVICE_ID_REQUIRED"));

        assertThat(failedAttempts(username))
                .as("a missing header is the caller's mistake, not a failed password attempt")
                .isZero();
    }

    // ---------------------------------------------------------------- the filter chain

    @Test
    @DisplayName("the public key is served without a token")
    void jwksIsPublic() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].kid").isNotEmpty())
                // The private RSA fields, by their RFC 7517 names. Any one of them here is a total
                // compromise: whoever fetches it can mint a token for any user in the system.
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist())
                .andExpect(jsonPath("$.keys[0].q").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dp").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dq").doesNotExist())
                .andExpect(jsonPath("$.keys[0].qi").doesNotExist());
    }

    @Test
    @DisplayName("a token names the key the JWKS publishes")
    void tokenMatchesPublishedKey() throws Exception {
        // What makes the endpoint useful: a second system fetches this document and can then
        // verify tokens on its own, without ever holding the ability to issue one.
        String username = createAccount("ACTIVE");
        String token = com.jayway.jsonpath.JsonPath.read(
                login(username, PASSWORD).getResponse().getContentAsString(), "$.accessToken");

        String tokenKid = com.nimbusds.jwt.SignedJWT.parse(token).getHeader().getKeyID();
        String publishedKid = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(get("/.well-known/jwks.json")).andReturn()
                        .getResponse().getContentAsString(), "$.keys[0].kid");

        assertThat(tokenKid).isEqualTo(publishedKid);
    }

    @Test
    @DisplayName("a business endpoint refuses a request with no token")
    void deniesByDefault() throws Exception {
        // Slice E1 left this open because no filter existed to satisfy it; slice F closed it.
        mvc.perform(get("/api/v1/organizations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a token this system did not issue is refused")
    void deniesAForeignToken() throws Exception {
        mvc.perform(get("/api/v1/organizations")
                        .header("Authorization", "Bearer not.a.real.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a valid token gets in")
    void acceptsAValidToken() throws Exception {
        UUID admin = com.oakebase.support.TestIdentities.superAdmin(jdbc);

        mvc.perform(get("/api/v1/organizations")
                        .header("Authorization", "Bearer "
                                + tokens.issue(
                                        com.oakebase.platform.api.security
                                                .PrincipalType.STAFF, admin)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("disabling an account denies it on the very next request")
    void revocationIsImmediate() throws Exception {
        // The reason grants are read from the database per request instead of packed into the
        // token: a dismissed employee must lose access now, not when their token expires.
        UUID admin = com.oakebase.support.TestIdentities.superAdmin(jdbc);
        String bearer = "Bearer " + tokens.issue(
                com.oakebase.platform.api.security.PrincipalType.STAFF, admin);

        mvc.perform(get("/api/v1/organizations").header("Authorization", bearer))
                .andExpect(status().isOk());

        jdbc.update("UPDATE identity.account SET status = 'DISABLED' WHERE id = ?", admin);

        int after = mvc.perform(get("/api/v1/organizations").header("Authorization", bearer))
                .andReturn().getResponse().getStatus();

        assertThat(after)
                .as("the same token, still perfectly valid, must now be refused")
                .isEqualTo(401);
    }

    @Test
    @DisplayName("actuator env and beans stay closed even though health is open")
    void actuatorIsNarrow() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());

        // 401 or 404 — either is closed. What must not happen is 200.
        assertThat(mvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus())
                .isNotEqualTo(200);
        assertThat(mvc.perform(get("/actuator/beans")).andReturn().getResponse().getStatus())
                .isNotEqualTo(200);
    }
}
