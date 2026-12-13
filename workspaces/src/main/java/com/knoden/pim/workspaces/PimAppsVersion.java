package com.knoden.pim.workspaces;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.Properties;

/**
 * The PIM apps release (the open app layer an edition ships beside pim-core) this application runs
 * on, for the pimis' {@code apps-min}/{@code apps-max} checks. pim-core never depends on that
 * layer, so it learns the version from a resource the layer's jar carries ({@value #RESOURCE},
 * {@code version=<release>}), read from the class path the application started with.
 * <p>
 * Every pimi shares one class loader with the app layer, so a pimi built against one release of it
 * can fail at run time on another whose API changed. A pimi that declares an apps range runs only
 * where that range is met:
 * <ul>
 *     <li>an edition without the app layer (no {@value #RESOURCE}) runs none of them;</li>
 *     <li>a development build of the layer ({@code -SNAPSHOT}, as with {@code -PpimDevCheckouts})
 *     has no release to check against, so ranges pass, as with {@link PimCoreVersion};</li>
 *     <li>a release is checked against the range ({@link PimiVersions}).</li>
 * </ul>
 * A pimi that declares no apps range runs anywhere, as before this check existed.
 *
 * @param shipped whether the application ships the app layer at all
 * @param release its release version; empty for a development build or when not shipped
 */
public record PimAppsVersion(boolean shipped, Optional<String> release) {

    static final String RESOURCE = "com/knoden/pim/apps/pim-apps.properties";

    /** An application without the app layer, such as the headless government edition. */
    public static final PimAppsVersion NONE = new PimAppsVersion(false, Optional.empty());

    private static final PimAppsVersion CURRENT = load(PimAppsVersion.class.getClassLoader());

    public PimAppsVersion {
        release = shipped ? release : Optional.empty();
    }

    /** The app layer this application runs on. */
    public static PimAppsVersion current() {
        return CURRENT;
    }

    /** A shipped app layer: released if {@code version} is a release, else a development build. */
    public static PimAppsVersion of(String version) {
        return new PimAppsVersion(true, PimCoreVersion.released(version == null ? "" : version.strip()));
    }

    /** True if a pimi that declares {@code min}..{@code max} (both blank: no apps range) runs here. */
    public boolean runs(String min, String max) {
        if (isBlank(min) && isBlank(max)) {
            return true;
        }
        return shipped && release.map(version -> PimiVersions.meetsMin(version, min)
                && PimiVersions.meetsMax(version, max)).orElse(true);
    }

    /** Why a pimi with {@code min}..{@code max} doesn't run here, in the words the person sees. */
    String whyNot(String min) {
        if (!shipped) {
            return "it needs apps this edition of PIM doesn't include";
        }
        return release.filter(version -> !PimiVersions.meetsMin(version, min)).isPresent()
                ? "it needs a newer PIM"
                : "it was made for an older PIM and needs an update";
    }

    /** The version as the log names it. */
    String describe() {
        return shipped ? release.orElse("a development build") : "none";
    }

    static PimAppsVersion load(ClassLoader classLoader) {
        try (InputStream in = classLoader == null ? null : classLoader.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return NONE;
            }
            Properties properties = new Properties();
            properties.load(in);
            return of(properties.getProperty("version", ""));
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the PIM apps version", e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
