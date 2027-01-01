package org.sunbird.serve.hub.verification.api;

/**
 * What a completed verification established about the exact assertion it was asked to verify.
 * Only present when the status is {@link VerificationStatus#COMPLETED}.
 *
 * <p>Provider failures and timeouts are <b>not</b> outcomes: they leave the request
 * {@code REQUESTED} or {@code IN_PROGRESS}. The consumer decides what each outcome means for its
 * own workflow.
 */
public enum VerificationOutcome {
    /** The assertion was verified by the method. */
    VERIFIED,
    /**
     * The method was carried out to its end and did not establish the assertion, for example the
     * challenge attempts were exhausted ({@code ATTEMPTS_EXHAUSTED}) or a registry had no match.
     * It means "not verified by this process", <b>not</b> "the assertion is false": a person who
     * mistyped a code still owns the number. Consumers must not treat it as proof of the opposite.
     */
    NOT_VERIFIED,
    /** The method finished but could not establish the assertion either way. */
    INCONCLUSIVE
}
