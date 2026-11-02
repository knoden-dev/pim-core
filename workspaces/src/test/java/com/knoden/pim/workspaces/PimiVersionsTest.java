package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiVersionsTest {

    @Test
    void numbersCompareAsNumbers_notAsText() {
        assertThat(PimiVersions.compare("1.10.0", "1.9.0")).isPositive();
        assertThat(PimiVersions.compare("0.9", "0.51")).isNegative();
        assertThat(PimiVersions.compare("1.4", "1.4.0")).isZero();
    }

    @Test
    void aQualifiedVersion_comesBeforeItsRelease() {
        assertThat(PimiVersions.compare("1.0.0-rc1", "1.0.0")).isNegative();
        assertThat(PimiVersions.compare("1.0.0-rc2", "1.0.0-rc1")).isPositive();
        assertThat(PimiVersions.compare("1.0.1-rc1", "1.0.0")).isPositive();
    }

    @Test
    void somethingThatIsntAVersion_isntComparable() {
        assertThat(PimiVersions.isVersion("unknown")).isFalse();
        assertThat(PimiVersions.isVersion("1.0.0 ")).isTrue();
        assertThat(PimiVersions.isVersion("1..0")).isFalse();
        assertThat(PimiVersions.isNewer("2.0.0", "unknown")).isFalse();
        assertThatThrownBy(() -> PimiVersions.compare("1.0", "later")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aBound_coversEverythingThatStartsWithIt() {
        assertThat(PimiVersions.meetsMax("0.51.9", "0.51")).isTrue();
        assertThat(PimiVersions.meetsMax("0.52.0", "0.51")).isFalse();
        assertThat(PimiVersions.meetsMin("0.51.0", "0.51")).isTrue();
        assertThat(PimiVersions.meetsMin("0.50.9", "0.51")).isFalse();
        assertThat(PimiVersions.meetsMin("0.51.2", "0.51.3")).isFalse();
        assertThat(PimiVersions.meetsMin("1.0.0", "")).isTrue();
        assertThat(PimiVersions.meetsMax("1.0.0", null)).isTrue();
    }

    @Test
    void aBound_isPlainNumbers() {
        assertThat(PimiVersions.isBound("0.51")).isTrue();
        assertThat(PimiVersions.isBound("")).isTrue();
        assertThat(PimiVersions.isBound("0.51.0-rc1")).isFalse();
        assertThat(PimiVersions.isBound(">=0.51")).isFalse();
    }

    @Test
    void aDevelopmentCore_runsEverything_aReleaseIsChecked() {
        assertThat(PimCoreVersion.runs(Optional.empty(), "9", "")).isTrue();
        assertThat(PimCoreVersion.runs(Optional.of("0.51.0"), "0.52", "")).isFalse();
        assertThat(PimCoreVersion.runs(Optional.of("0.51.0"), "0.50", "0.51")).isTrue();
    }

    @Test
    void onlyAReleaseVersion_countsAsTheCoresVersion() {
        assertThat(PimCoreVersion.released("0.51.0")).contains("0.51.0");
        assertThat(PimCoreVersion.released("0.1.0-SNAPSHOT")).isEmpty();
        assertThat(PimCoreVersion.released("${coreVersion}")).isEmpty();
        // The build wrote this jar's version: a release's in a tagged build, none in a development one.
        PimCoreVersion.current().ifPresent(version -> assertThat(version).matches("\\d+\\.\\d+\\.\\d+"));
    }
}
