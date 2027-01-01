package org.sunbird.serve.hub.verification.api;

/**
 * What is to be verified, for example {@code MOBILE_OWNERSHIP} or {@code ORGANISATION_REGISTRATION}.
 *
 * <p>An open value rather than an enum: the types a deployment supports are configured
 * ({@code serve.hub.verification.types}), and a request for an unconfigured type is rejected.
 */
public record VerificationType(String code) {

    public VerificationType {
        Codes.require(code, Codes.CODE, "verification type");
    }

    @Override
    public String toString() {
        return code;
    }
}
