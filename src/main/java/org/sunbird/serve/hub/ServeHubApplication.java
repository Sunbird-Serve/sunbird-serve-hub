package org.sunbird.serve.hub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ServeHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServeHubApplication.class, args);
    }
}
