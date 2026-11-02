package com.knoden.pim.workspaces.catalog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * The checksums of pimis installed from a verified catalog ({@code <pimi id>=<sha256 hex>}), in the
 * owner-only file {@code pim.workspaces.installed-trust-file}. The loader trusts these beside the
 * configured {@code pim.workspaces.trusted.*}: a pimi loads if its file matches either.
 * <p>
 * Only {@link PimiInstaller} writes it, after the package's checksum matched a verified catalog's,
 * so every entry traces back to a publisher's signature. Anyone able to write this file could
 * equally write the application's configuration; it lives beside it, with the same protection.
 * One checksum per id: installing a newer build replaces the older one's trust.
 */
public final class InstalledPimiTrust {

    private final Path file;

    public InstalledPimiTrust(Path file) {
        this.file = file;
    }

    /** The installed checksums by pimi id; empty if the file doesn't exist. */
    public static Map<String, String> read(Path file) {
        Map<String, String> trusted = new TreeMap<>();
        if (!Files.isRegularFile(file)) {
            return trusted;
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the installed pimis' checksums in " + file, e);
        }
        properties.stringPropertyNames().forEach(id -> trusted.put(id, properties.getProperty(id).strip()));
        return trusted;
    }

    public Map<String, String> read() {
        return read(file);
    }

    /** Trusts {@code sha256Hex} for {@code pimiId}, replacing any checksum installed for it before. */
    synchronized void trust(String pimiId, String sha256Hex) {
        Properties properties = new Properties();
        read().forEach(properties::setProperty);
        properties.setProperty(pimiId, sha256Hex);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            properties.store(out, "Checksums of pimis installed from a verified catalog (see InstalledPimiTrust)");
            Path dir = file.toAbsolutePath().getParent();
            OwnerOnlyFiles.writeAtomically(dir, file.getFileName().toString(), out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("Can't record the installed pimi's checksum in " + file, e);
        }
    }
}
