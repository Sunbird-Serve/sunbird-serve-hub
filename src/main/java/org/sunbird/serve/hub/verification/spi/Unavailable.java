package org.sunbird.serve.hub.verification.spi;

/**
 * The provider could not be reached or failed. This is not an outcome: the request stays
 * {@code REQUESTED} (initiation) or {@code IN_PROGRESS} (poll) and can be retried.
 *
 * @param reasonCode machine-readable reason, for example {@code PROVIDER_TIMEOUT}
 */
public record Unavailable(String reasonCode) implements InitiationResult, PollResult {

    public Unavailable {
        ReasonCodes.require(reasonCode);
    }
}
