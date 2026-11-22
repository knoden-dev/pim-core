package com.knoden.pim.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * The keystore is made owner-only where the file system has POSIX permissions, and left as it is
 * where it has none (Windows), where setting them threw and stopped PIM Desktop's first start.
 */
class OwnerOnlyTest {

    @TempDir
    Path tempDir;

    @Test
    void ownerOnly_posixFileSystem_leavesOnlyTheOwner() throws IOException {
        assumeThat(tempDir.getFileSystem().supportedFileAttributeViews()).contains("posix");
        Path file = Files.createFile(tempDir.resolve("keystore.p12"));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-rw-"));

        SecurityConfiguration.ownerOnly(file, "rw-------");

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
    }

    // Written first and restricted after, a new keystore was readable by others while it was written.
    @Test
    void aNewKeystore_isOwnerOnlyFromTheStart_andLeavesNoTemporaryFile() throws Exception {
        assumeThat(tempDir.getFileSystem().supportedFileAttributeViews()).contains("posix");
        java.security.KeyStore keyStore = java.security.KeyStore.getInstance("PKCS12");
        keyStore.load(null, "a-test-only-password".toCharArray());
        Path file = tempDir.resolve("keystore.p12");

        SecurityConfiguration.storeNew(keyStore, file, "a-test-only-password".toCharArray());

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
        try (var left = Files.list(tempDir)) {
            assertThat(left).containsExactly(file);
        }
    }

    @Test
    void ownerOnly_fileSystemWithoutPosix_doesNothing() throws IOException {
        // A zip file system has no POSIX permissions, as NTFS hasn't.
        URI zip = URI.create("jar:" + tempDir.resolve("no-posix.zip").toUri());
        try (FileSystem noPosix = FileSystems.newFileSystem(zip, Map.of("create", "true"))) {
            assertThat(noPosix.supportedFileAttributeViews()).doesNotContain("posix");
            Path file = Files.createFile(noPosix.getPath("keystore.p12"));

            SecurityConfiguration.ownerOnly(file, "rw-------");

            assertThat(Files.exists(file)).isTrue();
        }
    }
}
