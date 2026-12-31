package org.sunbird.archfixture.compliant.organisation.internal;

import org.sunbird.archfixture.compliant.common.Util;
import org.sunbird.archfixture.compliant.organisation.api.OrganisationApi;
import org.sunbird.archfixture.compliant.verification.api.VerificationApi;

/** Allowed: Organisation Management consumes Verification through its public api. */
public class OrganisationImpl implements OrganisationApi {
    VerificationApi verification;
    Util util;
}
