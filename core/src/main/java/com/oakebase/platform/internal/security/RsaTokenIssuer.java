package com.oakebase.platform.internal.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthenticatedPrincipal;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/**
 * Signs and verifies access tokens. RS256, always.
 *
 * <p>An access token says only <em>who</em> the caller is. It carries no roles, no permissions and
 * no scopes, because a token is a snapshot and authorization is not: a dismissed employee whose
 * permissions travelled inside their token would keep them until it expired. Grants are resolved
 * from the database on every request instead, which is what makes revocation immediate.
 *
 * <p>Verification pins the algorithm to RS256 rather than trusting the token's own header. Two
 * well-known attacks live in that header: {@code alg: none} asks the verifier to skip the check
 * entirely, and {@code alg: HS256} asks it to treat the <em>public</em> key as an HMAC secret — and
 * that public key is published at {@code /.well-known/jwks.json}, so anyone could then mint a token
 * for any user. {@code RsaTokenIssuerTest} performs both attacks and asserts they are refused.
 *
 * <p><strong>The explicit pin is redundant today, deliberately.</strong> Nimbus already refuses
 * both on its own: {@code RSASSAVerifier} rejects a non-RSA algorithm, and {@code SignedJWT.parse}
 * rejects an unsigned token. Deleting the pin leaves every test green — checked, by deleting it.
 * It stays because the protection would otherwise rest entirely on which verifier this method
 * happens to construct, and replacing {@code RSASSAVerifier} with a factory that picks a verifier
 * from the header is a one-line change that reads like a simplification. The pin makes that change
 * fail loudly rather than silently reopen the attack.
 */
@Component
class RsaTokenIssuer implements TokenIssuer {

    /** The {@code typ} claim. A refresh token presented as an access token must not be accepted. */
    private static final String ACCESS = "access";

    /**
     * The realm claim. Named {@code rlm} rather than reusing {@code typ}, which already means
     * access-versus-refresh: one claim carrying two unrelated meanings is how a refresh token for a
     * customer eventually satisfies a check written for a staff access token.
     */
    private static final String REALM = "rlm";
    /** The sign-in session (refresh family) the token was minted for; absent when there is none. */
    private static final String SESSION = "sid";

    /**
     * How much clock skew between this system and a verifier is tolerated. Sixty seconds is the
     * conventional allowance; larger would extend the life of every token by that much.
     */
    private static final Duration MAX_CLOCK_SKEW = Duration.ofSeconds(60);

    private final SigningKeys keys;
    private final String issuer;
    private final Duration accessTtl;

    RsaTokenIssuer(SigningKeys keys, JwtProperties properties) {
        this.keys = keys;
        this.issuer = properties.issuer();
        this.accessTtl = properties.accessTtl();
    }

    /**
     * @param accountId becomes the {@code sub} claim — the only identity the token carries
     * @return a signed compact JWT
     */
    @Override
    public String issue(PrincipalType type, UUID principalId) {
        return issue(type, principalId, null);
    }

    @Override
    public String issue(PrincipalType type, UUID principalId, @Nullable UUID sessionId) {
        // Checked rather than left to fail on `principalId.toString()` below: an unchecked null
        // here would surface as a defect deep in claim construction, and a token's subject is the
        // one thing it exists to carry.
        Objects.requireNonNull(type, "principal type");
        Objects.requireNonNull(principalId, "principalId");

        Instant now = Instant.now();

        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(principalId.toString())
                .issuer(issuer)
                .claim("typ", ACCESS)
                .claim(REALM, type.name())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(accessTtl)))
                // A unique id per token, so a specific token can be named in an audit entry
                // without the audit log storing the token itself.
                .jwtID(UUID.randomUUID().toString());
        if (sessionId != null) {
            // The sign-in session this token was minted for (the refresh family). Lets "my
            // sessions" mark the caller's own; authorises nothing.
            builder.claim(SESSION, sessionId.toString());
        }
        JWTClaimsSet claims = builder.build();

        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(keys.keyId())
                .type(JOSEObjectType.JWT)
                .build();

        try {
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner(keys.signingKey()));
            return jwt.serialize();
        } catch (JOSEException e) {
            // Narrowed from `Exception`: signing fails for one reason, and a broad catch would
            // relabel any other bug in this block as a key problem. Startup already proved the key
            // is usable, so reaching here at all means something is badly wrong.
            throw new IllegalStateException("could not sign an access token", e);
        }
    }

    /**
     * @return the account the token identifies
     * @throws DomainException {@code COMMON.UNAUTHENTICATED} for every failure — a malformed token,
     *         a wrong signature, an expired one and a refresh token used as an access token all
     *         produce the identical error. Distinguishing them would tell an attacker which part of
     *         a forgery to correct.
     */
    @Override
    public AuthenticatedPrincipal verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);

            // Pinned, not read from the token. See the class comment: trusting the header here is
            // the alg:none and RS256->HS256 confusion attack.
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm())) {
                throw unauthenticated();
            }
            if (!jwt.verify(new RSASSAVerifier(keys.signingKey().toRSAPublicKey()))) {
                throw unauthenticated();
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();

            if (!issuer.equals(claims.getIssuer()) || !ACCESS.equals(claims.getClaim("typ"))) {
                throw unauthenticated();
            }

            Instant now = Instant.now();
            Date expiry = claims.getExpirationTime();
            if (expiry == null || expiry.toInstant().plus(MAX_CLOCK_SKEW).isBefore(now)) {
                throw unauthenticated();
            }
            Date issuedAt = claims.getIssueTime();
            // A token issued in the future is either a clock problem or a forgery attempt.
            if (issuedAt == null || issuedAt.toInstant().minus(MAX_CLOCK_SKEW).isAfter(now)) {
                throw unauthenticated();
            }

            // valueOf throws on an unknown realm, which the catch below turns into a denial.
            // A realm this build does not know must never resolve to a default.
            PrincipalType realm = PrincipalType.valueOf(
                    String.valueOf(claims.getClaim(REALM)));

            Object session = claims.getClaim(SESSION);
            return new AuthenticatedPrincipal(realm, UUID.fromString(claims.getSubject()),
                    session == null ? null : UUID.fromString(session.toString()));
        } catch (DomainException e) {
            throw e;
        } catch (Exception e) {
            // Broad on purpose, and the one place in this class where that is right: verification
            // must fail closed. A parse failure, a subject that is not a UUID, an unknown realm and
            // an outright bug in this method all end the same way — the caller is not authenticated.
            // The cost is that a defect here hides as a 401 rather than surfacing as a 500, which is
            // the correct trade for a security check and the wrong one anywhere else.
            throw unauthenticated();
        }
    }

    private static DomainException unauthenticated() {
        return new DomainException(CommonError.UNAUTHENTICATED, "Invalid or expired access token.");
    }
}
