/**
 * Public capability interfaces of the Verification module. This is the only package other modules
 * (Organisation Management today, Serve Volunteering's Identity through Hub later) may depend on.
 *
 * <p>The module owns generic, domain-agnostic verification: email and mobile contact ownership,
 * identity, Agency and credential verification, provider adapters, and verification requests,
 * evidence, outcomes and lifecycle. It must not depend on Organisation Management or on any
 * SERVE-specific Volunteering, Need or Fulfil logic.
 *
 * <p>No capability is exposed yet. Interfaces are added together with the first capability that
 * another module needs, and must not refer to types in the module's {@code internal} packages.
 */
package org.sunbird.serve.hub.verification.api;
