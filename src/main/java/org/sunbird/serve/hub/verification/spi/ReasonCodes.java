package org.sunbird.serve.hub.verification.spi;

import java.util.regex.Pattern;

final class ReasonCodes {

    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");

    private ReasonCodes() {
    }

    static String require(String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Reason codes are upper-case identifiers of at most 64 characters");
        }
        return code;
    }
}
