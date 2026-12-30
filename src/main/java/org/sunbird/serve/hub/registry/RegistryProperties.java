package org.sunbird.serve.hub.registry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("serve.hub.registry")
public record RegistryProperties(
        @NotBlank String baseUrl,
        @NotNull @DefaultValue("5s") Duration connectTimeout,
        @NotNull @DefaultValue("30s") Duration readTimeout,
        @Min(1) @Max(3) @DefaultValue("2") int readAttempts,
        @Valid @NotNull @DefaultValue Auth auth) {

    /** There is deliberately no default: unauthenticated access must be chosen explicitly. */
    public enum AuthMode { UNAUTHENTICATED, BEARER }

    public record Auth(@NotNull AuthMode mode, String token) {

        @Override
        public String toString() {
            return "Auth[mode=" + mode + ", token=<redacted>]";
        }
    }
}
