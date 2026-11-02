package com.knoden.pim.workspaces.catalog;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Installs a pimi the edition has fetched for a verified catalog's entry: copies it into the pimi
 * folder ({@code pim.workspaces.pimis-dir}) under its id, then trusts its checksum
 * ({@link InstalledPimiTrust}). The kernel never downloads anything itself; the edition fetches the
 * entry's {@code file} its own way (or an administrator imports it) and hands the result here.
 * <p>
 * The copy, not the file handed in, is hashed and compared with the catalog's checksum, so nothing
 * can be swapped in between check and use. A mismatch leaves no file and no trust behind. The
 * package goes into place before its checksum is trusted: a crash between the two leaves a pimi
 * the loader refuses, never trust in a file that isn't there.
 */
public final class PimiInstaller {

    private final Path pimisDir;
    private final InstalledPimiTrust trust;

    public PimiInstaller(Path pimisDir, InstalledPimiTrust trust) {
        this.pimisDir = pimisDir;
        this.trust = trust;
    }

    /**
     * @return the installed package, {@code <pimis-dir>/<id>.pimi}
     * @throws PimiCatalogException if the catalog doesn't offer {@code pimiId}, or {@code fetched}
     *                              isn't the build it vouches for
     */
    public Path install(PimiCatalog catalog, String pimiId, Path fetched) {
        PimiCatalog.Entry entry = catalog.pimi(pimiId).orElseThrow(() ->
                new PimiCatalogException("The catalog doesn't offer a pimi called '" + pimiId + "'"));
        String name = entry.id() + ".pimi";
        try {
            Path copy = OwnerOnlyFiles.tempFileIn(pimisDir, name);
            try {
                Files.copy(fetched, copy, StandardCopyOption.REPLACE_EXISTING);
                String actual = sha256Hex(copy);
                if (!actual.equals(entry.sha256())) {
                    throw new PimiCatalogException("The file fetched for '" + entry.id()
                            + "' isn't the build the catalog vouches for (SHA-256 " + actual + ")");
                }
                Path installed = pimisDir.resolve(name);
                OwnerOnlyFiles.moveIntoPlace(copy, installed);
                trust.trust(entry.id(), entry.sha256());
                return installed;
            } finally {
                Files.deleteIfExists(copy);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Can't install '" + entry.id() + "' into " + pimisDir, e);
        }
    }

    private static String sha256Hex(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every Java platform", e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
