package org.sunbird.serve.hub.verification.api;

import java.util.regex.Pattern;

/** Validation shared by the public value types. Messages never contain the rejected value. */
final class Codes {

    static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");

    private Codes() {
    }

    static String require(String value, Pattern pattern, String what) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + what);
        }
        return value;
    }
}
