package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.WorkspaceProperties;
import org.springframework.beans.factory.ObjectProvider;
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
 * <p>
 * Licences for paid pimis ({@link Licences}) need a licence key as well
 * ({@code pim.workspaces.licence.public-keys}, never the catalog's) and {@code licence.dir}; without
 * a licence key there is no licence store, and the installer refuses every paid pimi.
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
    public PimiInstaller pimiInstaller(WorkspaceProperties properties, InstalledPimiTrust trust,
                                       ObjectProvider<PimiLicenceStore> licences) {
        Path pimisDir = required(properties.getPimisDir(), "pim.workspaces.pimis-dir");
        List<Path> otherDirs = properties.getAdditionalPimisDirs().stream()
                .filter(dir -> dir != null && !dir.isBlank()).map(Path::of).toList();
        PimiLicenceStore store = licences.getIfAvailable();
        return store == null
                ? new PimiInstaller(pimisDir, otherDirs, trust)
                : new PimiInstaller(pimisDir, otherDirs, trust, store);
    }

    /**
     * The installer without licences, so no paid pimi installs: what this method was before
     * licences. Not a bean; kept so code built against that release keeps linking.
     *
     * @deprecated the bean is {@link #pimiInstaller(WorkspaceProperties, InstalledPimiTrust, ObjectProvider)}
     */
    @Deprecated(since = "0.73.0")
    public PimiInstaller pimiInstaller(WorkspaceProperties properties, InstalledPimiTrust trust) {
        return new PimiInstaller(required(properties.getPimisDir(), "pim.workspaces.pimis-dir"),
                properties.getAdditionalPimisDirs().stream().filter(dir -> dir != null && !dir.isBlank())
                        .map(Path::of).toList(),
                trust);
    }

    /** The licence verifier and store, present only where a licence key is configured. */
    @Configuration(proxyBeanMethods = false)
    @Conditional(LicenceKeyConfigured.class)
    public static class Licences {

        @Bean
        public PimiLicenceVerifier pimiLicenceVerifier(WorkspaceProperties properties) {
            return new PimiLicenceVerifier(properties.getLicence().getPublicKeys());
        }

        @Bean
        public PimiLicenceStore pimiLicenceStore(WorkspaceProperties properties, PimiLicenceVerifier verifier) {
            String dir = properties.getLicence().getDir();
            if (dir == null || dir.isBlank()) {
                throw new IllegalStateException("A licence key is configured, so pim.workspaces.licence.dir must be set too");
            }
            return new PimiLicenceStore(Path.of(dir), verifier);
        }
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
            return anyKey(context, "pim.workspaces.catalog.public-keys");
        }
    }

    /** True when {@code pim.workspaces.licence.public-keys} holds at least one key. */
    static final class LicenceKeyConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return anyKey(context, "pim.workspaces.licence.public-keys");
        }
    }

    private static boolean anyKey(ConditionContext context, String property) {
        return Binder.get(context.getEnvironment())
                .bind(property, Bindable.listOf(String.class))
                .map(keys -> keys.stream().anyMatch(key -> key != null && !key.isBlank()))
                .orElse(false);
    }
}
