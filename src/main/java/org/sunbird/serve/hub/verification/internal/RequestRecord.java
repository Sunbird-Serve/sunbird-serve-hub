package org.sunbird.serve.hub.verification.internal;

import java.time.Instant;
import java.util.UUID;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationStatus;

/**
 * One row of {@code verification_request}. Immutable: every change returns a new record and checks
 * the transition against {@link Lifecycle}. Never leaves the module.
 *
 * <p>Every transition drops the initiation claim, and every transition that does not keep the
 * request waiting for a response drops the challenge digest. So a terminal record never holds
 * either, whether it completed, expired or was cancelled. The database enforces the same rule.
 */
record RequestRecord(
        UUID id,
        String consumerId,
        String idempotencyKey,
        String fingerprint,
        String subjectNamespace,
        String subjectId,
        String type,
        String assertionDigest,
        String digestKeyId,
        String method,
        VerificationStatus status,
        VerificationOutcome outcome,
        String outcomeReason,
        String challengeDigest,
        int failedAttempts,
        Integer maxAttempts,
        String providerReference,
        UUID initiationToken,
        Instant initiationLeaseUntil,
        String correlationId,
        long version,
        Instant createdAt,
        Instant updatedAt,
        Instant initiatedAt,
        Instant completedAt,
        Instant endedAt,
        Instant expiresAt) {

    /** A new request, already claimed for initiation by its creator. */
    static RequestRecord created(UUID id, String consumerId, String idempotencyKey, String fingerprint,
            String subjectNamespace, String subjectId, String type, String assertionDigest, String digestKeyId,
            String method, String correlationId, UUID initiationToken, Instant leaseUntil, Instant now,
            Instant expiresAt) {
        return new RequestRecord(id, consumerId, idempotencyKey, fingerprint, subjectNamespace, subjectId, type,
                assertionDigest, digestKeyId, method, VerificationStatus.REQUESTED, null, null, null, 0, null, null,
                initiationToken, leaseUntil, correlationId, 0, now, now, null, null, null, expiresAt);
    }

    boolean isExpiredAt(Instant now) {
        return !status.isTerminal() && !now.isBefore(expiresAt);
    }

    boolean awaitsResponse() {
        return status == VerificationStatus.IN_PROGRESS && challengeDigest != null;
    }

    boolean awaitsProvider() {
        return status == VerificationStatus.IN_PROGRESS && providerReference != null;
    }

    /** Another caller holds an unexpired initiation lease: it alone may call the adapter now. */
    boolean initiationClaimedAt(Instant now) {
        return initiationToken != null && now.isBefore(initiationLeaseUntil);
    }

    /** REQUESTED stays REQUESTED, now claimed by {@code token} until {@code leaseUntil}. */
    RequestRecord claimed(UUID token, Instant leaseUntil, Instant now) {
        Lifecycle.require(status, VerificationStatus.REQUESTED);
        if (status != VerificationStatus.REQUESTED) {
            throw new IllegalStateException("Only REQUESTED verifications can be claimed for initiation");
        }
        return new RequestRecord(id, consumerId, idempotencyKey, fingerprint, subjectNamespace, subjectId, type,
                assertionDigest, digestKeyId, method, status, null, null, null, failedAttempts, maxAttempts,
                providerReference, token, leaseUntil, correlationId, version, createdAt, now, initiatedAt, null, null,
                expiresAt);
    }

    /** REQUESTED -> IN_PROGRESS waiting for a challenge response. */
    RequestRecord challengeIssued(String digest, int attempts, Instant now) {
        return to(VerificationStatus.IN_PROGRESS, null, null, digest, 0, attempts, null, now, now, null, null);
    }

    /** REQUESTED -> IN_PROGRESS waiting for the provider. */
    RequestRecord pending(String reference, Instant now) {
        return to(VerificationStatus.IN_PROGRESS, null, null, null, 0, null, reference, now, now, null, null);
    }

    /** Any open status -> COMPLETED. */
    RequestRecord completed(VerificationOutcome result, String reason, Instant now) {
        return to(VerificationStatus.COMPLETED, result, reason, null, failedAttempts, maxAttempts, providerReference,
                initiatedAt == null ? now : initiatedAt, now, now, now);
    }

    RequestRecord expired(Instant now) {
        return to(VerificationStatus.EXPIRED, null, null, null, failedAttempts, maxAttempts, providerReference,
                initiatedAt, now, null, now);
    }

    RequestRecord cancelled(Instant now) {
        return to(VerificationStatus.CANCELLED, null, null, null, failedAttempts, maxAttempts, providerReference,
                initiatedAt, now, null, now);
    }

    RequestRecord failedAttempt(Instant now) {
        return to(status, null, null, challengeDigest, failedAttempts + 1, maxAttempts, providerReference,
                initiatedAt, now, null, null);
    }

    /** No status change; records that something happened (for example a provider outage). Releases any claim. */
    RequestRecord touched(Instant now) {
        return to(status, outcome, outcomeReason, challengeDigest, failedAttempts, maxAttempts, providerReference,
                initiatedAt, now, completedAt, endedAt);
    }

    private RequestRecord to(VerificationStatus next, VerificationOutcome result, String reason, String challenge,
            int failed, Integer max, String reference, Instant initiated, Instant now, Instant completed,
            Instant ended) {
        Lifecycle.require(status, next);
        String keptChallenge = next == VerificationStatus.IN_PROGRESS ? challenge : null;
        return new RequestRecord(id, consumerId, idempotencyKey, fingerprint, subjectNamespace, subjectId, type,
                assertionDigest, digestKeyId, method, next, result, reason, keptChallenge, failed, max, reference,
                null, null, correlationId, version, createdAt, now, initiated, completed, ended, expiresAt);
    }
}
