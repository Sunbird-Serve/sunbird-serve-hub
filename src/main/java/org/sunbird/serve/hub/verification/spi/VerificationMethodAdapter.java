package org.sunbird.serve.hub.verification.spi;

import java.util.Set;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationType;

/**
 * Performs one verification method. Register an implementation as a Spring bean and reference its
 * method code in {@code serve.hub.verification.types}. Replacing a provider means replacing this
 * bean; the module does not change.
 *
 * <p>Adapters are called outside database transactions and may perform I/O. They must not log
 * assertion values or challenge secrets, and should return {@link Unavailable} rather than throw
 * for provider failures. An exception is treated as {@code Unavailable}.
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
