package com.knoden.pim.apps;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the engine side of the app layer: the live module directory built from the
 * application's {@code PimModule} beans, the handler that answers a remote client's module
 * directory request, and the one that relays a client's module actions to the module's own
 * handler. Import this (or scan {@code com.knoden.pim.apps}) wherever the app layer is served -
 * the desktop UI in Local mode, or a server that desktop clients connect to.
 */
@Configuration
@ComponentScan(basePackageClasses = AppsRuntimeConfiguration.class)
public class AppsRuntimeConfiguration {
}
