package org.sunbird.serve.hub.verification.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration namespace of the Verification module: {@code serve.hub.verification.*}.
 *
 * <p>With the defaults (no types, methods or consumers, no digest key) the module is inert: it
 * starts, migrates its schema and refuses every request. Cross-field rules (methods referenced by
 * types exist and have adapters, consumers only use configured types, a digest key is present when
 * anything is configured) are checked at startup by {@link VerificationSettings}.
 *
 * @param schema      PostgreSQL schema owned by this module. Do not change it after the first start
 *                    of an environment: existing data stays in the old schema
 * @param digestKey   base64 secret of at least 32 bytes used for the keyed HMACs of assertion
 *                    values, challenge secrets and request fingerprints. Secret: set it from the
 *                    environment ({@code VERIFICATION_DIGEST_KEY}), never in source
 * @param digestKeyId identifier of {@code digestKey}, stored with each request so that the key can
 *                    be rotated later
 * @param initiationLease how long one caller may hold the right to call a method adapter for a
 *                    request before another caller may retry. Adapter calls must time out well
 *                    within it (see the Verification ADR)
 * @param types       the verification types this deployment supports, each with its methods in
 *                    order of preference
 * @param methods     settings per method
 * @param consumers   consumers allowed to request verifications, and the types each may request
 */
@Validated
@ConfigurationProperties("serve.hub.verification")
record VerificationProperties(
        @NotBlank @Pattern(regexp = "^[a-z][a-z0-9_]{0,62}$") @DefaultValue("verification") String schema,
        String digestKey,
        @NotBlank @Pattern(regexp = "^[a-z0-9-]{1,32}$") @DefaultValue("k1") String digestKeyId,
        @NotNull @DefaultValue("60s") Duration initiationLease,
        @Valid @DefaultValue List<TypeConfig> types,
        @Valid @DefaultValue List<MethodConfig> methods,
        @Valid @DefaultValue List<ConsumerConfig> consumers) {

    /** A supported verification type and its methods, first preferred. No silent fallback. */
    record TypeConfig(@NotBlank String type, @NotEmpty List<@NotBlank String> methods) {
    }

    /**
     * @param ttl         how long a request may stay open before it expires
     * @param maxAttempts challenge responses allowed before the outcome is NOT_VERIFIED (interactive
     *                    methods only)
     */
    record MethodConfig(
            @NotBlank String method,
            @NotNull @DefaultValue("15m") Duration ttl,
            @Min(1) @Max(20) @DefaultValue("5") int maxAttempts) {
    }

    /**
     * A registered consumer and the verification types it may request.
     *
     * @param serviceClientId Keycloak client ID of the remote service that acts as this consumer,
     *                        for example {@code serve-volunteering}. Optional: only remote consumers
     *                        have one. A service is mapped to at most one consumer, and the mapping
     *                        is the only way a service token becomes a consumer identity
     */
    record ConsumerConfig(@NotBlank String id, @NotEmpty List<@NotBlank String> types,
            @Pattern(regexp = "^[A-Za-z0-9._:-]{1,255}$") String serviceClientId) {
    }

    @Override
    public String toString() {
        return "VerificationProperties[schema=" + schema + ", digestKey=<redacted>, digestKeyId=" + digestKeyId
                + ", initiationLease=" + initiationLease + ", types=" + types + ", methods=" + methods + ", consumers=" + consumers + "]";
    }
}
