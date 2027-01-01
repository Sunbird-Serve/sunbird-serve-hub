package org.sunbird.serve.hub.verification.spi;

import java.util.regex.Pattern;

/**
 * Asynchronous method: the provider accepted the request and finishes later. From
 * {@link VerificationMethodAdapter#poll} it means the provider is still working.
 *
 * @param providerReference the provider's handle for this verification, passed back to
 *                          {@code poll}. Must not contain personal data
 */
public record Pending(String providerReference) implements InitiationResult, PollResult {

    private static final Pattern REFERENCE = Pattern.compile("^[\\x21-\\x7E]{1,256}$");

    public Pending {
        if (providerReference == null || !REFERENCE.matcher(providerReference).matches()) {
            throw new IllegalArgumentException("Provider reference must be 1 to 256 printable characters");
        }
    }
}
