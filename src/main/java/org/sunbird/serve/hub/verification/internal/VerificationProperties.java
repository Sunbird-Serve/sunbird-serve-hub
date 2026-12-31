package org.sunbird.serve.hub.verification.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration namespace of the Verification module: {@code serve.hub.verification.*}.
 *
 * @param schema PostgreSQL schema owned by this module. Do not change it after the first start of
 *               an environment: existing data stays in the old schema.
 */
@Validated
@ConfigurationProperties("serve.hub.verification")
record VerificationProperties(
        @NotBlank @Pattern(regexp = "^[a-z][a-z0-9_]{0,62}$") @DefaultValue("verification") String schema) {
}
