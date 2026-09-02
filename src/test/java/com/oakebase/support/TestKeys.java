package com.oakebase.support;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

/**
 * An RSA key pair for tests, generated in memory.
 *
 * <p>There is deliberately no key checked into the repository and none on disk. A test key in a
 * repository is a real key to whoever finds it, and history has a way of outliving the intention
 * that put it there. Generated once per JVM because RSA-2048 generation costs a few hundred
 * milliseconds and every integration test needs one.
 */
public final class TestKeys {

    private static final KeyPair PAIR = generate();

    private TestKeys() {
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("could not generate a test key pair", e);
        }
    }

    /** PKCS#8 PEM, in the same shape {@code make jwt-keygen} produces. */
    public static String privateKeyPem() {
        return pem(PAIR);
    }

    /** A second, unrelated key — for asserting that a token signed elsewhere is rejected. */
    public static String otherPrivateKeyPem() {
        return pem(generate());
    }

    private static String pem(KeyPair pair) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes())
                .encodeToString(pair.getPrivate().getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----";
    }
}
