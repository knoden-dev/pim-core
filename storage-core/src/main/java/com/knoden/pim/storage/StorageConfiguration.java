package com.knoden.pim.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for storage module components.
 * Sets up component scanning for all storage-related services.
 */
@Configuration
@ComponentScan(basePackages = "com.knoden.pim.storage")
public class StorageConfiguration {

    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }
}
