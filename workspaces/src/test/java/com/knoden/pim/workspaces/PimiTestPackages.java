package com.knoden.pim.workspaces;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds small {@code .pimi} packages (plain zips) for the tests. */
public final class PimiTestPackages {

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

    /**
     * A package for {@code id} at {@code version}, with further {@code pimi.properties} lines
     * ({@code core-min=0.51}) and further entries (name to text), written to {@code <dir>/<id>.pimi}.
     */
    public static Path write(Path dir, String id, String version, Map<String, String> properties,
                             Map<String, String> entries) throws IOException {
        Files.createDirectories(dir);
        Path path = dir.resolve(id + ".pimi");
        StringBuilder identity = new StringBuilder("id=" + id + "\nname=" + id + "\nversion=" + version + "\n");
        properties.forEach((key, value) -> identity.append(key).append('=').append(value).append('\n'));
        Map<String, String> all = new LinkedHashMap<>();
        all.put("pimi.properties", identity.toString());
        all.put("pimi-marker/" + id + ".txt", id + " " + version);
        all.putAll(entries);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (Map.Entry<String, String> entry : all.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return path;
    }

    public static String sha256Hex(Path file) throws IOException {
        return HexFormat.of().formatHex(TrustedPimiStager.sha256(file));
    }
}
