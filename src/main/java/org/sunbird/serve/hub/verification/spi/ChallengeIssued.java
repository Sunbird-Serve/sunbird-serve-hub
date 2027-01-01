package org.sunbird.serve.hub.verification.spi;

/**
 * Interactive method: a challenge secret (for example a one-time code) was delivered to the subject.
 *
 * <p>The module keeps only a keyed HMAC of the secret, compares responses against it in constant
 * time, and counts attempts. The plaintext secret is never stored or logged; the adapter must not
 * keep it either.
 */
public record ChallengeIssued(String secret) implements InitiationResult {

    public static final int MAX_SECRET_LENGTH = 256;

    public ChallengeIssued {
        if (secret == null || secret.isEmpty() || secret.length() > MAX_SECRET_LENGTH) {
            throw new IllegalArgumentException("Challenge secret must be 1 to " + MAX_SECRET_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        return "ChallengeIssued[secret=<redacted>]";
    }
}
