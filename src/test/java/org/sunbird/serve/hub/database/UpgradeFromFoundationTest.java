package org.sunbird.serve.hub.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Upgrade from an existing foundation installation. Before the application starts, the database is
 * put into the state the foundation release (PR #20) leaves behind: the Hub baseline migrated into
 * schema public, plus some existing data. The modular application is then started on top of it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UpgradeFromFoundationTest {

    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    static final List<String> HISTORY_BEFORE;

    static {
        DB.start();
        // The foundation release only knew classpath:db/migration.
        Flyway.configure().dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
                .locations("classpath:db/migration").load().migrate();
        sql("CREATE TABLE public.existing_data (id int primary key, note text)");
        sql("INSERT INTO public.existing_data VALUES (1, 'kept')");
        HISTORY_BEFORE = rows("SELECT installed_rank || '|' || version || '|' || description || '|' || checksum "
                + "|| '|' || installed_on || '|' || success FROM public.flyway_schema_history ORDER BY installed_rank");
    }

    @LocalServerPort
    int port;

    @Autowired
    ModuleMigrations moduleMigrations;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", DB::getJdbcUrl);
        registry.add("DB_USERNAME", DB::getUsername);
        registry.add("DB_PASSWORD", DB::getPassword);
        registry.add("KEYCLOAK_ISSUER_URI", () -> "https://keycloak.test/realms/serve");
        registry.add("KEYCLOAK_JWK_SET_URI", () -> "http://127.0.0.1:1/unreachable");
        registry.add("KEYCLOAK_AUDIENCE", () -> "serve-hub");
        registry.add("REGISTRY_AUTH_MODE", () -> "UNAUTHENTICATED");
    }

    static void sql(String statement) {
        try (Connection c = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                Statement s = c.createStatement()) {
            s.execute(statement);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static List<String> rows(String query) {
        List<String> out = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                Statement s = c.createStatement(); ResultSet rs = s.executeQuery(query)) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    @Test
    void existingHistoryIsPreservedUnchanged() {
        assertThat(HISTORY_BEFORE).hasSize(1);
        assertThat(rows("SELECT installed_rank || '|' || version || '|' || description || '|' || checksum "
                + "|| '|' || installed_on || '|' || success FROM public.flyway_schema_history ORDER BY installed_rank"))
                .isEqualTo(HISTORY_BEFORE);
    }

    @Test
    void existingDataIsPreservedAndNothingWasDropped() {
        assertThat(rows("SELECT note FROM public.existing_data WHERE id = 1")).containsExactly("kept");
        assertThat(rows("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY 1"))
                .containsExactly("existing_data", "flyway_schema_history");
    }

    @Test
    void moduleSchemasAreAddedWithTheirOwnHistory() {
        assertThat(rows("SELECT schema_name FROM information_schema.schemata "
                + "WHERE schema_name IN ('organisation','verification') ORDER BY 1"))
                .containsExactly("organisation", "verification");
        assertThat(rows("SELECT version || ':' || success FROM organisation.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank")).containsExactly("1:true");
        assertThat(rows("SELECT version || ':' || success FROM verification.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank")).containsExactly("1:true", "2:true");
    }

    @Test
    void applicationIsHealthyAfterTheUpgradeAndTheUpgradeIsRepeatable() throws Exception {
        for (String probe : new String[] {"", "/liveness", "/readiness"}) {
            HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/serve-hub/actuator/health" + probe)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).as("health%s", probe).isEqualTo(200);
        }
        assertThat(moduleMigrations.migrateAll()).allSatisfy(r -> assertThat(r.migrationsExecuted).isZero());
        Flyway.configure().dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
                .locations("classpath:db/migration").load().validate();
    }
}
