package org.sunbird.serve.hub;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.sunbird.serve.hub.registry.RegistryProperties;
import org.sunbird.serve.hub.security.JwtProperties;

/** Configuration binding and defaults, without starting the web server or a database. */
class ConfigurationTest {

    @Configuration
    @EnableConfigurationProperties({JwtProperties.class, RegistryProperties.class})
    static class PropertiesOnly {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PropertiesOnly.class);

    private ApplicationContextRunner withRequired() {
        return runner.withPropertyValues(
                "DB_USERNAME=u", "DB_PASSWORD=p",
                "KEYCLOAK_ISSUER_URI=https://kc.example/realms/serve",
                "KEYCLOAK_AUDIENCE=serve-hub", "REGISTRY_AUTH_MODE=UNAUTHENTICATED");
    }

    @Test
    void applicationDefaults() {
        withRequired().run(ctx -> {
            var env = ctx.getEnvironment();
            assertThat(env.getProperty("server.port")).isEqualTo("9080");
            assertThat(env.getProperty("server.servlet.context-path")).isEqualTo("/api/v1/serve-hub");
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(env.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
            assertThat(env.getProperty("spring.flyway.enabled")).isEqualTo("true");
            assertThat(env.getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
            assertThat(env.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health");
            assertThat(env.getProperty("management.endpoint.health.group.readiness.include"))
                    .isEqualTo("readinessState,db");
        });
    }

    @Test
    void portIsConfigurable() {
        withRequired().withPropertyValues("SERVER_PORT=9191")
                .run(ctx -> assertThat(ctx.getEnvironment().getProperty("server.port")).isEqualTo("9191"));
    }

    @Test
    void databaseCredentialsHaveNoDefaults() {
        runner.withPropertyValues("KEYCLOAK_ISSUER_URI=https://kc/realms/x", "KEYCLOAK_AUDIENCE=a", "REGISTRY_AUTH_MODE=UNAUTHENTICATED")
                .run(ctx -> assertThat(ctx.getEnvironment().getProperty("spring.datasource.password"))
                        .isEmpty());
    }

    @Test
    void jwtSettingsBindAndJwksDefaultsToKeycloakCertsPath() {
        withRequired().run(ctx -> {
            JwtProperties jwt = ctx.getBean(JwtProperties.class);
            assertThat(jwt.audience()).isEqualTo("serve-hub");
            assertThat(jwt.effectiveJwkSetUri())
                    .isEqualTo("https://kc.example/realms/serve/protocol/openid-connect/certs");
        });
    }

    @Test
    void explicitJwksUriWins() {
        withRequired().withPropertyValues("KEYCLOAK_JWK_SET_URI=http://keycloak:8080/certs").run(ctx ->
                assertThat(ctx.getBean(JwtProperties.class).effectiveJwkSetUri())
                        .isEqualTo("http://keycloak:8080/certs"));
    }

    @Test
    void missingIssuerOrAudienceFailsStartup() {
        String mode = "REGISTRY_AUTH_MODE=UNAUTHENTICATED";
        runner.withPropertyValues("DB_USERNAME=u", "DB_PASSWORD=p", mode, "KEYCLOAK_AUDIENCE=serve-hub")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().hasStackTraceContaining("issuerUri"));
        runner.withPropertyValues("DB_USERNAME=u", "DB_PASSWORD=p", mode,
                "KEYCLOAK_ISSUER_URI=https://kc/realms/x")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().hasStackTraceContaining("audience"));
    }

    @Test
    void documentationIsOffByDefault() {
        withRequired().run(ctx -> {
            assertThat(ctx.getEnvironment().getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
            assertThat(ctx.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
        });
        withRequired().withPropertyValues("SPRINGDOC_ENABLED=true").run(ctx -> {
            assertThat(ctx.getEnvironment().getProperty("springdoc.api-docs.enabled")).isEqualTo("true");
            assertThat(ctx.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isEqualTo("true");
        });
    }

    @Test
    void registryAuthModeMustBeChosenExplicitly() {
        String[] base = {"DB_USERNAME=u", "DB_PASSWORD=p", "KEYCLOAK_ISSUER_URI=https://kc/realms/x",
                "KEYCLOAK_AUDIENCE=a"};
        // Not set at all, and set to an empty value (for example an unset CI variable).
        runner.withPropertyValues(base).run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues(base).withPropertyValues("REGISTRY_AUTH_MODE=")
                .run(ctx -> assertThat(ctx).hasFailed());
        // Old default value is no longer accepted.
        runner.withPropertyValues(base).withPropertyValues("REGISTRY_AUTH_MODE=NONE")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void registryDefaultsFollowSharedServeConventions() {
        withRequired().run(ctx -> {
            RegistryProperties rc = ctx.getBean(RegistryProperties.class);
            assertThat(rc.baseUrl()).isEqualTo("http://localhost:8081/api/v1/");
            assertThat(rc.connectTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(rc.readTimeout()).isEqualTo(Duration.ofSeconds(30));
            assertThat(rc.readAttempts()).isEqualTo(2);
            assertThat(rc.auth().mode()).isEqualTo(RegistryProperties.AuthMode.UNAUTHENTICATED);
        });
    }

    @Test
    void registrySettingsAreOverridable() {
        withRequired().withPropertyValues("REGISTRY_BASE_URL=https://rc.example/api/v1/",
                "REGISTRY_READ_TIMEOUT=10s", "REGISTRY_AUTH_MODE=BEARER", "REGISTRY_AUTH_TOKEN=t").run(ctx -> {
            RegistryProperties rc = ctx.getBean(RegistryProperties.class);
            assertThat(rc.baseUrl()).isEqualTo("https://rc.example/api/v1/");
            assertThat(rc.readTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(rc.auth().mode()).isEqualTo(RegistryProperties.AuthMode.BEARER);
        });
    }

    @Test
    void invalidRegistrySettingsFailStartup() {
        withRequired().withPropertyValues("REGISTRY_READ_ATTEMPTS=9").run(ctx -> assertThat(ctx).hasFailed());
        withRequired().withPropertyValues("REGISTRY_AUTH_MODE=BASIC").run(ctx -> assertThat(ctx).hasFailed());
    }
}
