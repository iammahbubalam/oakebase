package com.oakebase.platform.internal.security;

import com.oakebase.support.TestKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Loading the signing key — the point at which a misconfigured deployment must stop, loudly.
 *
 * <p>In the production package because {@code SigningKeys} is constructed by Spring alone and its
 * constructor is package-private. Widening it so a test in a neater package could reach it would
 * make the key loadable from anywhere, which is the opposite of the point.
 */
@DisplayName("signing keys")
class SigningKeysTest {

    private static SigningKeys load(String pem) {
        return new SigningKeys(new JwtProperties(pem, "oakebase", Duration.ofMinutes(15)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\n"})
    @DisplayName("refuses to start with no key, and says how to make one")
    void refusesWithoutAKey(String pem) {
        // Rule 14. A signing key with a fallback value is a published one, so there is no default
        // to fall back to and the only correct behaviour is to stop.
        assertThatThrownBy(() -> load(pem))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_PRIVATE_KEY")
                .hasMessageContaining("make jwt-keygen");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not a pem at all",
            "-----BEGIN PRIVATE KEY-----\nZm9v\n-----END PRIVATE KEY-----",
            "-----BEGIN RSA PRIVATE KEY-----\nZm9v\n-----END RSA PRIVATE KEY-----"
    })
    @DisplayName("refuses a key it cannot read, rather than starting with a broken one")
    void refusesMalformed(String pem) {
        assertThatThrownBy(() -> load(pem)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("the failure message never contains the key material")
    void failureLeaksNothing() {
        // Thrown at startup, where the log is often shipped somewhere less protected than the
        // environment variable it came from.
        String pem = TestKeys.privateKeyPem().replace("BEGIN", "BEGAN");

        assertThatThrownBy(() -> load(pem))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContainingAny(pem.substring(60, 120));
    }

    @Test
    @DisplayName("refuses an RSA key below 2048 bits")
    void refusesWeakKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes())
                .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----";

        assertThatThrownBy(() -> load(pem))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1024");
    }

    @Test
    @DisplayName("accepts the one-line escaped form that .env holds")
    void acceptsEscapedNewlines() {
        // `make jwt-keygen` emits literal backslash-n so a PEM survives a single .env line. If this
        // stopped working, every deployment would fail at startup with a parse error.
        String oneLine = TestKeys.privateKeyPem().replace("\n", "\\n");

        assertThat(load(oneLine).keyId()).isNotBlank();
    }

    @Test
    @DisplayName("accepts double-escaped newlines and quoted env values produced by deployment runners")
    void acceptsDoubleEscapedAndQuoted() {
        String doubleEscaped = "\"" + TestKeys.privateKeyPem().replace("\n", "\\\\n") + "\"";

        assertThat(load(doubleEscaped).keyId()).isNotBlank();
    }

    @Test
    @DisplayName("the key id is derived from the key, so it is stable across restarts")
    void keyIdIsAThumbprint() {
        // Two loads of the same key must agree, or a verifier caching the JWKS would reject
        // perfectly good tokens after a redeploy.
        String pem = TestKeys.privateKeyPem();

        assertThat(load(pem).keyId()).isEqualTo(load(pem).keyId());
    }

    @Test
    @DisplayName("two different keys never share a key id")
    void keyIdIsUnique() {
        assertThat(load(TestKeys.privateKeyPem()).keyId())
                .isNotEqualTo(load(TestKeys.otherPrivateKeyPem()).keyId());
    }

    /**
     * The single most important assertion in this class, and it is asserted against the parsed
     * structure rather than against {@code toString()}. An earlier version of this test matched
     * quoted field names in the string form — but {@code toJSONObject()} returns a {@code Map},
     * whose {@code toString()} has no quotes, so the check could never have failed. A security
     * assertion that cannot fail is worse than none: it reads as protection in review.
     */
    @Test
    @DisplayName("the published JWKS carries no private material")
    void jwksIsPublicOnly() {
        Map<String, Object> jwks = load(TestKeys.privateKeyPem()).publicJwks();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> keys = (List<Map<String, Object>>) jwks.get("keys");

        assertThat(keys).as("the document must actually contain a key").hasSize(1);

        Map<String, Object> jwk = keys.getFirst();

        // RFC 7517 names the RSA private fields d, p, q, dp, dq and qi. Any one of them here hands
        // an attacker the ability to mint a token for any user in the system.
        assertThat(jwk.keySet())
                .as("a private field in the published JWKS is a total compromise, not a leak")
                .doesNotContain("d", "p", "q", "dp", "dq", "qi");

        // And the public half must be present, or no verifier can use the document at all.
        assertThat(jwk).containsEntry("kty", "RSA").containsEntry("use", "sig");
        assertThat(jwk).containsKeys("n", "e", "kid");
    }
}
