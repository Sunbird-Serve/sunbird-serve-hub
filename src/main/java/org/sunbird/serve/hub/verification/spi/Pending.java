package org.sunbird.serve.hub.verification.spi;

import org.sunbird.serve.hub.verification.api.EvidenceReference;

/**
 * Asynchronous method: the provider accepted the request and finishes later. From
 * {@link VerificationMethodAdapter#poll} it means the provider is still working.
 *
 * @param providerReference the provider's handle for this verification, passed back to
 *                          {@code poll}. Same narrow format as {@link EvidenceReference}: an
 *                          opaque identifier, never personal data or provider payload
 */
public record Pending(String providerReference) implements InitiationResult, PollResult {

    public Pending {
        if (providerReference == null || !EvidenceReference.REFERENCE.matcher(providerReference).matches()) {
            throw new IllegalArgumentException(
                    "Provider reference must be 1 to 128 letters, digits or . _ : - characters");
        }
    }
}
