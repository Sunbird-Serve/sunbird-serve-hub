package org.sunbird.serve.hub.verification.internal;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.sunbird.serve.hub.security.AuthenticatedService;
import org.sunbird.serve.hub.security.ServiceAccess;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.ConsumerVerifications;
import org.sunbird.serve.hub.verification.api.VerificationCapability;
import org.sunbird.serve.hub.verification.api.VerificationException;

/**
 * Derives the Verification consumer for a remote service from its authenticated Keycloak service
 * identity. This is the only route from a network request to a consumer identity. It takes the
 * {@link Authentication} and nothing else, so no request parameter, header or body field can name
 * or override the consumer.
 *
 * <p>A request must pass three checks:
 * <ol>
 *   <li>A valid client-credentials token (issuer, signature, expiry, audience, {@code typ}).</li>
 *   <li>The Hub client role {@value #PERMISSION}, assigned to the service account in Keycloak.</li>
 *   <li>A mapping from the service's client ID to a registered consumer in
 *       {@code serve.hub.verification.consumers[].service-client-id}.</li>
 * </ol>
 * The consumer's permitted verification types are then enforced by the capability as for
 * in-process consumers. Used by the Verification service API (Hub #7); no endpoint exists yet.
 */
@Component
class ServiceConsumers {

    /** Keycloak client role on the Hub client that allows a service to use Verification. */
    static final String PERMISSION = "verification-consumer";

    private final ServiceAccess serviceAccess;
    private final VerificationSettings settings;
    private final VerificationCapability capability;

    ServiceConsumers(ServiceAccess serviceAccess, VerificationSettings settings, VerificationCapability capability) {
        this.serviceAccess = serviceAccess;
        this.settings = settings;
        this.capability = capability;
    }

    /**
     * @throws org.springframework.security.access.AccessDeniedException if the caller is not a
     *         service with the Verification permission
     * @throws VerificationException {@code CONSUMER_NOT_REGISTERED} if the service is not mapped to
     *         a consumer, or Verification is not configured
     */
    ConsumerVerifications forAuthenticatedService(Authentication authentication) {
        AuthenticatedService service = serviceAccess.requirePermission(authentication, PERMISSION);
        ConsumerId consumer = settings.consumerForService(service.clientId())
                .orElseThrow(() -> new VerificationException(VerificationException.Reason.CONSUMER_NOT_REGISTERED));
        return capability.forConsumer(consumer);
    }

    /** The consumer ID resolved for the caller, for diagnostics and tests. Same checks as above. */
    ConsumerId consumerOf(Authentication authentication) {
        AuthenticatedService service = serviceAccess.requirePermission(authentication, PERMISSION);
        return settings.consumerForService(service.clientId())
                .orElseThrow(() -> new VerificationException(VerificationException.Reason.CONSUMER_NOT_REGISTERED));
    }
}
