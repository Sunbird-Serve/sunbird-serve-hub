package org.sunbird.serve.hub.verification.api;

/**
 * Entry point of the Verification module for in-process consumers (for example Organisation
 * Management). Verification establishes facts; the consumer decides what to do with them.
 *
 * <p>Verification never registers or activates Users, provisions Keycloak accounts, creates or
 * activates Agencies, approves volunteers, assigns roles or memberships, attests anyone, issues
 * credentials, or changes canonical User or Agency records.
 */
public interface VerificationCapability {

    /**
     * Returns the operations available to one consumer. Every operation is scoped to that consumer:
     * requests created by other consumers are reported as not found.
     *
     * <p><b>This is not an authentication mechanism.</b> The consumer ID is a claim made by trusted
     * code running in the same process. Scoping separates consumers that are already trusted; it
     * does not prove who is calling. Therefore:
     * <ul>
     *   <li>In-process modules pass a constant declared in their own code, registered in
     *       configuration with the types it may request.</li>
     *   <li>The consumer ID must never be taken from request data such as HTTP parameters, headers
     *       or message bodies.</li>
     *   <li>A future external service API must derive the consumer ID from the caller's
     *       authenticated service credential (for example its Keycloak client) and pass that, never a
     *       value the caller supplies. No such API exists yet.</li>
     * </ul>
     *
     * @throws VerificationException {@code CONSUMER_NOT_REGISTERED} if the consumer is not configured
     */
    ConsumerVerifications forConsumer(ConsumerId consumer);
}
