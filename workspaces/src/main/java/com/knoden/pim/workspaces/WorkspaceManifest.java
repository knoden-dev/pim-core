package com.knoden.pim.workspaces;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

/**
 * Which pimi ids belong to a workspace, at {@code <workspaces dir>/<id>.properties} (see
 * {@link WorkspaceProperties#getDir()}) - a reference list, not a copy of the {@code .pimi} files
 * themselves. A workspace used to be a subdirectory holding its own physical {@code .pimi} copies,
 * but a pimi legitimately belonging to more than one workspace (e.g. "mail" in both a "work" and a
 * "personal" workspace) meant that model could only represent that by duplicating the same jar
 * under multiple directories - real disk waste, and two on-disk copies that could quietly drift
 * version out of sync with each other. Every {@code .pimi} instead lives exactly once, in the
 * shared pool at {@link WorkspaceProperties#getPimisDir()}, and a workspace is just this manifest -
 * the list of pimi ids that pool member it references. See
 * {@link WorkspaceClasspathEnvironmentPostProcessor} for where the two get joined back together.
 * <p>
 * Plain {@link Properties}, like the other small sidecar files here (see
 * {@link WorkspaceSelectionPreferences}). {@code id} is carried in the file
 * content as well as being inferable from the filename, same belt-and-suspenders as
 * {@code pimi.properties}/{@link PimiPackageReader} - falls back to the filename stem if the
 * content is missing or blank.
 * <p>
 * {@code name} is what the user typed ("Just my diary"); the id is that name made file-safe
 * ("just-my-diary"). A manifest without a name (written before names were stored, or by the
 * two-argument constructor) is named after its id made readable ("Just my diary"), and so is one
 * whose stored name is just its id: PIM Desktop rewrote older manifests with the id as their name.
 * The typed name of such a workspace is gone; this is the closest one (pim-desktop #5).
 * <p>
 * A workspace holds at most {@value #MAX_PIMIS} pimis: with chat, that is eight apps, each a button
 * on the nav bar. A manifest may still list more (one written before the limit, or by hand); the
 * loader then opens only the first {@value #MAX_PIMIS} that load and says which it left out, and
 * an edition asks the user to choose ({@link #overLimit()}).
 */
public record WorkspaceManifest(String id, String name, List<String> pimiIds) {

    /** The most pimis a workspace holds; with chat, eight apps on the nav bar. */
    public static final int MAX_PIMIS = 7;

    private static final int CURRENT_VERSION = 1;

    public WorkspaceManifest {
        if (name == null || name.isBlank()) {
            name = nameFromId(id);
        }
    }

    /** A workspace named after its id. */
    public WorkspaceManifest(String id, List<String> pimiIds) {
        this(id, null, pimiIds);
    }

    /** The same workspace, keeping its id and name, with these pimis. */
    public WorkspaceManifest withPimiIds(List<String> pimiIds) {
        return new WorkspaceManifest(id, name, pimiIds);
    }

    /** Lists more pimis than a workspace holds ({@value #MAX_PIMIS}): someone must choose which stay. */
    public boolean overLimit() {
        return pimiIds.size() > MAX_PIMIS;
    }

    /** Holds as many pimis as it can: adding one means removing another first. */
    public boolean full() {
        return pimiIds.size() >= MAX_PIMIS;
    }

    public static Optional<WorkspaceManifest> readFrom(Path path, String fallbackId) {
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException e) {
            return Optional.empty();
        }
        if (!String.valueOf(CURRENT_VERSION).equals(p.getProperty("pim.workspace.version"))) {
            return Optional.empty();
        }
        String id = p.getProperty("pim.workspace.id");
        if (id == null || id.isBlank()) {
            id = fallbackId;
        }
        String pimiIdsRaw = p.getProperty("pim.workspace.pimiIds", "");
        List<String> pimiIds = pimiIdsRaw.isBlank()
                ? List.of()
                : Arrays.stream(pimiIdsRaw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        String name = p.getProperty("pim.workspace.name");
        return Optional.of(new WorkspaceManifest(id, id.equals(name) ? null : name, pimiIds));
    }

    /** The id made readable: "just-my-diary" is "Just my diary", "home" is "Home". */
    static String nameFromId(String id) {
        String words = id == null ? "" : id.replace('-', ' ').strip();
        return words.isEmpty() ? id : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    public void writeTo(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Properties p = new Properties();
        p.setProperty("pim.workspace.version", String.valueOf(CURRENT_VERSION));
        p.setProperty("pim.workspace.id", id);
        p.setProperty("pim.workspace.name", name);
        p.setProperty("pim.workspace.pimiIds", String.join(",", pimiIds));

        Path tmp = Files.createTempFile(path.getParent(), "workspace-manifest", ".properties.tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            p.store(out, "PIM workspace manifest");
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
