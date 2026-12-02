package com.knoden.pim.security.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortableArchiveTest {

    private static final char[] PASS = "correct horse battery".toCharArray();
    private static final PortableArchive.Limits ROOMY = new PortableArchive.Limits(10_000_000, 5_000_000, 100);

    @TempDir Path source;
    @TempDir Path target;

    private byte[] exportOf(Path folder) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PortableArchive.write(folder, out, PASS);
        return out.toByteArray();
    }

    private void fill() throws IOException {
        Files.createDirectories(source.resolve("storage/rows"));
        Files.writeString(source.resolve("storage/rows/notes.jsonl"), "{\"text\":\"hello\"}\n");
        Files.createDirectories(source.resolve("memory"));
        Files.writeString(source.resolve("memory/memory.jsonl"), "{}\n");
        byte[] big = new byte[3 * BackupCipher.CHUNK + 17];
        new SecureRandom().nextBytes(big);
        Files.createDirectories(source.resolve("storage/files/documents/uploads"));
        Files.write(source.resolve("storage/files/documents/uploads/big.bin"), big);
    }

    @Test
    void whatGoesIn_comesOutTheSame() throws IOException {
        fill();

        PortableArchive.read(new ByteArrayInputStream(exportOf(source)), PASS, target, ROOMY);

        for (String name : new String[]{"storage/rows/notes.jsonl", "memory/memory.jsonl", "storage/files/documents/uploads/big.bin"}) {
            assertThat(Files.readAllBytes(target.resolve(name))).isEqualTo(Files.readAllBytes(source.resolve(name)));
        }
    }

    @Test
    void anotherPassphrase_doesntOpenIt_andLeavesNothing() throws IOException {
        fill();
        byte[] file = exportOf(source);

        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), "wrong passphrase".toCharArray(), target, ROOMY))
                .isInstanceOf(PortableArchive.Refused.class).hasMessageContaining("passphrase");
        assertThat(target).isEmptyDirectory();
    }

    @Test
    void aChangedByte_orACutOffEnd_isRefused_andLeavesNothing() throws IOException {
        fill();
        byte[] file = exportOf(source);
        byte[] changed = file.clone();
        changed[changed.length / 2] ^= 1;
        byte[] cut = Arrays.copyOf(file, file.length - 100);
        byte[] longer = Arrays.copyOf(file, file.length + 1);

        for (byte[] bad : new byte[][]{changed, cut, longer}) {
            assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(bad), PASS, target, ROOMY))
                    .isInstanceOf(PortableArchive.Refused.class);
            assertThat(target).isEmptyDirectory();
        }
    }

    @Test
    void somethingElse_isntAnExport() {
        byte[] notOne = "PK\u0003\u0004 just a zip".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(notOne), PASS, target, ROOMY))
                .isInstanceOf(PortableArchive.Refused.class).hasMessageContaining("isn't a PIM export");
    }

    @Test
    void moreThanTheLimits_isRefused_whateverTheZipClaims() throws IOException {
        fill();
        byte[] file = exportOf(source);

        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target,
                new PortableArchive.Limits(10_000_000, 1_000_000, 100))).isInstanceOf(PortableArchive.Refused.class);
        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target,
                new PortableArchive.Limits(1_000_000, 5_000_000, 100))).isInstanceOf(PortableArchive.Refused.class);
        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target,
                new PortableArchive.Limits(10_000_000, 5_000_000, 2))).isInstanceOf(PortableArchive.Refused.class);
        assertThat(target).isEmptyDirectory();
    }

    // Someone who knows the passphrase can build any zip: names leaving the folder are refused.
    @Test
    void entryNamesThatLeaveTheFolder_areRefused() throws IOException {
        for (String evil : new String[]{"../escape.txt", "/etc/passwd", "a/../../b", "a\\..\\b", "c:x", "a//b", "a/./b"}) {
            byte[] file = handMade(evil);
            assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target, ROOMY))
                    .as(evil).isInstanceOf(PortableArchive.Refused.class);
            assertThat(target).isEmptyDirectory();
            assertThat(target.getParent().resolve("escape.txt")).doesNotExist();
        }
    }

    @Test
    void theSameNameTwice_isRefused() throws IOException {
        byte[] file = handMade("a.txt", "a.txt");

        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target, ROOMY))
                .isInstanceOf(PortableArchive.Refused.class);
    }

    @Test
    void aLinkInTheFolderToExport_isRefused() throws IOException {
        fill();
        Files.createSymbolicLink(source.resolve("storage/elsewhere"), Path.of("/etc"));

        assertThatThrownBy(() -> exportOf(source)).isInstanceOf(IOException.class);
    }

    @Test
    void aShortPassphrase_isRefusedWhenExporting() {
        assertThatThrownBy(() -> PortableArchive.write(source, new ByteArrayOutputStream(), "short".toCharArray()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theFolderToOpenInto_mustBeEmpty() throws IOException {
        fill();
        byte[] file = exportOf(source);
        Files.writeString(target.resolve("already.txt"), "x");

        assertThatThrownBy(() -> PortableArchive.read(new ByteArrayInputStream(file), PASS, target, ROOMY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(target.resolve("already.txt")).exists();
    }

    /** A correctly encrypted file around a zip with the given entry names, as an attacker would make. */
    private static byte[] handMade(String... names) throws IOException {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{'P', 'I', 'M', 'E', 'X', 1});
        out.write(ByteBuffer.allocate(20).put(salt).putInt(PortableArchive.ITERATIONS).array());
        RecoveryKey key = RecoveryKey.fromPassphrase(PASS, salt, PortableArchive.ITERATIONS);
        try (OutputStream encrypting = BackupCipher.encrypting(out, key);
             ZipOutputStream zip = new ZipOutputStream(encrypting)) {
            for (String name : names) {
                ZipEntry entry = new ZipEntry(name); // ZipEntry checks nothing about the name
                zip.putNextEntry(entry);
                zip.write("evil".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (java.util.zip.ZipException duplicate) {
            // ZipOutputStream itself refuses a duplicate name; write that case without it below.
            return handMadeDuplicate(salt, key, names[0]);
        }
        return out.toByteArray();
    }

    private static byte[] handMadeDuplicate(byte[] salt, RecoveryKey key, String name) throws IOException {
        // Two zips back to back decrypt as one stream whose entries repeat the name.
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        for (int i = 0; i < 2; i++) {
            ByteArrayOutputStream one = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(one)) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write("evil".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            byte[] bytes = one.toByteArray();
            // Keep only the local entry (before the central directory) of the first copy.
            plain.write(i == 0 ? Arrays.copyOf(bytes, localPartLength(bytes)) : bytes);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{'P', 'I', 'M', 'E', 'X', 1});
        out.write(ByteBuffer.allocate(20).put(salt).putInt(PortableArchive.ITERATIONS).array());
        try (OutputStream encrypting = BackupCipher.encrypting(out, key)) {
            encrypting.write(plain.toByteArray());
        }
        return out.toByteArray();
    }

    private static int localPartLength(byte[] zip) {
        for (int i = 0; i + 3 < zip.length; i++) {
            if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 1 && zip[i + 3] == 2) {
                return i;
            }
        }
        return zip.length;
    }
}
