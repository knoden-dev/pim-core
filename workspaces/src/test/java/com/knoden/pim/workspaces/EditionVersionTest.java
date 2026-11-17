package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EditionVersionTest {

    @Test
    void aRelease_isTheEditionRunning() {
        assertThat(EditionVersion.of("desktop", "PIM Desktop", " 0.93.0 "))
                .contains(new EditionVersion("desktop", "PIM Desktop", "0.93.0"));
    }

    @Test
    void aDevelopmentBuild_orAnIncompleteFile_isNoEdition() {
        assertThat(EditionVersion.of("desktop", "PIM Desktop", "0.93.0-SNAPSHOT")).isEmpty();
        assertThat(EditionVersion.of("desktop", "PIM Desktop", "${version}")).isEmpty();
        assertThat(EditionVersion.of("", "PIM Desktop", "0.93.0")).isEmpty();
        assertThat(EditionVersion.of("desktop", " ", "0.93.0")).isEmpty();
    }

    @Test
    void pimCoreItself_shipsNoEditionFile() {
        assertThat(EditionVersion.current()).isEmpty();
    }
}
