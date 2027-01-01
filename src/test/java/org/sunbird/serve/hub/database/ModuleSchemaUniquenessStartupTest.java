package org.sunbird.serve.hub.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;

/**
 * Startup validation through the real module configuration: the Organisation and Verification
 * module configs, their {@code serve.hub.<module>.schema} properties and {@link ModuleMigrations}.
 * No database is used; a failing configuration must be rejected before any connection is made.
 */
class ModuleSchemaUniquenessStartupTest {

    /** Only the modules' schema declarations; their services need a real database. */
    @Configuration
    @ComponentScan(basePackages = {"org.sunbird.serve.hub.organisation", "org.sunbird.serve.hub.verification"},
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = ".*\\.internal\\.[A-Za-z]+ModuleConfig"))
    static class Modules {
    }

    private final DataSource dataSource = mock(DataSource.class);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Modules.class)
            .withBean(DataSource.class, () -> dataSource)
            .withBean(ModuleMigrations.class);

    @Test
    void sameSchemaForOrganisationAndVerificationFailsStartup() {
        runner.withPropertyValues("serve.hub.organisation.schema=shared", "serve.hub.verification.schema=shared")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .rootCause().hasMessageContaining("'shared'")
                            .hasMessageContaining("more than one module");
                });
        verifyNoInteractions(dataSource);
    }

    @Test
    void organisationConfiguredWithTheVerificationDefaultFailsStartup() {
        runner.withPropertyValues("serve.hub.organisation.schema=verification")
                .run(ctx -> assertThat(ctx).hasFailed());
        verifyNoInteractions(dataSource);
    }

    @Test
    void verificationConfiguredWithTheOrganisationDefaultFailsStartup() {
        runner.withPropertyValues("serve.hub.verification.schema=organisation")
                .run(ctx -> assertThat(ctx).hasFailed());
        verifyNoInteractions(dataSource);
    }

    @Test
    void bothModulesContributeASchemaSoTheCheckCoversThem() {
        new ApplicationContextRunner().withUserConfiguration(Modules.class)
                .run(ctx -> assertThat(ctx.getBeansOfType(ModuleSchema.class).values())
                        .extracting(ModuleSchema::schema)
                        .containsExactlyInAnyOrder("organisation", "verification"));
    }
}
