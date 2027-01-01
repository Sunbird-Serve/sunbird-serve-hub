package org.sunbird.serve.hub.verification.internal;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keyed one-way digests (HMAC-SHA256, lower-case hex). Used so that assertion values and challenge
 * secrets are never stored in plaintext, while still allowing the module to check that a later
 * value is exactly the same. A keyed HMAC is used instead of a plain hash because contact values
 * such as mobile numbers have too little entropy to resist brute force.
 *
 * <p>Each input part is length-prefixed and each digest has its own domain label, so different
 * inputs cannot produce the same digest by concatenation.
 */
final class Digests {

    static final int MIN_KEY_BYTES = 32;
    private static final String ALGORITHM = "HmacSHA256";
    private static final HexFormat HEX = HexFormat.of();

    private final SecretKeySpec key;
    private final String keyId;

    Digests(byte[] key, String keyId) {
        if (key == null || key.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException("Digest key must be at least " + MIN_KEY_BYTES + " bytes");
        }
        this.key = new SecretKeySpec(key.clone(), ALGORITHM);
        this.keyId = keyId;
    }

    String keyId() {
        return keyId;
    }

    String assertion(String type, String value) {
        return hmac("assertion", type, value);
    }

    /** Bound to one request: the same secret for two requests gives two different digests. */
    String challenge(UUID requestId, String secret) {
        return hmac("challenge", requestId.toString(), secret);
    }

    /**
     * Fixed-label HMAC that identifies the key without revealing it. Stored per key ID so that
     * every instance and restart can prove it uses the same key.
     */
    String keyCheck() {
        return hmac("key-check", keyId);
    }

    String fingerprint(String type, String subjectNamespace, String subjectId, String assertionDigest,
            String acceptableMethods) {
        return hmac("request", type, subjectNamespace, subjectId, assertionDigest, acceptableMethods);
    }

    /** Constant-time comparison of two hex digests. */
    static boolean same(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }

    private String hmac(String domain, String... parts) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            update(mac, domain);
            for (String part : parts) {
                update(mac, part);
            }
            return HEX.formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    private static void update(Mac mac, String part) {
        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
        mac.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
        mac.update(bytes);
    }

    @Override
    public String toString() {
        return "Digests[keyId=" + keyId + ", key=<redacted>]";
    }
}
