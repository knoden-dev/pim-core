package com.knoden.pim.workspaces;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.Properties;

/**
 * Which workspace (a manifest under {@link WorkspaceProperties#getDir()}) is active for the next
 * launch, in the file named by {@link WorkspaceProperties#getSelectionFile()}. Written by the
 * application's own workspace picker, which runs before {@code SpringApplication.run()} (upstream
 * PIM's is {@code WorkspaceSelectionOrchestrator} in its engine module); this class is just the
 * persisted-preference half of that mechanism. Plain {@link Properties}. Upstream fixed the file at
 * {@code ~/.pim/workspace-selection.properties}.
 */
public record WorkspaceSelectionPreferences(String activeWorkspaceId) {

    private static final int CURRENT_VERSION = 1;

    public static Optional<WorkspaceSelectionPreferences> readFrom(Path path) {
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException e) {
            return Optional.empty();
        }
        if (!String.valueOf(CURRENT_VERSION).equals(p.getProperty("pim.workspaceselection.version"))) {
            return Optional.empty();
        }
        String activeWorkspaceId = p.getProperty("pim.workspaceselection.activeWorkspaceId");
        if (activeWorkspaceId == null || activeWorkspaceId.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new WorkspaceSelectionPreferences(activeWorkspaceId));
    }

    public void writeTo(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Properties p = new Properties();
        p.setProperty("pim.workspaceselection.version", String.valueOf(CURRENT_VERSION));
        p.setProperty("pim.workspaceselection.activeWorkspaceId", activeWorkspaceId);

        Path tmp = Files.createTempFile(path.getParent(), "workspace-selection", ".properties.tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            p.store(out, "PIM active workspace selection");
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
