package org.sunbird.serve.hub.verification.testadapters;

import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationType;

/**
 * Names used by the verification tests, matching {@code verification-test.properties}. The types
 * are illustrative only; no real provider is involved.
 */
public final class TestVerification {

    public static final VerificationType MOBILE = new VerificationType("MOBILE_OWNERSHIP");
    public static final VerificationType ORGANISATION = new VerificationType("ORGANISATION_REGISTRATION");
    public static final VerificationType CREDENTIAL = new VerificationType("CREDENTIAL_AUTHENTICITY");
    public static final VerificationMethod CHALLENGE = new VerificationMethod("TEST_CHALLENGE");
    public static final VerificationMethod LOOKUP = new VerificationMethod("TEST_LOOKUP");
    public static final VerificationMethod ASYNC = new VerificationMethod("TEST_ASYNC");
    public static final ConsumerId ALPHA = new ConsumerId("alpha");
    public static final ConsumerId BETA = new ConsumerId("beta");

    private TestVerification() {
    }
}
