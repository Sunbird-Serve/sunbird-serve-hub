package org.sunbird.serve.hub.database;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;

/**
 * Applies each module's Flyway migrations to the module's own schema at startup.
 *
 * <p>The Hub baseline (schema {@code public}, location {@code classpath:db/migration}, history
 * table {@code public.flyway_schema_history}) is still migrated by Spring Boot's Flyway
 * auto-configuration and is not touched here. Every module gets a separate Flyway run with its own
 * schema, location and history table, so histories never mix and a module can later be extracted
 * with its migrations.
 *
 * <p>Migrations only move forward. {@code clean} is disabled and no schema is ever dropped. The
 * database user needs {@code CREATE} on the database the first time a schema is created, or the
 * schemas can be created in advance.
 *
 * <p>{@link DependsOnDatabaseInitialization} makes JPA and other database consumers wait for these
 * migrations, as they do for Boot's own Flyway.
 */
@Component
@DependsOnDatabaseInitialization
public class ModuleMigrations implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ModuleMigrations.class);

    private final DataSource dataSource;
    private final List<ModuleSchema> modules;

    public ModuleMigrations(DataSource dataSource, List<ModuleSchema> modules) {
        this.dataSource = dataSource;
        this.modules = List.copyOf(modules);
        // Fails startup before any migration runs, so a misconfiguration never mixes two modules' tables.
        Set<String> schemas = new HashSet<>();
        Set<String> names = new HashSet<>();
        Set<String> locations = new HashSet<>();
        for (ModuleSchema m : this.modules) {
            if (!schemas.add(m.schema())) {
                throw new IllegalStateException("PostgreSQL schema '" + m.schema()
                        + "' is configured for more than one module (including " + m.module()
                        + "). Each module must own a separate schema: check serve.hub.<module>.schema");
            }
            if (!names.add(m.module()) || !locations.add(m.location())) {
                throw new IllegalStateException(
                        "Modules must not share a name or migration location (module " + m.module() + ")");
            }
        }
    }

    @Override
    public void afterPropertiesSet() {
        migrateAll();
    }

    /** Migrates every module. Safe to call repeatedly: already applied migrations are skipped. */
    public List<MigrateResult> migrateAll() {
        return modules.stream().map(this::migrate).toList();
    }

    private MigrateResult migrate(ModuleSchema module) {
        MigrateResult result = Flyway.configure()
                .dataSource(dataSource)
                .schemas(module.schema())
                .defaultSchema(module.schema())
                .createSchemas(true)
                .locations(module.location())
                .table("flyway_schema_history")
                .failOnMissingLocations(true)
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .load()
                .migrate();
        log.info("Module {}: schema '{}' at version {} ({} migration(s) applied)",
                module.module(), module.schema(), result.targetSchemaVersion, result.migrationsExecuted);
        return result;
    }
}
