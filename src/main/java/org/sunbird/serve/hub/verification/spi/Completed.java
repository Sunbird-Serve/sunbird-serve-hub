package org.sunbird.serve.hub.verification.spi;

import java.util.List;
import java.util.Objects;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;

/**
 * The method finished and established an outcome.
 *
 * @param reasonCode machine-readable reason, for example {@code REGISTRY_MATCH}; required
 * @param evidence   references to supporting evidence held by the provider; never raw payloads
 */
public record Completed(VerificationOutcome outcome, String reasonCode, List<EvidenceReference> evidence)
        implements InitiationResult, PollResult {

    public Completed {
        Objects.requireNonNull(outcome, "outcome");
        ReasonCodes.require(reasonCode);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }
}
