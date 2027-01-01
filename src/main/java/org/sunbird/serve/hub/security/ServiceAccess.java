package org.sunbird.serve.hub.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Enforcement point for service-only operations. Shared infrastructure with no business logic:
 * modules name the permission their operation needs.
 *
 * <p>Use it only for operations a service performs in its own name. Operations performed on behalf
 * of a signed-in person keep using that person's token and the person's authorisation. Serve Hub
 * does not exchange or mint tokens.
 */
@Component
public class ServiceAccess {

    private final ServiceIdentities identities;

    public ServiceAccess(ServiceIdentities identities) {
        this.identities = identities;
    }

    /**
     * Returns the calling service if the request carries a valid service token with the
     * permission.
     *
     * @throws AccessDeniedException (HTTP 403) if the caller is a User, not a service, or the
     *                               service lacks the permission. The message never reveals which
     */
    public AuthenticatedService requirePermission(Authentication authentication, String permission) {
        if (authentication instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
            AuthenticatedService service = identities.resolve(token.getToken()).orElse(null);
            if (service != null && service.hasPermission(permission)) {
                return service;
            }
        }
        throw new AccessDeniedException("Access is denied");
    }
}
