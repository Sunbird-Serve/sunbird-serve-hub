package org.sunbird.serve.hub;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;

/** Mocked integration: real application and PostgreSQL, stubbed Keycloak and Serve RC. */
class ApplicationStartupTest extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void applicationStartsAndIsHealthyWithoutOtherServicesRunning() {
        Reply health = get("/actuator/health", null);
        assertThat(health.status()).isEqualTo(200);
        assertThat(health.json().get("status").asText()).isEqualTo("UP");
        // Details are hidden from anonymous callers.
        assertThat(health.json().has("components")).isFalse();
    }

    @Test
    void livenessAndReadinessProbesAreUp() {
        assertThat(get("/actuator/health/liveness", null).json().get("status").asText()).isEqualTo("UP");
        assertThat(get("/actuator/health/readiness", null).json().get("status").asText()).isEqualTo("UP");
    }

    @Test
    void flywayAppliedBaselineAgainstCleanDatabase() {
        List<String> successful = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank",
                String.class);
        assertThat(successful).containsExactly("1");
    }

    @Test
    void noBusinessTablesExist() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);
        assertThat(tables).containsExactly("flyway_schema_history");
    }

    @Test
    void eachModuleOwnsItsSchemaAndMigrationHistoryOnAFreshDatabase() {
        assertThat(jdbc.queryForList("SELECT version || ':' || success FROM organisation.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank", String.class)).containsExactly("1:true");
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = ?",
                String.class, "organisation")).containsExactly("flyway_schema_history");

        assertThat(jdbc.queryForList("SELECT version || ':' || success FROM verification.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank", String.class)).containsExactly("1:true", "2:true");
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = ?",
                String.class, "verification")).containsExactlyInAnyOrder("flyway_schema_history",
                "verification_request", "verification_event", "verification_evidence", "verification_digest_key");
    }

    @Test
    void connectsToPostgreSql() {
        assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SHOW server_version", String.class)).startsWith("16");
    }
}
