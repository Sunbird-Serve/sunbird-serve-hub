package org.sunbird.serve.hub.organisation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.sunbird.serve.hub.database.ModuleSchema;

class OrganisationConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OrganisationModuleConfig.class);

    @Test
    void declaresTheOrganisationSchemaAndItsOwnMigrationLocation() {
        runner.run(ctx -> assertThat(ctx.getBean(ModuleSchema.class))
                .isEqualTo(new ModuleSchema("organisation", "organisation", "classpath:db/organisation/migration")));
    }

    @Test
    void schemaIsConfigurableUnderTheModuleNamespace() {
        runner.withPropertyValues("serve.hub.organisation.schema=org_mgmt")
                .run(ctx -> assertThat(ctx.getBean(ModuleSchema.class).schema()).isEqualTo("org_mgmt"));
    }

    @Test
    void invalidSchemaNameFailsStartup() {
        runner.withPropertyValues("serve.hub.organisation.schema=Bad-Name")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("serve.hub.organisation.schema=public")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void migrationLocationExistsOnTheClasspath() {
        assertThat(getClass().getClassLoader().getResource("db/organisation/migration/V1__baseline.sql")).isNotNull();
    }
}
