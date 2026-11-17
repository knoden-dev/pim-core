package com.knoden.pim.workspaces;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.Properties;

/**
 * The PIM edition this application is, and its release: what an edition compares with the newest
 * release Knoden's catalog names ({@link com.knoden.pim.workspaces.catalog.PimiCatalog.Edition}).
 * The edition's build writes {@value #RESOURCE} at the root of its own jar:
 * <pre>
 * id=desktop
 * name=PIM Desktop
 * version=0.93.0
 * </pre>
 * An application without that file (a server built only from pim-core) or a development build (a
 * {@code -SNAPSHOT} version) has none, so it is never told about a newer release.
 *
 * @param id      the catalog's id for the edition ({@code desktop}, {@code multiuser})
 * @param name    what people call it ("PIM Desktop")
 * @param version the release running
 */
public record EditionVersion(String id, String name, String version) {

    static final String RESOURCE = "/pim-edition.properties";

    private static final Optional<EditionVersion> CURRENT = load();

    /** The edition running and its release; empty without one or in a development build. */
    public static Optional<EditionVersion> current() {
        return CURRENT;
    }

    private static Optional<EditionVersion> load() {
        Properties properties = new Properties();
        try (InputStream in = EditionVersion.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return Optional.empty();
            }
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the edition's version", e);
        }
        return of(properties.getProperty("id", ""), properties.getProperty("name", ""),
                properties.getProperty("version", ""));
    }

    /** An edition from the file's values; empty if any is missing or the version isn't a release. */
    static Optional<EditionVersion> of(String id, String name, String version) {
        if (id.isBlank() || name.isBlank()) {
            return Optional.empty();
        }
        return PimCoreVersion.released(version.strip())
                .map(release -> new EditionVersion(id.strip(), name.strip(), release));
    }
}
