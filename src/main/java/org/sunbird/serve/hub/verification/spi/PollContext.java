package org.sunbird.serve.hub.verification.spi;

import java.util.Objects;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationType;

/** Input to {@link VerificationMethodAdapter#poll}: the provider reference returned by {@link Pending}. */
public record PollContext(VerificationId id, VerificationType type, String providerReference) {

    public PollContext {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(providerReference, "providerReference");
    }
}
