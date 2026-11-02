package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.WorkspaceProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.nio.file.Path;
import java.util.List;

/**
 * The catalog's verifier, store and installer, present only where a publisher key is configured
 * ({@code pim.workspaces.catalog.public-keys}): an application without one can't read a catalog
 * or install from it. With a key, the folders it needs must be set too - {@code catalog.dir},
 * {@code pimis-dir} and {@code installed-trust-file} - or the application doesn't start.
 */
@Configuration(proxyBeanMethods = false)
@Conditional(PimiCatalogConfiguration.KeyConfigured.class)
public class PimiCatalogConfiguration {

    @Bean
    public PimiCatalogVerifier pimiCatalogVerifier(WorkspaceProperties properties) {
        return new PimiCatalogVerifier(properties.getCatalog().getPublicKeys());
    }

    @Bean
    public PimiCatalogStore pimiCatalogStore(WorkspaceProperties properties, PimiCatalogVerifier verifier) {
        return new PimiCatalogStore(required(properties.getCatalog().getDir(), "pim.workspaces.catalog.dir"), verifier);
    }

    @Bean
    public InstalledPimiTrust installedPimiTrust(WorkspaceProperties properties) {
        return new InstalledPimiTrust(required(properties.getInstalledTrustFile(), "pim.workspaces.installed-trust-file"));
    }

    @Bean
    public PimiInstaller pimiInstaller(WorkspaceProperties properties, InstalledPimiTrust trust) {
        return new PimiInstaller(required(properties.getPimisDir(), "pim.workspaces.pimis-dir"),
                properties.getAdditionalPimisDirs().stream().filter(dir -> dir != null && !dir.isBlank())
                        .map(Path::of).toList(),
                trust);
    }

    private static Path required(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("A catalog key is configured, so " + property + " must be set too");
        }
        return Path.of(value);
    }

    /** True when {@code pim.workspaces.catalog.public-keys} holds at least one key, as a list or comma-separated. */
    static final class KeyConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Binder.get(context.getEnvironment())
                    .bind("pim.workspaces.catalog.public-keys", Bindable.listOf(String.class))
                    .map(keys -> keys.stream().anyMatch(key -> key != null && !key.isBlank()))
                    .orElse(false);
        }
    }
}
