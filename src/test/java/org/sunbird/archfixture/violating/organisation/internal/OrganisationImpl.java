package org.sunbird.archfixture.violating.organisation.internal;

import org.sunbird.archfixture.violating.organisation.api.OrganisationApi;
import org.sunbird.archfixture.violating.verification.internal.VerificationRepository;

/** Violation: reaches into the Verification repository. */
public class OrganisationImpl implements OrganisationApi {
    VerificationRepository repository = new VerificationRepository();
}
