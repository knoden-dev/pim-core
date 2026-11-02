package com.knoden.pim.workspaces.catalog;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/** Writes the catalog's files owner-only and in one step, so a reader sees the old file or the new, never half of one. */
final class OwnerOnlyFiles {

    private OwnerOnlyFiles() {
    }

    static void writeAtomically(Path dir, String name, byte[] bytes) throws IOException {
        Path tmp = tempFileIn(dir, name);
        try {
            Files.write(tmp, bytes);
            moveIntoPlace(tmp, dir.resolve(name));
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * An empty owner-only file beside {@code name} in {@code dir}. A missing {@code dir} is created
     * owner-only; an existing one keeps the permissions its owner gave it.
     */
    static Path tempFileIn(Path dir, String name) throws IOException {
        if (!Files.isDirectory(dir)) {
            Files.createDirectories(dir);
            if (posix()) {
                Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
            }
        }
        // createTempFile makes it rw------- on POSIX file systems.
        return Files.createTempFile(dir, name, ".tmp");
    }

    static void moveIntoPlace(Path tmp, Path target) throws IOException {
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }
}
