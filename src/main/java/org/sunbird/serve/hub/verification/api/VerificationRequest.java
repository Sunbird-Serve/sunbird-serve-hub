package org.sunbird.serve.hub.verification.api;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A consumer's request to establish one assertion about one subject.
 *
 * @param subject            opaque, namespaced reference to what the verification is about
 * @param type               what is to be verified
 * @param assertionValue     the exact value to verify, for example the mobile number. Passed to the
 *                           method adapter in memory; only a keyed digest is stored, so the value is
 *                           needed again to retry initiation or to check an outcome
 *                           ({@link ConsumerVerifications#isVerified}). Compared exactly: consumers
 *                           normalise values before requesting
 * @param idempotencyKey     required; unique per consumer. Repeating a request with the same key
 *                           and the same parameters returns the existing request without side
 *                           effects. The same key with different parameters is rejected
 * @param acceptableMethods  optional constraint: only these methods may be used. Empty means any
 *                           method configured for the type. A request is rejected, never downgraded,
 *                           when no configured method is acceptable
 */
public record VerificationRequest(
        SubjectRef subject,
        VerificationType type,
        String assertionValue,
        String idempotencyKey,
        Set<VerificationMethod> acceptableMethods) {

    public static final int MAX_ASSERTION_LENGTH = 512;
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    public VerificationRequest {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(type, "type");
        if (assertionValue == null || assertionValue.isBlank() || assertionValue.length() > MAX_ASSERTION_LENGTH) {
            throw new IllegalArgumentException("Assertion value must be 1 to " + MAX_ASSERTION_LENGTH + " characters");
        }
        Codes.require(idempotencyKey, IDEMPOTENCY_KEY, "idempotency key");
        acceptableMethods = acceptableMethods == null ? Set.of() : Set.copyOf(acceptableMethods);
    }

    public VerificationRequest(SubjectRef subject, VerificationType type, String assertionValue,
            String idempotencyKey) {
        this(subject, type, assertionValue, idempotencyKey, Set.of());
    }

    @Override
    public String toString() {
        return "VerificationRequest[subject=" + subject + ", type=" + type + ", assertionValue=<redacted>, "
                + "idempotencyKey=" + idempotencyKey + ", acceptableMethods=" + acceptableMethods + "]";
    }
}
