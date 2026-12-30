package org.sunbird.serve.hub.registry;

import org.springframework.http.HttpStatus;

/**
 * A failed Serve RC call. The message never contains request or response payloads, so it is
 * safe to log and to return to callers.
 */
public class RegistryException extends RuntimeException {

    public enum Type {
        /** Registry rejected the Hub's credentials (401). A Hub configuration problem, not the caller's. */
        UNAUTHORIZED(HttpStatus.BAD_GATEWAY),
        /** Registry refused the Hub's service identity (403). */
        FORBIDDEN(HttpStatus.BAD_GATEWAY),
        NOT_FOUND(HttpStatus.NOT_FOUND),
        CONFLICT(HttpStatus.CONFLICT),
        /** Registry rejected the request content (400, 422). */
        REJECTED(HttpStatus.BAD_GATEWAY),
        UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
        TIMEOUT(HttpStatus.GATEWAY_TIMEOUT),
        /** Registry answered but the response could not be understood. */
        INVALID_RESPONSE(HttpStatus.BAD_GATEWAY),
        /** Any other Registry failure. */
        UPSTREAM_ERROR(HttpStatus.BAD_GATEWAY);

        private final HttpStatus apiStatus;

        Type(HttpStatus apiStatus) {
            this.apiStatus = apiStatus;
        }

        public HttpStatus apiStatus() {
            return apiStatus;
        }
    }

    private final Type type;
    private final int upstreamStatus;

    public RegistryException(Type type, int upstreamStatus, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
        this.upstreamStatus = upstreamStatus;
    }

    public Type getType() {
        return type;
    }

    /** HTTP status returned by Serve RC, or 0 if there was no response. */
    public int getUpstreamStatus() {
        return upstreamStatus;
    }

    public boolean isRetryableRead() {
        return type == Type.UNAVAILABLE || type == Type.TIMEOUT;
    }
}
