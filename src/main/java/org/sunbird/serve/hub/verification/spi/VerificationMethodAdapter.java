package org.sunbird.serve.hub.verification.spi;

import java.util.Set;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationType;

/**
 * Performs one verification method. Register an implementation as a Spring bean and reference its
 * method code in {@code serve.hub.verification.types}. Replacing a provider means replacing this
 * bean; the module does not change.
 *
 * <p>Obligations of every adapter:
 * <ul>
 *   <li><b>Bounded calls.</b> Adapters are called outside database transactions, with no row lock
 *       held, and may perform network I/O. Every provider call must have connect and read
 *       timeouts well below {@code serve.hub.verification.initiation-lease} (default 60 seconds).
 *       Only one caller holds the initiation claim at a time. If a call outlives the lease, another
 *       caller may initiate again and the late result is discarded.</li>
 *   <li><b>Failures are not outcomes.</b> Return {@link Unavailable} for provider failures and
 *       timeouts rather than throwing. An exception is treated as {@code Unavailable}. Never map a
 *       failure to {@code NOT_VERIFIED}.</li>
 *   <li><b>No personal data or raw payloads in stored fields.</b> Reason codes, evidence
 *       references and provider references are stored and must be opaque codes and identifiers,
 *       never provider messages, documents, contact values or secrets. The module enforces narrow
 *       formats and rejects, at initiation, any of them that contains the assertion value.</li>
 *   <li>Never log assertion values, challenge secrets or provider payloads.</li>
 * </ul>
 */
public interface VerificationMethodAdapter {

    /** The method this adapter implements. One adapter per method code. */
    VerificationMethod method();

    /** The verification types this method can verify. Checked against configuration at startup. */
    Set<VerificationType> supportedTypes();

    /**
     * Starts the verification. Return one of:
     * <ul>
     *   <li>{@link Completed}: non-interactive, finished now;</li>
     *   <li>{@link ChallengeIssued}: interactive, a secret was delivered to the subject;</li>
     *   <li>{@link Pending}: asynchronous, the provider finishes later;</li>
     *   <li>{@link Unavailable}: the provider could not be reached; the request stays REQUESTED.</li>
     * </ul>
     */
    InitiationResult initiate(InitiationContext context);

    /**
     * Asks the provider about an asynchronous verification started with {@link Pending}. Only called
     * for requests this adapter left pending. Return {@link Completed}, {@link Pending} (still
     * working) or {@link Unavailable}.
     */
    default PollResult poll(PollContext context) {
        return new Unavailable("POLL_NOT_SUPPORTED");
    }
}
