package org.sunbird.archfixture.violating.organisation.api;

import org.springframework.stereotype.Repository;

/** Violation: a repository outside an internal package. */
@Repository
public class MisplacedRepository {
}
