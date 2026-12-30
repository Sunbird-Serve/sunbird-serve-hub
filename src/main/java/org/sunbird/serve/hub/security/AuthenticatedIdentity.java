package org.sunbird.serve.hub.security;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The identity asserted by a validated Keycloak token: the issuer and the subject within it.
 *
 * <p>The pair {@code (issuer, subject)} is the only identity key taken from the token. The subject
 * is not assumed to equal a Serve RC User osid, and email is never used as an identifier. Mapping
 * to a SERVE User is a separate capability (Hub #5).
 */
public record AuthenticatedIdentity(String issuer, String subject) {

    public static AuthenticatedIdentity from(Jwt jwt) {
        return new AuthenticatedIdentity(jwt.getClaimAsString("iss"), jwt.getSubject());
    }
}
