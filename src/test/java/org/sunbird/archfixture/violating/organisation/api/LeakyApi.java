package org.sunbird.archfixture.violating.organisation.api;

import org.sunbird.archfixture.violating.organisation.internal.OrganisationImpl;

/** Violation: a public api exposes an internal type. */
public interface LeakyApi {
    OrganisationImpl leak();
}
