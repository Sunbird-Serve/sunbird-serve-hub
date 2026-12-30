package org.sunbird.serve.hub.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Keycloak token validation settings. Issuer and audience are mandatory; there are no defaults. */
@Validated
@ConfigurationProperties("serve.hub.security.jwt")
public record JwtProperties(
        @NotBlank String issuerUri,
        String jwkSetUri,
        @NotBlank String audience,
        @NotNull @DefaultValue("5s") Duration jwksConnectTimeout,
        @NotNull @DefaultValue("5s") Duration jwksReadTimeout) {

    /** The JWKS location: the explicit setting, or Keycloak's standard path under the issuer. */
    public String effectiveJwkSetUri() {
        if (jwkSetUri != null && !jwkSetUri.isBlank()) {
            return jwkSetUri;
        }
        String base = issuerUri.endsWith("/") ? issuerUri.substring(0, issuerUri.length() - 1) : issuerUri;
        return base + "/protocol/openid-connect/certs";
    }
}
