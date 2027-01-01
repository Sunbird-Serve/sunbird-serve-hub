/**
 * Public capability contract of the Verification module. The only package other modules (for
 * example Organisation Management) may depend on.
 *
 * <p>Verification establishes facts about opaque, namespaced subjects: email and mobile contact
 * ownership, identity, Agency and credential verification. The consuming module decides what to
 * do with those facts. This module must not depend on Organisation Management or on any
 * SERVE-specific Volunteering, Need or Fulfil logic.
 *
 * <p>Entry point: {@link org.sunbird.serve.hub.verification.api.VerificationCapability}. Types in
 * this package never refer to the module's {@code internal} or {@code spi} packages.
 */
package org.sunbird.serve.hub.verification.api;
