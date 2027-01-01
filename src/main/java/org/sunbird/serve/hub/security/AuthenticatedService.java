package org.sunbird.serve.hub.security;

import java.util.Objects;
import java.util.Set;

/**
 * A calling microservice authenticated with an OAuth 2.0 client-credentials token from Keycloak.
 * Distinct from a User: it acts in its own name, not on behalf of a person.
 *
 * @param issuer      the Keycloak realm issuer that authenticated the service
 * @param clientId    the service's Keycloak client ID, for example {@code serve-volunteering}. The
 *                    only identity Serve Hub derives from a service token
 * @param subject     the service account's subject in Keycloak
 * @param permissions the service's Serve Hub permissions: client roles of the Hub's own Keycloak
 *                    client, for example {@code verification-consumer}
 */
public record AuthenticatedService(String issuer, String clientId, String subject, Set<String> permissions) {

    public AuthenticatedService {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(subject, "subject");
        permissions = Set.copyOf(permissions);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }
}
