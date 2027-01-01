package org.sunbird.archfixture.compliant.verification.spi;

import org.sunbird.archfixture.compliant.verification.api.VerificationApi;

/** Allowed: the adapter contract may use public api types. */
public interface MethodAdapter {
    VerificationApi owner();
}
