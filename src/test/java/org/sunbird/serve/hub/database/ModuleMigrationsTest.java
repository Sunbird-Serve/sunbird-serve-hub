package org.sunbird.serve.hub.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Real PostgreSQL, real module migrations, no Spring. One fresh database per test. */
class ModuleMigrationsTest {

    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    static int counter;

    @BeforeAll
    static void start() {
        postgres.start();
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    private DriverManagerDataSource freshDatabase() throws SQLException {
        String name = "db_" + (++counter);
        try (Connection c = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + name);
        }
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setUrl(postgres.getJdbcUrl().replace("/test", "/" + name));
        ds.setUsername(postgres.getUsername());
        ds.setPassword(postgres.getPassword());
        return ds;
    }

    private static ModuleMigrations realModules(DriverManagerDataSource ds) {
        return new ModuleMigrations(ds, List.of(
                new ModuleSchema("organisation", "organisation", "classpath:db/organisation/migration"),
                new ModuleSchema("verification", "verification", "classpath:db/verification/migration")));
    }

    private static List<String> query(DriverManagerDataSource ds, String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection c = ds.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                rows.add(rs.getString(1));
            }
        }
        return rows;
    }

    @Test
    void freshDatabaseGetsOneSchemaPerModuleEachWithItsOwnHistory() throws Exception {
        DriverManagerDataSource ds = freshDatabase();

        var results = realModules(ds).migrateAll();

        assertThat(results).allSatisfy(r -> assertThat(r.success).isTrue());
        assertThat(results.get(0).migrationsExecuted).as("organisation").isEqualTo(1);
        assertThat(results.get(1).migrationsExecuted).as("verification").isEqualTo(2);
        assertThat(query(ds, "SELECT schema_name FROM information_schema.schemata "
                + "WHERE schema_name IN ('organisation','verification') ORDER BY 1"))
                .containsExactly("organisation", "verification");
        assertThat(query(ds, "SELECT version || ':' || success FROM organisation.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank")).containsExactly("1:true");
        assertThat(query(ds, "SELECT version || ':' || success FROM verification.flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank")).containsExactly("1:true", "2:true");
        // Nothing leaks into public; Organisation has no business tables; Verification has exactly its own.
        assertThat(query(ds, "SELECT table_schema || '.' || table_name FROM information_schema.tables "
                + "WHERE table_schema IN ('public','organisation','verification') ORDER BY 1"))
                .containsExactly("organisation.flyway_schema_history", "verification.flyway_schema_history",
                        "verification.verification_digest_key", "verification.verification_event",
                        "verification.verification_evidence", "verification.verification_request");
        // No foreign key from Verification points outside its own schema.
        assertThat(query(ds, "SELECT ccu.table_schema FROM information_schema.table_constraints tc "
                + "JOIN information_schema.constraint_column_usage ccu ON tc.constraint_name = ccu.constraint_name "
                + "AND tc.constraint_schema = ccu.constraint_schema "
                + "WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = 'verification' GROUP BY 1"))
                .containsExactly("verification");
    }

    @Test
    void migrationsAreRepeatable() throws Exception {
        DriverManagerDataSource ds = freshDatabase();
        ModuleMigrations migrations = realModules(ds);
        migrations.migrateAll();

        var again = migrations.migrateAll();

        assertThat(again).allSatisfy(r -> assertThat(r.migrationsExecuted).isZero());
        assertThat(query(ds, "SELECT count(*) FROM organisation.flyway_schema_history WHERE version IS NOT NULL")).containsExactly("1");
    }

    @Test
    void oneModuleCanBeMigratedWithoutTheOther() throws Exception {
        DriverManagerDataSource ds = freshDatabase();
        new ModuleMigrations(ds, List.of(
                new ModuleSchema("verification", "verification", "classpath:db/verification/migration")))
                .migrateAll();

        assertThat(query(ds, "SELECT schema_name FROM information_schema.schemata WHERE schema_name = 'organisation'"))
                .isEmpty();
        assertThat(query(ds, "SELECT version FROM verification.flyway_schema_history WHERE version IS NOT NULL "
                + "ORDER BY installed_rank")).containsExactly("1", "2");
    }

    @Test
    void existingUnmanagedSchemaIsNeverModified() throws Exception {
        DriverManagerDataSource ds = freshDatabase();
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA organisation");
            s.execute("CREATE TABLE organisation.precious (id int)");
            s.execute("INSERT INTO organisation.precious VALUES (42)");
        }

        // Flyway refuses a non-empty schema without a history table, rather than touching it.
        assertThatThrownBy(() -> realModules(ds).migrateAll()).isInstanceOf(RuntimeException.class);

        assertThat(query(ds, "SELECT id FROM organisation.precious")).containsExactly("42");
        assertThat(query(ds, "SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'organisation'")).containsExactly("precious");
    }

    @Test
    void adoptsEmptySchemasCreatedInAdvanceByAnAdministrator() throws Exception {
        DriverManagerDataSource ds = freshDatabase();
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA organisation");
            s.execute("CREATE SCHEMA verification");
        }
        assertThat(realModules(ds).migrateAll()).allSatisfy(r -> assertThat(r.success).isTrue());
    }
}
