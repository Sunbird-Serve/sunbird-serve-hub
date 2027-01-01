package org.sunbird.serve.hub.verification.api;

import java.util.regex.Pattern;

/**
 * Identity of a module or service that requests verifications, for example {@code organisation}.
 *
 * <p>A consumer ID is never taken from request data. In-process consumers declare it in their own
 * code, and it must be registered in {@code serve.hub.verification.consumers}. A future remote
 * service API must derive it from the caller's authenticated service identity.
 */
public record ConsumerId(String value) {

    private static final Pattern PATTERN = Pattern.compile("^[a-z][a-z0-9-]{1,63}$");

    public ConsumerId {
        Codes.require(value, PATTERN, "consumer id");
    }

    @Override
    public String toString() {
        return value;
    }
}
