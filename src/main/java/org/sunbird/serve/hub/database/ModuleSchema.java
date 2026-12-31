package org.sunbird.serve.hub.database;

import java.util.regex.Pattern;

/**
 * Declares the PostgreSQL schema and Flyway location owned by one business module.
 *
 * <p>Each module contributes exactly one bean of this type from its own {@code internal} package.
 * {@link ModuleMigrations} migrates every declared schema independently, with its own
 * {@code flyway_schema_history} table inside the module's schema. Shared infrastructure only
 * knows this descriptor, never the modules themselves.
 *
 * @param module   module name, used in logs and error messages
 * @param schema   PostgreSQL schema owned by the module
 * @param location Flyway location of the module's migrations, for example
 *                 {@code classpath:db/organisation/migration}. It must not be under the Hub
 *                 baseline location {@code classpath:db/migration}, which Flyway scans recursively.
 */
public record ModuleSchema(String module, String schema, String location) {

    private static final Pattern SCHEMA_NAME = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");

    public ModuleSchema {
        if (module == null || module.isBlank()) {
            throw new IllegalArgumentException("module must be set");
        }
        if (schema == null || !SCHEMA_NAME.matcher(schema).matches()) {
            throw new IllegalArgumentException("Invalid schema name for module " + module
                    + ": use lower-case letters, digits and underscores, starting with a letter");
        }
        if (schema.equals("public") || schema.startsWith("pg_") || schema.equals("information_schema")) {
            throw new IllegalArgumentException("Schema '" + schema + "' is reserved and cannot be used by module "
                    + module);
        }
        if (location == null || !location.startsWith("classpath:")
                || location.replaceAll("/+$", "").equals("classpath:db/migration")
                || location.startsWith("classpath:db/migration/")) {
            throw new IllegalArgumentException("Invalid migration location for module " + module
                    + ": it must be a classpath location outside classpath:db/migration");
        }
    }
}
