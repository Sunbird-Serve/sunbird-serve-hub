package org.sunbird.serve.hub.verification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.sunbird.serve.hub.database.ModuleSchema;

class VerificationConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(VerificationModuleConfig.class);

    @Test
    void declaresTheVerificationSchemaAndItsOwnMigrationLocation() {
        runner.run(ctx -> assertThat(ctx.getBean(ModuleSchema.class))
                .isEqualTo(new ModuleSchema("verification", "verification", "classpath:db/verification/migration")));
    }

    @Test
    void schemaIsConfigurableUnderTheModuleNamespace() {
        runner.withPropertyValues("serve.hub.verification.schema=verif")
                .run(ctx -> assertThat(ctx.getBean(ModuleSchema.class).schema()).isEqualTo("verif"));
    }

    @Test
    void invalidSchemaNameFailsStartup() {
        runner.withPropertyValues("serve.hub.verification.schema=Bad-Name")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("serve.hub.verification.schema=pg_catalog")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void migrationLocationExistsOnTheClasspath() {
        assertThat(getClass().getClassLoader().getResource("db/verification/migration/V1__baseline.sql")).isNotNull();
    }
}
