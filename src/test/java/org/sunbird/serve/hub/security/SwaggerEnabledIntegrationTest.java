package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;

/** Documentation endpoints work, and are public, only when explicitly enabled. */
@TestPropertySource(properties = "SPRINGDOC_ENABLED=true")
class SwaggerEnabledIntegrationTest extends AbstractIntegrationTest {

    @Test
    void openApiDocumentIsPublicWhenEnabled() {
        Reply reply = get("/v3/api-docs", null);
        assertThat(reply.status()).isEqualTo(200);
        JsonNode doc = reply.json();
        assertThat(doc.at("/info/title").asText()).isEqualTo("Serve Hub API");
        assertThat(doc.at("/paths").has("/auth/identity")).isTrue();
        assertThat(doc.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
    }

    @Test
    void swaggerUiIsPublicWhenEnabled() {
        assertThat(get("/swagger-ui/index.html", null).status()).isEqualTo(200);
    }

    @Test
    void enablingDocumentationDoesNotOpenBusinessOrManagementPaths() {
        assertThat(get("/auth/identity", null).status()).isEqualTo(401);
        assertThat(get("/actuator/env", null).status()).isEqualTo(401);
        assertThat(get("/actuator/env", KEYCLOAK.validToken()).status()).isEqualTo(403);
    }
}
