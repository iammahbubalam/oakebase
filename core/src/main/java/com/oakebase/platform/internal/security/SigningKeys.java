package com.oakebase.platform.internal.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.Map;

/**
 * The RSA key pair that signs access tokens, loaded once at startup.
 *
 * <p><strong>This class never generates a key.</strong> Generation lives in {@code make jwt-keygen}
 * and nowhere else. The tempting alternative — generate one in development, require the environment
 * variable in production — needs a profile check to separate the two, and a wrong profile check
 * means production quietly signs with a self-generated key that changes on every restart: every
 * user in the field logged out at each deploy, with no error anywhere to explain it. Code that
 * cannot generate a key has no such check to get wrong.
 *
 * <p>An absent or unusable key stops startup, in every profile. Rule 14, and the previous
 * codebase's {@code CRIT-3}. Tests supply a key pair they build themselves, so the suite needs no
 * environment and no key on disk.
 *
 * <p>Only the private key is configured. The public half is derived from it — an RSA private key in
 * PKCS#8 form carries the modulus and public exponent — so there is no second value to configure,
 * and therefore no way for the two to disagree.
 */
@Component
public class SigningKeys {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

    private static final String MISSING_KEY = """
            No JWT signing key. Set JWT_PRIVATE_KEY in the environment.

            Generate one with:

                make jwt-keygen

            There is deliberately no default: a signing key with a fallback value is a published \
            one, and anyone holding it can mint a token for any user. Refusing to start is the \
            correct behaviour, not a misconfiguration.""";

    private final RSAKey keyPair;

    SigningKeys(JwtProperties properties) {
        this.keyPair = load(properties.privateKey());
        log.info("JWT signing key loaded: RS256, kid={}", keyPair.getKeyID());
    }

    private static RSAKey load(String pem) {
        if (pem == null || pem.isBlank()) {
            throw new IllegalStateException(MISSING_KEY);
        }
        try {
            RSAPrivateCrtKey privateKey = readPrivateKey(pem);
            RSAPublicKey publicKey = derivePublicKey(privateKey);

            if (publicKey.getModulus().bitLength() < 2048) {
                throw new IllegalStateException(
                        "JWT signing key is only " + publicKey.getModulus().bitLength()
                                + " bits. RSA below 2048 is not considered secure; regenerate "
                                + "with `make jwt-keygen`.");
            }

            // RFC 7638 thumbprint rather than a configured name: it is derived from the key itself,
            // so it is identical on every instance and across restarts, and two different keys can
            // never collide on one id. A hand-picked kid can be copied onto the wrong key.
            return new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .keyIDFromThumbprint()
                    .build();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            // The message deliberately says nothing about the value itself — this is thrown at
            // startup, where the log may be shipped somewhere less protected than the environment.
            throw new IllegalStateException(
                    "JWT_PRIVATE_KEY is not a readable PKCS#8 RSA private key. It must be the PEM "
                            + "produced by `make jwt-keygen`, beginning '-----BEGIN PRIVATE KEY-----'.",
                    e);
        }
    }

    private static RSAPrivateCrtKey readPrivateKey(String pem) throws Exception {
        String base64 = pem
                .replace("\\n", "")
                .replace("\\", "")
                .replace("\"", "")
                .replace("'", "")
                .replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "")
                .replaceAll("\\s", "");

        byte[] der = Base64.getDecoder().decode(base64);
        var key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));

        if (!(key instanceof RSAPrivateCrtKey crtKey)) {
            // A plain RSAPrivateKey has no public exponent, so the public half cannot be derived.
            // openssl produces CRT form; anything else was built by a different tool.
            throw new IllegalStateException(
                    "JWT_PRIVATE_KEY is an RSA key without CRT parameters, so the public key "
                            + "cannot be derived from it. Regenerate with `make jwt-keygen`.");
        }
        return crtKey;
    }

    private static RSAPublicKey derivePublicKey(RSAPrivateCrtKey privateKey) throws Exception {
        RSAPublicKeySpec spec =
                new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent());
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
    }

    /** The full pair, private material included. Only {@code TokenIssuer} should need this. */
    RSAKey signingKey() {
        return keyPair;
    }

    /** Identifies which key signed a token. Present from day one so rotation needs no flag day. */
    public String keyId() {
        return keyPair.getKeyID();
    }

    /**
     * The JWKS document, <strong>public halves only</strong>.
     *
     * <p>{@link JWKSet#toJSONObject()} defaults to the public view, and {@code RSAKey.toPublicJWK()}
     * is applied first as well: the private exponent must never leave this process, and relying on
     * one library default to ensure that is thinner than it should be for the cost of a method call.
     * {@code JwksControllerIT} asserts the response carries no private field.
     */
    public Map<String, Object> publicJwks() {
        return new JWKSet(keyPair.toPublicJWK()).toJSONObject();
    }
}
