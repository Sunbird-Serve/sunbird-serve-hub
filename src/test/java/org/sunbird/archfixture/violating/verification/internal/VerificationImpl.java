package org.sunbird.archfixture.violating.verification.internal;

import org.sunbird.archfixture.violating.identity.IdentityDirectory;
import org.sunbird.archfixture.violating.organisation.api.OrganisationApi;
import org.sunbird.archfixture.violating.organisation.internal.OrganisationImpl;
import org.sunbird.archfixture.violating.verification.api.VerificationApi;

/** Violation: Verification depends on Organisation Management (api and internals) and on Identity. */
public class VerificationImpl implements VerificationApi {
    OrganisationApi organisation;
    OrganisationImpl organisationInternals;
    IdentityDirectory identity;
}
