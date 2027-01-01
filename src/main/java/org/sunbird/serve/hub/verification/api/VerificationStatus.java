package org.sunbird.serve.hub.verification.api;

/**
 * Lifecycle status of a verification request. Separate from {@link VerificationOutcome}: the status
 * says where the request is, the outcome says what was established.
 *
 * <pre>
 * REQUESTED ──► IN_PROGRESS ──► COMPLETED (with outcome)
 *     │              │
 *     │              ├────────► EXPIRED
 *     │              └────────► CANCELLED
 *     ├─────────────────────► COMPLETED (non-interactive methods complete on initiation)
 *     ├─────────────────────► EXPIRED
 *     └─────────────────────► CANCELLED
 * </pre>
 *
 * COMPLETED, EXPIRED and CANCELLED are terminal and never change again.
 */
public enum VerificationStatus {
    /** Created, but the method has not been successfully initiated yet (for example provider unavailable). */
    REQUESTED,
    /** Initiated; waiting for a challenge response or for the provider to finish. */
    IN_PROGRESS,
    /** Finished with an outcome. Terminal. */
    COMPLETED,
    /** Expired before an outcome was established. Terminal, no outcome. */
    EXPIRED,
    /** Cancelled by the consumer before an outcome was established. Terminal, no outcome. */
    CANCELLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == EXPIRED || this == CANCELLED;
    }
}
