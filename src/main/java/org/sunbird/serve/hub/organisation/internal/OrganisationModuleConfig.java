package org.sunbird.serve.hub.organisation.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sunbird.serve.hub.database.ModuleSchema;

/** Declares the schema and migrations owned by the Organisation Management module. */
@Configuration
@EnableConfigurationProperties(OrganisationProperties.class)
class OrganisationModuleConfig {

    static final String MIGRATION_LOCATION = "classpath:db/organisation/migration";

    @Bean
    ModuleSchema organisationSchema(OrganisationProperties properties) {
        return new ModuleSchema("organisation", properties.schema(), MIGRATION_LOCATION);
    }
}
