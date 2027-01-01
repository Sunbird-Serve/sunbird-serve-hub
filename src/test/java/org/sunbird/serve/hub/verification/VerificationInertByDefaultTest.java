package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.VerificationCapability;
import org.sunbird.serve.hub.verification.api.VerificationException;

/**
 * With the shipped configuration (no digest key, types or consumers) the application starts,
 * the schema is migrated, and every request is refused. Nothing is reachable over HTTP.
 */
class VerificationInertByDefaultTest extends AbstractIntegrationTest {

    @Autowired
    VerificationCapability verification;

    @Test
    void capabilityRefusesAllConsumersWhenNotConfigured() {
        assertThatThrownBy(() -> verification.forConsumer(new ConsumerId("organisation")))
                .isInstanceOfSatisfying(VerificationException.class,
                        e -> assertThat(e.reason()).isEqualTo(VerificationException.Reason.NOT_CONFIGURED));
    }

    @Test
    void noVerificationHttpEndpointExists() {
        assertThat(get("/verifications", KEYCLOAK.validToken()).status()).isEqualTo(404);
        assertThat(get("/verification", KEYCLOAK.validToken()).status()).isEqualTo(404);
        assertThat(get("/verifications", null).status()).as("deny by default").isEqualTo(401);
    }
}
