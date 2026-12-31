package org.sunbird.serve.hub.verification.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sunbird.serve.hub.database.ModuleSchema;

/** Declares the schema and migrations owned by the Verification module. */
@Configuration
@EnableConfigurationProperties(VerificationProperties.class)
class VerificationModuleConfig {

    static final String MIGRATION_LOCATION = "classpath:db/verification/migration";

    @Bean
    ModuleSchema verificationSchema(VerificationProperties properties) {
        return new ModuleSchema("verification", properties.schema(), MIGRATION_LOCATION);
    }
}
