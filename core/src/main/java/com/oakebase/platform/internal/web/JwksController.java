package com.oakebase.platform.internal.web;

import com.oakebase.platform.internal.security.SigningKeys;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Publishes the public half of the signing key, in standard JWKS form.
 *
 * <p>This endpoint is the entire reason access tokens are signed with RS256 rather than a shared
 * secret. With a shared secret, whatever can verify a token can also mint one for any user; with a
 * key pair, a second system — the online store, or a proxy filtering requests in front of this one
 * — can check that a token is genuine while being unable to issue one. Without this endpoint that
 * second system cannot verify at all, and RS256 would be strictly worse than HMAC: slower, larger
 * tokens, more to manage, no benefit.
 *
 * <p>Unauthenticated on purpose. A public key is published material: it verifies signatures and
 * cannot produce them. Requiring a credential to fetch it would mean every verifier needs a
 * credential of its own, which is the coupling this design exists to remove.
 *
 * <p>Not under {@code /api/v1}. {@code /.well-known/} is where RFC 8615 says a client looks, and a
 * library configured with an issuer will find it there without being told.
 */
@RestController
class JwksController {

    private final SigningKeys keys;

    JwksController(SigningKeys keys) {
        this.keys = keys;
    }

    @GetMapping("/.well-known/jwks.json")
    Map<String, Object> jwks() {
        // Public halves only — SigningKeys.publicJwks strips private material before it gets here.
        return keys.publicJwks();
    }
}
