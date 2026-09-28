package com.knoden.pim.workspaces;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the startup narration and the {@code pim.workspaces} properties bean. The loading
 * itself needs no import: {@link WorkspaceClasspathEnvironmentPostProcessor} runs before any
 * context exists, from this module's {@code META-INF/spring.factories}. Import this (or scan
 * {@code com.knoden.pim.workspaces}) in an application that loads pimis.
 */
@Configuration
@ComponentScan(basePackageClasses = WorkspaceConfiguration.class)
@EnableConfigurationProperties(WorkspaceProperties.class)
public class WorkspaceConfiguration {
}
