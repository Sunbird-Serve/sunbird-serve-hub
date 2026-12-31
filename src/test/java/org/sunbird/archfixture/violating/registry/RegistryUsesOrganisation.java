package org.sunbird.archfixture.violating.registry;

import org.sunbird.archfixture.violating.organisation.api.OrganisationApi;

/** Violation: shared infrastructure depends on a business module. */
public class RegistryUsesOrganisation {
    OrganisationApi organisation;
}
