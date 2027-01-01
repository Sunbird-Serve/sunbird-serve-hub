package org.sunbird.serve.hub.verification.api;

import java.util.Optional;

/**
 * Verification operations for one consumer, obtained from {@link VerificationCapability}. None of
 * these operations lets a consumer set a status or an outcome: outcomes are established only by
 * the configured method.
 *
 * <p>Any operation on a request whose expiry time has passed first moves it to {@code EXPIRED}.
 */
public interface ConsumerVerifications {

    /**
     * Creates a request and initiates the selected method.
     *
     * <ul>
     *   <li>Non-interactive methods may complete immediately (status {@code COMPLETED}).</li>
     *   <li>Interactive methods issue a challenge ({@code IN_PROGRESS}, awaiting {@code RESPONSE}).</li>
     *   <li>Asynchronous methods start and complete later ({@code IN_PROGRESS}, awaiting {@code PROVIDER}).</li>
     *   <li>If the provider is unavailable, the request stays {@code REQUESTED} and can be retried
     *       with {@link #initiate}. It is never marked {@code NOT_VERIFIED} for that reason.</li>
     * </ul>
     *
     * A repeated call with the same idempotency key and parameters returns the existing request and
     * does not initiate it again.
     *
     * @throws VerificationException for an unsupported or unpermitted type, no acceptable method, or
     *                               an idempotency key reused with different parameters
     */
    VerificationView request(VerificationRequest request);

    /**
     * Retries initiation of a {@code REQUESTED} request, for example after a provider outage. The
     * assertion value must match the original request. For any other status the request is returned
     * unchanged.
     *
     * @throws VerificationException {@code NOT_FOUND} or {@code ASSERTION_MISMATCH}
     */
    VerificationView initiate(VerificationId id, String assertionValue);

    /**
     * Submits a response to an issued challenge. Attempts are limited per method. Safe to repeat: a
     * response to a request that is no longer waiting changes nothing.
     *
     * @throws VerificationException {@code NOT_FOUND}
     */
    ResponseResult respond(VerificationId id, String response);

    /**
     * Asks the provider of an asynchronous verification for its result. A provider that is still
     * working or unavailable leaves the request {@code IN_PROGRESS}.
     *
     * @throws VerificationException {@code NOT_FOUND}
     */
    VerificationView refresh(VerificationId id);

    /**
     * Cancels a request that has no outcome yet. Cancelling a terminal request changes nothing.
     *
     * @throws VerificationException {@code NOT_FOUND}
     */
    VerificationView cancel(VerificationId id);

    /** Returns the request if it exists and belongs to this consumer. */
    Optional<VerificationView> find(VerificationId id);

    /**
     * Returns the request only if it belongs to this consumer <b>and</b> was made for exactly this
     * assertion value, in any status. Use it to read the outcome, the method and the time the
     * outcome was established ({@link VerificationView#completedAt()}) for a value in one call.
     */
    Optional<VerificationView> findForAssertion(VerificationId id, String assertionValue);

    /**
     * True only if the request belongs to this consumer, is {@code COMPLETED} with outcome
     * {@code VERIFIED}, and was made for exactly this assertion value.
     *
     * <p>It states that this exact value <b>was</b> verified, by the request's method, at
     * {@code completedAt}. It does not say that the fact is still true today, and it has no expiry
     * of its own: a mobile number verified a year ago may have changed hands. How old a
     * verification may be is the consuming module's decision; read the timestamp with
     * {@link #findForAssertion}.
     */
    boolean isVerified(VerificationId id, String assertionValue);
}
