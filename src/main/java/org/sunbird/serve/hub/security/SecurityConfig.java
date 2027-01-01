package org.sunbird.serve.hub.security;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestTemplate;

/**
 * Stateless, deny-by-default resource server. Keycloak is the only authentication mechanism.
 *
 * <p>Public: liveness and readiness health, and the OpenAPI documents. Denied for everyone: every
 * other management endpoint. Authenticated: everything else, including all business API paths
 * added later. Request matchers are relative to the servlet context path
 * ({@code /api/v1/serve-hub}).
 *
 * <p>User tokens and service (client-credentials) tokens pass the same validation: signature,
 * issuer, expiry, audience, {@code typ} and subject. Service-only operations additionally require
 * {@link ServiceAccess#requirePermission}, which accepts only service tokens carrying the Hub
 * client role the operation names.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityErrorHandler errorHandler,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled,
            @Value("${springdoc.swagger-ui.enabled:false}") boolean swaggerUiEnabled)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.GET,
                            "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")
                            .permitAll();
                    // Documentation is public only when explicitly enabled (local development).
                    // When disabled the paths are not public and are not served at all.
                    if (apiDocsEnabled) {
                        auth.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**").permitAll();
                    }
                    if (swaggerUiEnabled) {
                        auth.requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**").permitAll();
                    }
                    auth.requestMatchers("/actuator", "/actuator/**").denyAll()
                            .anyRequest().authenticated();
                })
                .oauth2ResourceServer(rs -> rs
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler));
        return http.build();
    }

    /**
     * Validates signature (JWKS), expiry and not-before, issuer, audience and presence of a
     * subject. The decoder fetches keys lazily, so the service starts and stays healthy when
     * Keycloak is temporarily unreachable.
     */
    @Bean
    public JwtDecoder jwtDecoder(JwtProperties props, RestTemplateBuilder restTemplateBuilder) {
        RestTemplate jwksClient = restTemplateBuilder
                .connectTimeout(props.jwksConnectTimeout())
                .readTimeout(props.jwksReadTimeout())
                .build();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(props.effectiveJwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(jwksClient)
                .build();
        // Same validators as JwtValidators.createDefaultWithIssuer, with a configurable clock skew
        // (default 60 seconds, as before).
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                JwtValidators.createDefaultWithValidators(List.of(
                        new JwtTimestampValidator(props.clockSkew()),
                        new JwtIssuerValidator(props.issuerUri()))),
                new AudienceValidator(props.audience()),
                accessTokenOnly(),
                subjectRequired())));
        return decoder;
    }

    /**
     * Keycloak marks access tokens {@code typ=Bearer}; ID tokens ({@code ID}) and refresh tokens
     * ({@code Refresh}) come from the same realm and key. Without this check an ID token whose
     * audience matches could be used as an API credential.
     */
    private static OAuth2TokenValidator<Jwt> accessTokenOnly() {
        OAuth2Error error = new OAuth2Error("invalid_token", "The token is not an access token.", null);
        return jwt -> "Bearer".equals(jwt.getClaimAsString("typ"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(error);
    }

    private static OAuth2TokenValidator<Jwt> subjectRequired() {
        OAuth2Error error = new OAuth2Error("invalid_token", "The token has no subject.", null);
        return jwt -> jwt.getSubject() == null || jwt.getSubject().isBlank()
                ? OAuth2TokenValidatorResult.failure(error)
                : OAuth2TokenValidatorResult.success();
    }
}
