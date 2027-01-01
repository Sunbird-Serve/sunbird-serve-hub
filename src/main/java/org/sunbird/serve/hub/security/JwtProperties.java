package org.sunbird.serve.hub.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Keycloak token validation settings. Issuer and audience are mandatory; there are no defaults.
 *
 * @param clockSkew           tolerance for {@code exp} and {@code nbf}, default 60 seconds; at most
 *                            5 minutes
 * @param permissionsClientId Keycloak client whose client roles are Serve Hub permissions
 *                            ({@code resource_access.<client>.roles}). Defaults to the audience,
 *                            which is the Hub's own client ID in Keycloak
 * @param serviceClientIdClaim claim that Keycloak adds only to client-credentials (service account)
 *                            tokens, naming the client. Default {@code client_id}
 */
@Validated
@ConfigurationProperties("serve.hub.security.jwt")
public record JwtProperties(
        @NotBlank String issuerUri,
        String jwkSetUri,
        @NotBlank String audience,
        @NotNull @DefaultValue("5s") Duration jwksConnectTimeout,
        @NotNull @DefaultValue("5s") Duration jwksReadTimeout,
        @NotNull @DefaultValue("60s") Duration clockSkew,
        String permissionsClientId,
        @NotBlank @DefaultValue("client_id") String serviceClientIdClaim) {

    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    public JwtProperties {
        if (clockSkew != null && (clockSkew.isNegative() || clockSkew.compareTo(MAX_CLOCK_SKEW) > 0)) {
            throw new IllegalArgumentException("serve.hub.security.jwt.clock-skew must be between 0 and 5 minutes");
        }
    }

    /** The JWKS location: the explicit setting, or Keycloak's standard path under the issuer. */
    public String effectiveJwkSetUri() {
        if (jwkSetUri != null && !jwkSetUri.isBlank()) {
            return jwkSetUri;
        }
        String base = issuerUri.endsWith("/") ? issuerUri.substring(0, issuerUri.length() - 1) : issuerUri;
        return base + "/protocol/openid-connect/certs";
    }

    /** The client whose client roles grant Serve Hub permissions. */
    public String effectivePermissionsClientId() {
        return permissionsClientId != null && !permissionsClientId.isBlank() ? permissionsClientId : audience;
    }
}
