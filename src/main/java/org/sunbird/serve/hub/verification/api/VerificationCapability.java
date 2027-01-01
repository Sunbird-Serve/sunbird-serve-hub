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
     * <p>The consumer ID must be a constant declared by the calling module and registered in
     * configuration. It must never be taken from request data such as HTTP parameters or headers.
     *
     * @throws VerificationException {@code CONSUMER_NOT_REGISTERED} if the consumer is not configured
     */
    ConsumerVerifications forConsumer(ConsumerId consumer);
}
