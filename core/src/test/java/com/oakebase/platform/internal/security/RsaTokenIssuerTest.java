package com.oakebase.platform.internal.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.TestKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Signing and verifying access tokens.
 *
 * <p>Most of this class is forgery attempts. A token issuer that only proves it can verify its own
 * tokens has proved nothing worth knowing — the interesting question is what it <em>refuses</em>,
 * and two of the cases below are real, named attacks that have taken down production systems.
 *
 * <p>In the production package because the issuer is constructed by Spring alone.
 */
@DisplayName("RSA token issuer")
class RsaTokenIssuerTest {

    private static final String PEM = TestKeys.privateKeyPem();
    private static final String ISSUER = "oakebase";

    private static SigningKeys keys(String pem) {
        return new SigningKeys(new JwtProperties(pem, ISSUER, Duration.ofMinutes(15)));
    }

    private static RsaTokenIssuer issuer(String pem, Duration ttl) {
        return new RsaTokenIssuer(keys(pem), new JwtProperties(pem, ISSUER, ttl));
    }

    private static RsaTokenIssuer issuer() {
        return issuer(PEM, Duration.ofMinutes(15));
    }

    /** Signs an arbitrary claim set with the real key, to attack one field at a time. */
    private static String signed(JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keys(PEM).keyId()).build(),
                claims);
        jwt.sign(new RSASSASigner(keys(PEM).signingKey()));
        return jwt.serialize();
    }

    private static JWTClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .claim("typ", "access")
                .claim("rlm", "STAFF")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(15))));
    }

    @Nested
    @DisplayName("issuing")
    class Issuing {

        @Test
        @DisplayName("a token it issued verifies back to the same account")
        void roundTrips() {
            RsaTokenIssuer issuer = issuer();
            UUID accountId = UUID.randomUUID();

            var principal = issuer.verify(issuer.issue(PrincipalType.STAFF, accountId));

            assertThat(principal.id()).isEqualTo(accountId);
            assertThat(principal.type()).isEqualTo(PrincipalType.STAFF);
        }

        @Test
        @DisplayName("names the key that signed it, so rotation needs no flag day")
        void carriesKeyId() throws Exception {
            String token = issuer().issue(PrincipalType.STAFF, UUID.randomUUID());

            assertThat(SignedJWT.parse(token).getHeader().getKeyID())
                    .isEqualTo(keys(PEM).keyId());
        }

        @Test
        @DisplayName("is signed with RS256, not a shared secret")
        void isRs256() throws Exception {
            String token = issuer().issue(PrincipalType.STAFF, UUID.randomUUID());

            assertThat(SignedJWT.parse(token).getHeader().getAlgorithm())
                    .isEqualTo(JWSAlgorithm.RS256);
        }

        @Test
        @DisplayName("carries who, and nothing about what they may do")
        void carriesNoAuthority() throws Exception {
            // If permissions travelled in the token they would survive until it expired, so a
            // dismissed employee would keep them. Grants are read from the database per request.
            String token = issuer().issue(PrincipalType.STAFF, UUID.randomUUID());
            var claims = SignedJWT.parse(token).getJWTClaimsSet().getClaims();

            assertThat(claims.keySet())
                    .doesNotContain("roles", "permissions", "scopes", "authorities", "grants");
        }

        @Test
        @DisplayName("two tokens for the same account differ, so one can be named in an audit entry")
        void isUniquePerIssue() {
            RsaTokenIssuer issuer = issuer();
            UUID accountId = UUID.randomUUID();

            assertThat(issuer.issue(PrincipalType.STAFF, accountId)).isNotEqualTo(issuer.issue(PrincipalType.STAFF, accountId));
        }
    }

    @Nested
    @DisplayName("forgeries")
    class Forgeries {

        /**
         * The {@code alg: none} attack. A JWT header is attacker-controlled, and a verifier that
         * reads the algorithm from it can be told there is no signature to check. Historically this
         * emptied accounts on several platforms at once, because most libraries honoured it.
         */
        @Test
        @DisplayName("rejects an unsigned token claiming alg: none")
        void rejectsAlgNone() {
            String forged = new PlainJWT(validClaims().build()).serialize();

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.UNAUTHENTICATED);
        }

        /**
         * Algorithm confusion, and the attack that specifically threatens <em>this</em> design. The
         * public key is published at {@code /.well-known/jwks.json}, so anyone can fetch it. If the
         * verifier honoured a header saying {@code HS256}, it would use that public key as an HMAC
         * secret — and the attacker, holding the same public key, can compute that HMAC. Publishing
         * the public key would then be handing out the ability to mint tokens for any user.
         */
        @Test
        @DisplayName("rejects HS256 signed with the published public key")
        void rejectsAlgorithmConfusion() throws Exception {
            byte[] publicKeyBytes = keys(PEM).signingKey().toRSAPublicKey().getEncoded();

            SignedJWT forged = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.HS256).build(),
                    validClaims().build());
            forged.sign(new MACSigner(publicKeyBytes));

            assertThatThrownBy(() -> issuer().verify(forged.serialize()))
                    .as("the public key is published; treating it as an HMAC secret would let "
                            + "anyone mint a token for any user")
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a token signed with a different key")
        void rejectsWrongKey() {
            String otherPem = TestKeys.otherPrivateKeyPem();
            String foreign = issuer(otherPem, Duration.ofMinutes(15)).issue(PrincipalType.STAFF, UUID.randomUUID());

            assertThatThrownBy(() -> issuer().verify(foreign))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a tampered payload")
        void rejectsTampering() {
            String token = issuer().issue(PrincipalType.STAFF, UUID.randomUUID());
            String[] parts = token.split("\\.");

            String swapped = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    new String(Base64.getUrlDecoder().decode(parts[1]))
                            .replaceFirst("\"sub\":\"[^\"]+\"",
                                    "\"sub\":\"" + UUID.randomUUID() + "\"")
                            .getBytes());

            assertThatThrownBy(() -> issuer().verify(parts[0] + "." + swapped + "." + parts[2]))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects an expired token")
        void rejectsExpired() {
            // A negative TTL issues one that was already dead when it was signed.
            String expired = issuer(PEM, Duration.ofMinutes(-120)).issue(PrincipalType.STAFF, UUID.randomUUID());

            assertThatThrownBy(() -> issuer().verify(expired))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a token issued in the future")
        void rejectsFutureIssue() throws Exception {
            Instant later = Instant.now().plus(Duration.ofHours(2));
            String forged = signed(validClaims()
                    .issueTime(Date.from(later))
                    .expirationTime(Date.from(later.plus(Duration.ofMinutes(15))))
                    .build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a token minted by a different issuer")
        void rejectsForeignIssuer() throws Exception {
            String forged = signed(validClaims().issuer("someone-elses-system").build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a refresh token presented as an access token")
        void rejectsWrongTokenType() throws Exception {
            // Slice E2 introduces refresh tokens. The `typ` check exists now so that when it does,
            // a long-lived refresh token cannot be sent straight to an authenticated endpoint.
            String forged = signed(validClaims().claim("typ", "refresh").build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a realm this build does not know")
        void rejectsUnknownRealm() throws Exception {
            // A realm must never fall back to a default. Resolving an unknown one as STAFF would
            // hand a customer, or a token minted for a realm added later, a staff account's grants.
            String forged = signed(validClaims().claim("rlm", "ROOT").build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a token carrying no realm at all")
        void rejectsMissingRealm() throws Exception {
            String forged = signed(validClaims().claim("rlm", null).build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects a token with no expiry at all")
        void rejectsMissingExpiry() throws Exception {
            String forged = signed(validClaims().expirationTime(null).build());

            assertThatThrownBy(() -> issuer().verify(forged))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("rejects nonsense rather than throwing something the API cannot map")
        void rejectsGarbage() {
            RsaTokenIssuer issuer = issuer();

            for (String garbage : new String[] {"", "   ", "not.a.token", "a.b", "....", "null"}) {
                assertThatThrownBy(() -> issuer.verify(garbage))
                        .as("input %s", garbage)
                        .isInstanceOf(DomainException.class);
            }
        }
    }
}
