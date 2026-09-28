package com.knoden.pim.workspaces;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds small {@code .pimi} packages (plain zips) for the tests. */
final class PimiTestPackages {

    private PimiTestPackages() {
    }

    /** A package with a {@code pimi.properties} for {@code id} and one marker resource. */
    static Path write(Path dir, String id) throws IOException {
        Files.createDirectories(dir);
        Path path = dir.resolve(id + ".pimi");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            zip.putNextEntry(new ZipEntry("pimi.properties"));
            zip.write(("id=" + id + "\nname=" + id + "\nversion=1.0.0\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("pimi-marker/" + id + ".txt"));
            zip.write(id.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return path;
    }

    static String sha256Hex(Path file) throws IOException {
        return HexFormat.of().formatHex(TrustedPimiStager.sha256(file));
    }
}
