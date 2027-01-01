package org.sunbird.serve.hub.verification.api;

/**
 * A verification request or operation that was refused. Messages are fixed per reason and never
 * contain assertion values, subject IDs or responses.
 */
public class VerificationException extends RuntimeException {

    public enum Reason {
        /** The Verification module has no digest key configured, so it accepts no requests. */
        NOT_CONFIGURED("Verification is not configured"),
        /** The consumer is not registered in serve.hub.verification.consumers. */
        CONSUMER_NOT_REGISTERED("The consumer is not registered for verification"),
        /** The verification type is not configured in this deployment. */
        UNSUPPORTED_TYPE("The verification type is not supported"),
        /** The consumer is registered but not permitted to request this type. */
        TYPE_NOT_PERMITTED("The consumer is not permitted to request this verification type"),
        /** No configured method for the type satisfies the consumer's constraints. */
        NO_ACCEPTABLE_METHOD("No configured verification method satisfies the request constraints"),
        /** The idempotency key was already used with different parameters. */
        IDEMPOTENCY_CONFLICT("The idempotency key was already used for a different request"),
        /** No request with this ID exists for this consumer. */
        NOT_FOUND("Verification request not found"),
        /** The supplied assertion value does not match the request. */
        ASSERTION_MISMATCH("The assertion value does not match the verification request");

        private final String message;

        Reason(String message) {
            this.message = message;
        }
    }

    private final Reason reason;

    public VerificationException(Reason reason) {
        super(reason.message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
