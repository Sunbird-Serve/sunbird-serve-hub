package org.sunbird.serve.hub.verification.api;

/**
 * How a verification is performed, for example an OTP challenge, a registry lookup or a
 * cryptographic check. Separate from the {@link VerificationType} (what) and from the provider
 * adapter that implements the method.
 */
public record VerificationMethod(String code) {

    public VerificationMethod {
        Codes.require(code, Codes.CODE, "verification method");
    }

    @Override
    public String toString() {
        return code;
    }
}
