package com.knoden.pim.workspaces;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PimAppsVersionTest {

    @TempDir
    Path tempDir;

    @Test
    void readsTheReleaseTheAppsJarCarries() throws IOException {
        assertThat(loadWith("version=0.43.0\n")).isEqualTo(new PimAppsVersion(true, Optional.of("0.43.0")));
    }

    @Test
    void aDevelopmentBuild_isShippedWithoutARelease() throws IOException {
        assertThat(loadWith("version=0.44.0-SNAPSHOT\n")).isEqualTo(new PimAppsVersion(true, Optional.empty()));
    }

    // pim-core's own tests run without the apps layer, as the government edition does.
    @Test
    void withoutTheResource_noAppsAreShipped() {
        assertThat(PimAppsVersion.current()).isEqualTo(PimAppsVersion.NONE);
    }

    @Test
    void aPimiWithoutAnAppsRange_runsEverywhere() {
        assertThat(PimAppsVersion.NONE.runs("", "")).isTrue();
        assertThat(PimAppsVersion.of("0.43.0").runs(null, " ")).isTrue();
    }

    @Test
    void aReleaseIsCheckedAgainstTheRange() {
        PimAppsVersion apps = PimAppsVersion.of("0.43.1");

        assertThat(apps.runs("0.43", "0.43")).isTrue();
        assertThat(apps.runs("0.44", "")).isFalse();
        assertThat(apps.runs("", "0.42")).isFalse();
        assertThat(PimAppsVersion.NONE.runs("0.43", "")).isFalse();
        assertThat(PimAppsVersion.of("0.44.0-SNAPSHOT").runs("9.0", "")).isTrue();
    }

    private PimAppsVersion loadWith(String properties) throws IOException {
        Path resource = tempDir.resolve(PimAppsVersion.RESOURCE);
        Files.createDirectories(resource.getParent());
        Files.writeString(resource, properties);
        try (URLClassLoader loader = new URLClassLoader(new URL[] {tempDir.toUri().toURL()}, null)) {
            return PimAppsVersion.load(loader);
        }
    }
}
