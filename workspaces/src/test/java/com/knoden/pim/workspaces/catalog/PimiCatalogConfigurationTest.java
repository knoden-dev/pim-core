package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.WorkspaceProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiCatalogConfigurationTest {

    @TempDir
    Path dir;

    @Configuration
    @EnableConfigurationProperties(WorkspaceProperties.class)
    @Import(PimiCatalogConfiguration.class)
    static class App {
    }

    private AnnotationConfigApplicationContext start(MockEnvironment environment) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        context.register(App.class);
        context.refresh();
        return context;
    }

    private MockEnvironment withFolders() {
        return new MockEnvironment()
                .withProperty("pim.workspaces.catalog.dir", dir.resolve("catalog").toString())
                .withProperty("pim.workspaces.pimis-dir", dir.resolve("pimis").toString())
                .withProperty("pim.workspaces.installed-trust-file", dir.resolve("trust.properties").toString());
    }

    @Test
    void withAKey_theInstallerIsThere() {
        MockEnvironment environment = withFolders()
                .withProperty("pim.workspaces.catalog.public-keys[0]", CatalogKeys.p256().publicKey());

        try (AnnotationConfigApplicationContext context = start(environment)) {
            assertThat(context.getBeansOfType(PimiInstaller.class)).hasSize(1);
            assertThat(context.getBeansOfType(PimiCatalogStore.class)).hasSize(1);
        }
    }

    @Test
    void withoutAKey_nothingCanBeInstalledFromACatalog() {
        try (AnnotationConfigApplicationContext context = start(withFolders())) {
            assertThat(context.getBeansOfType(PimiInstaller.class)).isEmpty();
            assertThat(context.getBeansOfType(PimiCatalogVerifier.class)).isEmpty();
        }
    }

    @Test
    void aKeyWithoutTheFolders_stopsTheStart() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("pim.workspaces.catalog.public-keys", CatalogKeys.p256().publicKey());

        assertThatThrownBy(() -> start(environment).close()).hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause().hasMessageContaining("must be set");
    }

    @Test
    void aKeyOnTheWrongCurve_stopsTheStart() {
        MockEnvironment environment = withFolders()
                .withProperty("pim.workspaces.catalog.public-keys[0]", CatalogKeys.generate("secp384r1").publicKey());

        assertThatThrownBy(() -> start(environment).close()).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withALicenceKey_paidPimisCanBeInstalledUnderImportedLicences() {
        MockEnvironment environment = withFolders()
                .withProperty("pim.workspaces.catalog.public-keys[0]", CatalogKeys.p256().publicKey())
                .withProperty("pim.workspaces.licence.public-keys[0]", CatalogKeys.p256().publicKey())
                .withProperty("pim.workspaces.licence.dir", dir.resolve("licences").toString());

        try (AnnotationConfigApplicationContext context = start(environment)) {
            assertThat(context.getBeansOfType(PimiLicenceStore.class)).hasSize(1);
            assertThat(context.getBeansOfType(PimiInstaller.class)).hasSize(1);
        }
    }

    @Test
    void withoutALicenceKey_thereIsNoLicenceStore() {
        MockEnvironment environment = withFolders()
                .withProperty("pim.workspaces.catalog.public-keys[0]", CatalogKeys.p256().publicKey());

        try (AnnotationConfigApplicationContext context = start(environment)) {
            assertThat(context.getBeansOfType(PimiLicenceStore.class)).isEmpty();
        }
    }

    @Test
    void aLicenceKeyWithoutItsFolder_stopsTheStart() {
        MockEnvironment environment = withFolders()
                .withProperty("pim.workspaces.catalog.public-keys[0]", CatalogKeys.p256().publicKey())
                .withProperty("pim.workspaces.licence.public-keys[0]", CatalogKeys.p256().publicKey());

        assertThatThrownBy(() -> start(environment).close()).rootCause()
                .hasMessageContaining("pim.workspaces.licence.dir must be set");
    }
}
