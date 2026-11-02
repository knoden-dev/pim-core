package com.knoden.pim.workspaces;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.Properties;

/**
 * The pim-core release this application runs on, for the pimis' {@code core-min}/{@code core-max}
 * checks. The build writes it into this module's jar ({@value #RESOURCE}).
 * <p>
 * A development build (a {@code -SNAPSHOT} version, as with {@code -PpimDevCheckouts}) has no
 * release version: it reports none, and range checks pass, so a pimi can be tried against a core
 * change before that core is released. A release always reports its version and is always checked.
 */
public final class PimCoreVersion {

    static final String RESOURCE = "pim-core.properties";

    private static final Optional<String> CURRENT = load();

    private PimCoreVersion() {
    }

    /** The released pim-core version, or empty in a development build. */
    public static Optional<String> current() {
        return CURRENT;
    }

    /** True if this core is within {@code min}..{@code max} (see {@link PimiVersions}). */
    public static boolean runs(String min, String max) {
        return runs(CURRENT, min, max);
    }

    /** True if {@code core} is within {@code min}..{@code max}; always true for a development build (empty). */
    public static boolean runs(Optional<String> core, String min, String max) {
        return core.map(version -> PimiVersions.meetsMin(version, min) && PimiVersions.meetsMax(version, max))
                .orElse(true);
    }

    private static Optional<String> load() {
        Properties properties = new Properties();
        try (InputStream in = PimCoreVersion.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return Optional.empty();
            }
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read pim-core's version", e);
        }
        String version = properties.getProperty("version", "").strip();
        return released(version);
    }

    static Optional<String> released(String version) {
        return PimiVersions.isVersion(version) && !version.contains("-") ? Optional.of(version) : Optional.empty();
    }
}
