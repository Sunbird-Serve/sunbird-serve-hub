package org.sunbird.serve.hub.verification.api;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifier of a verification request. Random, not guessable, and <b>not</b> an authorisation:
 * a request is only visible to the consumer that created it.
 */
public record VerificationId(UUID value) {

    public VerificationId {
        Objects.requireNonNull(value, "value");
    }

    public static VerificationId random() {
        return new VerificationId(UUID.randomUUID());
    }

    public static VerificationId parse(String value) {
        try {
            return new VerificationId(UUID.fromString(value));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("Invalid verification id");
        }
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
