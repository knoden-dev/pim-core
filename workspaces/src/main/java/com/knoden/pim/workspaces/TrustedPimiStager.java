package com.knoden.pim.workspaces;

import org.apache.commons.logging.LogFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final Map<String, List<byte[]>> trustedDigests = new LinkedHashMap<>();
    private Path stagingDir;
    private int staged;

    TrustedPimiStager(Map<String, String> trusted) {
        this(trusted, Map.of(), new PimiLog(LogFactory.getLog(TrustedPimiStager.class)));
    }

    TrustedPimiStager(Map<String, String> trusted, PimiLog log) {
        this(trusted, Map.of(), log);
    }

    /**
     * @param trusted   the configured checksums ({@code pim.workspaces.trusted.*})
     * @param installed the checksums of pimis installed from a verified catalog
     *                  ({@code pim.workspaces.installed-trust-file}); a pimi matching either loads
     */
    TrustedPimiStager(Map<String, String> trusted, Map<String, String> installed, PimiLog log) {
        this.log = log;
        addAll(trusted, "configured");
        addAll(installed, "installed");
    }

    private void addAll(Map<String, String> checksums, String source) {
        checksums.forEach((id, hex) -> {
            String value = hex == null ? "" : hex.strip();
            if (SHA256_HEX.matcher(value).matches()) {
                trustedDigests.computeIfAbsent(id, unused -> new ArrayList<>())
                        .add(HexFormat.of().parseHex(value.toLowerCase(Locale.ROOT)));
            } else {
                log.warn("[pimi] The {} trusted checksum for '{}' isn't a SHA-256 hex value - "
                        + "it won't let that pimi load.", source, id);
            }
        });
    }

    /**
     * Returns the verified private copy of {@code source}, or empty if the pimi isn't trusted, its
     * checksum doesn't match, or it couldn't be copied. Every refusal is logged.
     */
    Optional<Path> stage(String pimiId, Path source) {
        List<byte[]> expected = trustedDigests.get(pimiId);
        if (expected == null) {
            log.warn("[pimi] Refused '{}' ({}): it has no trusted checksum configured "
                    + "(pim.workspaces.trusted.{}).", pimiId, source, pimiId);
            return Optional.empty();
        }
        Path folder;
        Path copy;
        try {
            // A folder per copy: several builds of one pimi (one per pimi folder) may be staged.
            folder = Files.createDirectory(stagingDir().resolve(Integer.toString(++staged)));
            folder.toFile().deleteOnExit();
            copy = folder.resolve(pimiId + ".pimi");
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
            discard(folder, copy);
            return Optional.empty();
        }
        if (expected.stream().noneMatch(digest -> MessageDigest.isEqual(digest, actual))) {
            log.warn("[pimi] Refused '{}': {} has SHA-256 {}, which isn't the trusted checksum.",
                    pimiId, source, HexFormat.of().formatHex(actual));
            discard(folder, copy);
            return Optional.empty();
        }
        return Optional.of(copy);
    }

    /** A refused copy goes at once, not at exit: it's code nobody vouched for, and a long-running
     * server would otherwise collect one per refused attempt in its temp folder. */
    private void discard(Path folder, Path copy) {
        try {
            Files.deleteIfExists(copy);
            Files.deleteIfExists(folder);
        } catch (IOException e) {
            log.warn("[pimi] Couldn't delete the refused copy {}; it goes when PIM exits.", copy, e);
        }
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
