package org.sunbird.serve.hub.verification.spi;

import java.util.Objects;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationType;

/**
 * Input to {@link VerificationMethodAdapter#initiate}. Carries only what a method needs. The
 * assertion value is held in memory for this call and is never stored by the module.
 */
public record InitiationContext(VerificationId id, VerificationType type, String assertionValue) {

    public InitiationContext {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(assertionValue, "assertionValue");
    }

    @Override
    public String toString() {
        return "InitiationContext[id=" + id + ", type=" + type + ", assertionValue=<redacted>]";
    }
}
