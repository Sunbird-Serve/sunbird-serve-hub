package org.sunbird.serve.hub.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

class ModuleSchemaTest {

    private static final String LOC = "classpath:db/organisation/migration";

    @Test
    void acceptsAModuleSchema() {
        assertThatCode(() -> new ModuleSchema("organisation", "organisation", LOC)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"public", "pg_catalog", "pg_anything", "information_schema", "Organisation", "1abc",
            "with-dash", "with space", "semi;colon", "quote\"d", ""})
    void rejectsReservedOrUnsafeSchemaNames(String schema) {
        assertThatThrownBy(() -> new ModuleSchema("m", schema, LOC)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"classpath:db/migration", "classpath:db/migration/", "classpath:db/migration/organisation",
            "filesystem:/tmp/x", "db/organisation/migration"})
    void rejectsLocationsThatOverlapTheHubBaselineOrAreNotOnTheClasspath(String location) {
        assertThatThrownBy(() -> new ModuleSchema("m", "organisation", location))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void modulesCannotShareASchemaNameOrLocation() {
        DataSource ds = Mockito.mock(DataSource.class);
        var a = new ModuleSchema("organisation", "same_schema", "classpath:db/organisation/migration");
        var b = new ModuleSchema("verification", "same_schema", "classpath:db/verification/migration");
        assertThatThrownBy(() -> new ModuleMigrations(ds, java.util.List.of(a, b)))
                .isInstanceOf(IllegalStateException.class);

        var c = new ModuleSchema("verification", "verification", "classpath:db/organisation/migration");
        assertThatThrownBy(() -> new ModuleMigrations(ds, java.util.List.of(a, c)))
                .isInstanceOf(IllegalStateException.class);

        var d = new ModuleSchema("organisation", "verification", "classpath:db/verification/migration");
        assertThatThrownBy(() -> new ModuleMigrations(ds, java.util.List.of(a, d)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(a.schema()).isEqualTo("same_schema");
    }
}
