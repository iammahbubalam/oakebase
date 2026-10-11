package com.oakebase.identity;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Refresh tokens: rotation, reuse detection, device binding.
 *
 * <p>Thirty days is only defensible because of what is asserted here. Each of these is the reason a
 * stolen token is one failed request rather than a month of quiet access, and every one of them can
 * be removed without any other test noticing — which is exactly why they are written down.
 */
@DisplayName("refresh tokens")
@AutoConfigureMockMvc
class RefreshTokenIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse";
    private static final String DEVICE = "device-a";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordHasher passwords;

    @Autowired
    private TokenIssuer tokens;

    private String createAccount() {
        String username = UniqueCode.username("user");
        jdbc.update("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, ?, 'Test User')
                """, username, passwords.hash(PASSWORD));
        return username;
    }

    private String loginAs(String username, String device) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Id", device)
                        .header("User-Agent", "Samsung A12")
                        .content("""
                                {"username": "%s", "password": "%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.refreshToken");
    }

    private ResultActions refresh(String token, String device) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Id", device)
                .content("""
                        {"refreshToken": "%s"}
                        """.formatted(token)));
    }

    private String refreshOk(String token, String device) throws Exception {
        return JsonPath.read(refresh(token, device).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.refreshToken");
    }

    private long liveTokens(String username) {
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM identity.refresh_token t
                JOIN identity.account a ON a.id = t.account_id
                WHERE a.username = ? AND t.revoked_at IS NULL
                """, Long.class, username);
        return count == null ? 0 : count;
    }

    /** Moves this account's spent tokens a minute into the past — beyond the 30-second grace. */
    private void pastTheGraceWindow(String username) {
        jdbc.update("""
                UPDATE identity.refresh_token t SET revoked_at = t.revoked_at - interval '1 minute'
                FROM identity.account a
                WHERE a.id = t.account_id AND a.username = ? AND t.revoked_at IS NOT NULL
                """, username);
    }

    // ---------------------------------------------------------------- storage

    @Nested
    @DisplayName("storage")
    class Storage {

        @Test
        @DisplayName("the token is never stored — only its hash")
        void storesOnlyAHash() throws Exception {
            // A database dump must not be a set of working sessions.
            String username = createAccount();
            String token = loginAs(username, DEVICE);

            Long matching = jdbc.queryForObject(
                    "SELECT count(*) FROM identity.refresh_token WHERE token_hash = ?",
                    Long.class, token);

            assertThat(matching).as("the raw token must not appear in the table").isZero();
            assertThat(liveTokens(username)).isEqualTo(1);
        }

        @Test
        @DisplayName("the device id is stored hashed too")
        void storesTheDeviceHashed() throws Exception {
            // Not a secret, but the same table is the most attractive one in the database, and a
            // dump should yield neither a working token nor a usable device identifier.
            String username = createAccount();
            loginAs(username, DEVICE);

            Long matching = jdbc.queryForObject(
                    "SELECT count(*) FROM identity.refresh_token WHERE device_id_hash = ?",
                    Long.class, DEVICE);

            assertThat(matching).isZero();
        }

        @Test
        @DisplayName("the session records a device label for the list, and nothing more")
        void recordsADeviceLabel() throws Exception {
            String username = createAccount();
            loginAs(username, DEVICE);

            String label = jdbc.queryForObject("""
                    SELECT t.device_label FROM identity.refresh_token t
                    JOIN identity.account a ON a.id = t.account_id WHERE a.username = ?
                    """, String.class, username);

            assertThat(label).isEqualTo("Samsung A12");
        }
    }

    // ---------------------------------------------------------------- rotation

    @Nested
    @DisplayName("rotation")
    class Rotation {

        @Test
        @DisplayName("a refresh returns a new access token and a new refresh token")
        void rotates() throws Exception {
            String token = createAndLogin();

            String next = refreshOk(token, DEVICE);

            assertThat(next).isNotEqualTo(token);
        }

        @Test
        @DisplayName("the presented token is dead once the grace window has passed — refresh is single use")
        void isSingleUse() throws Exception {
            // This is what shrinks the window in which any one value is valid from thirty days to
            // the minutes between two refreshes — thirty seconds, strictly, for a retry.
            String username = createAccount();
            String token = loginAs(username, DEVICE);
            refreshOk(token, DEVICE);
            pastTheGraceWindow(username);

            refresh(token, DEVICE).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("rotation chains: each successor works in turn")
        void chains() throws Exception {
            String token = createAndLogin();

            for (int i = 0; i < 3; i++) {
                token = refreshOk(token, DEVICE);
            }

            refresh(token, DEVICE).andExpect(status().isOk());
        }

        @Test
        @DisplayName("only one token in the family is live at a time")
        void leavesOneLiveToken() throws Exception {
            String username = createAccount();
            String token = loginAs(username, DEVICE);

            refreshOk(token, DEVICE);

            assertThat(liveTokens(username))
                    .as("a rotation that left the old token live would defeat reuse detection")
                    .isEqualTo(1);
        }

        private String createAndLogin() throws Exception {
            return loginAs(createAccount(), DEVICE);
        }
    }

    // ---------------------------------------------------------------- theft

    @Nested
    @DisplayName("theft signals")
    class Theft {

        @Test
        @DisplayName("reusing a spent token revokes the entire family")
        void reuseRevokesTheFamily() throws Exception {
            // The mechanism that turns theft from thirty days of quiet access into one failed
            // request. A client that follows the protocol never presents a spent token — it
            // discarded it on receiving a successor — so the only explanation is a kept copy.
            String username = createAccount();
            String stolen = loginAs(username, DEVICE);
            String next = refreshOk(stolen, DEVICE);
            // The real client moves on — its successor is used — so a replay of the copy is theft
            // even inside the grace window.
            String live = refreshOk(next, DEVICE);

            refresh(stolen, DEVICE).andExpect(status().isUnauthorized());

            assertThat(liveTokens(username))
                    .as("every token in the chain must be revoked, not just the one presented")
                    .isZero();
            refresh(live, DEVICE)
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("a token presented from a different device revokes the entire family")
        void deviceMismatchRevokesTheFamily() throws Exception {
            // A legitimate client refreshes from the device that signed in. A different device
            // holding this family's token means the token travelled.
            String username = createAccount();
            String token = loginAs(username, DEVICE);

            refresh(token, "some-other-device").andExpect(status().isUnauthorized());

            assertThat(liveTokens(username)).isZero();
            refresh(token, DEVICE)
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("two devices are two families — one being revoked leaves the other alone")
        void familiesAreIndependent() throws Exception {
            // Otherwise losing a phone would sign the user out of the office desktop too, and a
            // theft signal on one device would look like a system-wide failure.
            String username = createAccount();
            String phone = loginAs(username, "phone");
            String desktop = loginAs(username, "desktop");

            refresh(phone, "attacker-device").andExpect(status().isUnauthorized());

            refresh(desktop, "desktop").andExpect(status().isOk());
        }

        @Test
        @DisplayName("every failure answers identically")
        void failuresAreIndistinguishable() throws Exception {
            String token = loginAs(createAccount(), DEVICE);
            refreshOk(refreshOk(token, DEVICE), DEVICE);

            String spent = code(refresh(token, DEVICE));
            String unknown = code(refresh("a-token-that-never-existed", DEVICE));
            String wrongDevice = code(refresh(loginAs(createAccount(), DEVICE), "elsewhere"));

            assertThat(unknown)
                    .as("whether a stolen token was ever real must not be discoverable")
                    .isEqualTo(spent);
            assertThat(wrongDevice).isEqualTo(spent);
        }

        private String code(ResultActions actions) throws Exception {
            return JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.code");
        }
    }

    // ---------------------------------------------------------------- grace

    @Nested
    @DisplayName("a retry within the grace window (plan 19f.2)")
    class Grace {

        @Test
        @DisplayName("a refresh whose response was lost can be retried with the same token")
        void retryAfterALostResponse() throws Exception {
            // A phone on a weak network: the server rotated, the answer never arrived, the app
            // tries again with the only token it has. Before 19f.2 this signed the user out.
            String token = loginAs(createAccount(), DEVICE);
            refreshOk(token, DEVICE); // response "lost"

            String retried = refreshOk(token, DEVICE);

            assertThat(retried).isNotEqualTo(token);
            refresh(retried, DEVICE).andExpect(status().isOk());
        }

        @Test
        @DisplayName("two tabs refreshing the same token both carry on")
        void twoTabs() throws Exception {
            String token = loginAs(createAccount(), DEVICE);

            String tabA = refreshOk(token, DEVICE);
            String tabB = refreshOk(token, DEVICE);

            refresh(tabA, DEVICE).andExpect(status().isOk());
            refresh(tabB, DEVICE).andExpect(status().isOk());
        }

        @Test
        @DisplayName("a retry from another device is still theft: the family goes")
        void otherDevice() throws Exception {
            String username = createAccount();
            String token = loginAs(username, DEVICE);
            String next = refreshOk(token, DEVICE);

            refresh(token, "some-other-device").andExpect(status().isUnauthorized());

            assertThat(liveTokens(username)).isZero();
            refresh(next, DEVICE).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("after logout the just-rotated token does not bring the session back")
        void notAfterLogout() throws Exception {
            String username = createAccount();
            String token = loginAs(username, DEVICE);
            String next = refreshOk(token, DEVICE);
            mvc.perform(post("/api/v1/auth/logout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"refreshToken": "%s"}
                                    """.formatted(next)))
                    .andExpect(status().isNoContent());

            refresh(token, DEVICE).andExpect(status().isUnauthorized());

            assertThat(liveTokens(username)).isZero();
        }

        @Test
        @DisplayName("every accepted retry is on the audit log")
        void audited() throws Exception {
            String username = createAccount();
            String token = loginAs(username, DEVICE);
            refreshOk(token, DEVICE);
            refreshOk(token, DEVICE);

            Long entries = jdbc.queryForObject("""
                    SELECT count(*) FROM platform.audit_log l
                    JOIN identity.account a ON a.id = l.entity_id
                    WHERE a.username = ? AND l.action = 'IDENTITY.REFRESH_RETRY_ACCEPTED'
                    """, Long.class, username);
            assertThat(entries).isEqualTo(1);
        }
    }

    // ---------------------------------------------------------------- revocation

    @Nested
    @DisplayName("revocation")
    class Revocation {

        @Test
        @DisplayName("logout ends the session")
        void logoutEnds() throws Exception {
            String token = loginAs(createAccount(), DEVICE);

            mvc.perform(post("/api/v1/auth/logout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"refreshToken": "%s"}
                                    """.formatted(token)))
                    .andExpect(status().isNoContent());

            refresh(token, DEVICE).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("logging out twice is not an error")
        void logoutIsIdempotent() throws Exception {
            String token = loginAs(createAccount(), DEVICE);
            String body = """
                    {"refreshToken": "%s"}
                    """.formatted(token);

            for (int i = 0; i < 2; i++) {
                mvc.perform(post("/api/v1/auth/logout")
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isNoContent());
            }
        }

        @Test
        @DisplayName("disabling an account kills its sessions on the next refresh")
        void disabledAccountCannotRefresh() throws Exception {
            // Thirty days is far too long to wait for expiry once someone has been dismissed.
            String username = createAccount();
            String token = loginAs(username, DEVICE);

            jdbc.update("UPDATE identity.account SET status = 'DISABLED' WHERE username = ?",
                    username);

            refresh(token, DEVICE).andExpect(status().isUnauthorized());
            assertThat(liveTokens(username))
                    .as("every session must go, not only the one that was presented")
                    .isZero();
        }
    }

    // ---------------------------------------------------------------- sessions

    @Nested
    @DisplayName("session list")
    class Sessions {

        @Test
        @DisplayName("lists the caller's own live sessions, and no secrets")
        void listsOwnSessions() throws Exception {
            String username = createAccount();
            loginAs(username, "phone");
            loginAs(username, "desktop");
            String access = accessTokenFor(username);

            String body = mvc.perform(org.springframework.test.web.servlet.request
                            .MockMvcRequestBuilders.get("/api/v1/me/sessions")
                            .header("Authorization", "Bearer " + access))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(3))
                    .andReturn().getResponse().getContentAsString();

            assertThat(body)
                    .as("a session list has no use for hashes, and a response is where things leak")
                    .doesNotContain("tokenHash", "deviceIdHash", "familyId", "token_hash");
        }

        @Test
        @DisplayName("exactly one session is marked current: the one the access token was minted for, also after a refresh")
        void marksTheCallersOwnSession() throws Exception {
            String username = createAccount();
            String desktop = loginAs(username, "desktop");
            String phoneLogin = mvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON).header("X-Device-Id", "phone")
                            .content("""
                                    {"username": "%s", "password": "%s"}
                                    """.formatted(username, PASSWORD)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            // A refresh rotates the token row (a new id) but not the session: the new access token
            // must still point at the phone's session.
            String refreshed = refresh(JsonPath.read(phoneLogin, "$.refreshToken"), "phone").andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            for (String access : List.of(JsonPath.<String>read(phoneLogin, "$.accessToken"),
                    JsonPath.<String>read(refreshed, "$.accessToken"))) {
                String body = mvc.perform(org.springframework.test.web.servlet.request
                                .MockMvcRequestBuilders.get("/api/v1/me/sessions")
                                .header("Authorization", "Bearer " + access))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                List<Boolean> current = JsonPath.read(body, "$[*].current");
                assertThat(current).hasSize(2).containsOnlyOnce(true);
                assertThat(JsonPath.<List<String>>read(body, "$[?(@.current == true)].id"))
                        .containsExactly(jdbc.queryForObject("""
                                SELECT t.id::text FROM identity.refresh_token t
                                JOIN identity.account a ON a.id = t.account_id
                                WHERE a.username = ? AND t.revoked_at IS NULL
                                  AND t.device_id_hash = encode(sha256('phone'::bytea), 'hex')
                                """, String.class, username));
            }
            assertThat(desktop).isNotBlank();
        }

        @Test
        @DisplayName("an access token with no session marks nothing current")
        void noSessionNoCurrent() throws Exception {
            String username = createAccount();
            loginAs(username, "phone");
            UUID account = jdbc.queryForObject("SELECT id FROM identity.account WHERE username = ?", UUID.class, username);
            String sessionless = tokens.issue(PrincipalType.STAFF, account); // no sid claim
            String body = mvc.perform(org.springframework.test.web.servlet.request
                            .MockMvcRequestBuilders.get("/api/v1/me/sessions")
                            .header("Authorization", "Bearer " + sessionless))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<List<Boolean>>read(body, "$[*].current")).doesNotContain(true);
        }

        @Test
        @DisplayName("ending another user's session is 404, not 403")
        void cannotEndSomeoneElsesSession() throws Exception {
            // A 403 would confirm the session exists (rule 15).
            String mine = createAccount();
            String theirs = createAccount();
            loginAs(theirs, "their-phone");

            UUID theirSession = jdbc.queryForObject("""
                    SELECT t.id FROM identity.refresh_token t
                    JOIN identity.account a ON a.id = t.account_id WHERE a.username = ?
                    """, UUID.class, theirs);

            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .delete("/api/v1/me/sessions/" + theirSession)
                            .header("Authorization", "Bearer " + accessTokenFor(mine)))
                    .andExpect(status().isNotFound());

            assertThat(liveTokens(theirs)).isEqualTo(1);
        }

        @Test
        @DisplayName("a user can end their own session")
        void endsOwnSession() throws Exception {
            String username = createAccount();
            loginAs(username, "lost-phone");
            String access = accessTokenFor(username);

            UUID session = jdbc.queryForObject("""
                    SELECT t.id FROM identity.refresh_token t
                    JOIN identity.account a ON a.id = t.account_id
                    WHERE a.username = ? AND t.device_label IS NOT NULL
                    ORDER BY t.issued_at LIMIT 1
                    """, UUID.class, username);

            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .delete("/api/v1/me/sessions/" + session)
                            .header("Authorization", "Bearer " + access))
                    .andExpect(status().isNoContent());
        }

        private String accessTokenFor(String username) throws Exception {
            String body = mvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Device-Id", "list-device")
                            .content("""
                                    {"username": "%s", "password": "%s"}
                                    """.formatted(username, PASSWORD)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.read(body, "$.accessToken");
        }
    }
}
