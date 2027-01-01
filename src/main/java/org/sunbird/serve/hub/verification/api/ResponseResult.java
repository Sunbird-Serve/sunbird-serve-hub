package org.sunbird.serve.hub.verification.api;

/**
 * Result of submitting a challenge response.
 *
 * @param result       what happened to this response
 * @param verification the request after the response was processed
 */
public record ResponseResult(Result result, VerificationView verification) {

    public enum Result {
        /** Correct response. The request is now COMPLETED with outcome VERIFIED. */
        ACCEPTED,
        /** Incorrect response; further attempts remain. */
        INCORRECT,
        /** Incorrect response and no attempts remain. The request is now COMPLETED with NOT_VERIFIED. */
        ATTEMPTS_EXHAUSTED,
        /**
         * The request is not waiting for a response (already completed, expired, cancelled, not yet
         * initiated, or using a non-interactive method). Nothing was changed.
         */
        NOT_ACCEPTING_RESPONSES
    }
}
