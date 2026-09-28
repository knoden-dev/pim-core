package com.knoden.pim.workspaces;

import org.apache.commons.logging.LogFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Admits a {@code .pimi} to the class path only if its SHA-256 matches the one configured for its
 * id ({@code pim.workspaces.trusted.<id>}, see {@link WorkspaceProperties}). Upstream PIM loaded
 * every package in the folder unchecked.
 * <p>
 * The package is first copied into a private staging folder (owner-only on POSIX), and the copy is
 * what gets hashed and then loaded. Checking the original and loading it afterwards would leave a
 * window in which the file could be swapped for another after the check passed.
 * <p>
 * SHA-256 is available from every FIPS 140-3 validated provider.
 */
class TrustedPimiStager {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-fA-F]{64}$");

    private final PimiLog log;
    private final Map<String, byte[]> trustedDigests = new LinkedHashMap<>();
    private Path stagingDir;

    TrustedPimiStager(Map<String, String> trusted) {
        this(trusted, new PimiLog(LogFactory.getLog(TrustedPimiStager.class)));
    }

    TrustedPimiStager(Map<String, String> trusted, PimiLog log) {
        this.log = log;
        trusted.forEach((id, hex) -> {
            String value = hex == null ? "" : hex.strip();
            if (SHA256_HEX.matcher(value).matches()) {
                trustedDigests.put(id, HexFormat.of().parseHex(value.toLowerCase(Locale.ROOT)));
            } else {
                log.warn("[pimi] The trusted checksum configured for '{}' isn't a SHA-256 hex value - "
                        + "that pimi won't load.", id);
            }
        });
    }

    /**
     * Returns the verified private copy of {@code source}, or empty if the pimi isn't trusted, its
     * checksum doesn't match, or it couldn't be copied. Every refusal is logged.
     */
    Optional<Path> stage(String pimiId, Path source) {
        byte[] expected = trustedDigests.get(pimiId);
        if (expected == null) {
            log.warn("[pimi] Refused '{}' ({}): it has no trusted checksum configured "
                    + "(pim.workspaces.trusted.{}).", pimiId, source, pimiId);
            return Optional.empty();
        }
        Path copy;
        try {
            copy = stagingDir().resolve(pimiId + ".pimi");
            Files.copy(source, copy);
            copy.toFile().deleteOnExit();
        } catch (IOException e) {
            log.warn("[pimi] Refused '{}': couldn't make a private copy of {}.", pimiId, source, e);
            return Optional.empty();
        }
        byte[] actual;
        try {
            actual = sha256(copy);
        } catch (IOException e) {
            log.warn("[pimi] Refused '{}': couldn't read {}.", pimiId, copy, e);
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            log.warn("[pimi] Refused '{}': {} has SHA-256 {}, which isn't the trusted checksum.",
                    pimiId, source, HexFormat.of().formatHex(actual));
            return Optional.empty();
        }
        return Optional.of(copy);
    }

    private Path stagingDir() throws IOException {
        if (stagingDir == null) {
            // createTempDirectory makes it owner-only (rwx------) on POSIX file systems.
            stagingDir = Files.createTempDirectory("pim-pimis-");
            // Registered before its files, so it's deleted after them at exit (reverse order).
            stagingDir.toFile().deleteOnExit();
        }
        return stagingDir;
    }

    static byte[] sha256(Path file) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every Java platform", e);
        }
    }
}
