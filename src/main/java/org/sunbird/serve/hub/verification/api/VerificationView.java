package org.sunbird.serve.hub.verification.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Read-only view of a verification request, visible only to the consumer that created it. It never
 * contains the assertion value, challenge data or provider payloads.
 *
 * @param outcome           present only when {@code status} is {@code COMPLETED}
 * @param outcomeReason     machine-readable reason for the outcome, for example
 *                          {@code ATTEMPTS_EXHAUSTED}; may be empty
 * @param evidence          evidence references supporting the outcome; empty unless completed
 * @param attemptsRemaining for an issued challenge, the responses still allowed; otherwise empty
 * @param completedAt       when the outcome was established. An outcome describes that moment
 *                          only; it has no validity period of its own
 */
public record VerificationView(
        VerificationId id,
        SubjectRef subject,
        VerificationType type,
        VerificationMethod method,
        VerificationStatus status,
        Awaiting awaiting,
        Optional<VerificationOutcome> outcome,
        Optional<String> outcomeReason,
        List<EvidenceReference> evidence,
        Optional<Integer> attemptsRemaining,
        Instant createdAt,
        Instant updatedAt,
        Optional<Instant> completedAt,
        Instant expiresAt) {

    public VerificationView {
        evidence = List.copyOf(evidence);
    }

    public boolean hasOutcome(VerificationOutcome expected) {
        return outcome.filter(expected::equals).isPresent();
    }
}
