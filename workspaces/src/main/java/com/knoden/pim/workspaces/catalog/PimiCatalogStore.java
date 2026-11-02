package com.knoden.pim.workspaces.catalog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/**
 * The catalog this installation has accepted, kept in one owner-only file with its signature.
 * A new catalog replaces it only if it verifies and its {@code catalog.sequence} is higher: an
 * older signed catalog, perhaps one still offering a build later withdrawn, can't be replayed. The
 * same sequence is accepted only for the very same bytes.
 * <p>
 * The stored copy is verified again whenever it is read, so a file edited on disk counts as no
 * catalog at all. Signature and catalog are written as one file and moved into place in one step,
 * so a crash never leaves a catalog beside the wrong signature.
 */
public final class PimiCatalogStore {

    static final String FILE = "catalog.signed";

    private final Path dir;
    private final PimiCatalogVerifier verifier;

    public PimiCatalogStore(Path dir, PimiCatalogVerifier verifier) {
        this.dir = dir;
        this.verifier = verifier;
    }

    /**
     * Verifies and keeps {@code catalog}.
     *
     * @return the accepted catalog
     * @throws PimiCatalogException if it doesn't verify, or is older than the one already kept
     */
    public synchronized PimiCatalog accept(byte[] catalog, byte[] signature) {
        PimiCatalog offered = verifier.verify(catalog, signature);
        Optional<Stored> current = read();
        if (current.isPresent()) {
            long kept = current.get().catalog().sequence();
            if (offered.sequence() < kept) {
                throw new PimiCatalogException("The catalog is older (sequence " + offered.sequence()
                        + ") than the one already accepted (sequence " + kept + ")");
            }
            if (offered.sequence() == kept && !Arrays.equals(catalog, current.get().bytes())) {
                throw new PimiCatalogException("The catalog has the same sequence (" + kept
                        + ") as the one already accepted, but different contents");
            }
        }
        write(catalog, signature);
        return offered;
    }

    /** The accepted catalog, verified again; empty if there is none or it no longer verifies. */
    public synchronized Optional<PimiCatalog> current() {
        return read().map(Stored::catalog);
    }

    private record Stored(PimiCatalog catalog, byte[] bytes) {
    }

    private Optional<Stored> read() {
        Path file = dir.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            byte[] stored = Files.readAllBytes(file);
            int newline = indexOf(stored, (byte) '\n');
            if (newline < 0) {
                return Optional.empty();
            }
            byte[] signature = Arrays.copyOfRange(stored, 0, newline);
            byte[] catalog = Arrays.copyOfRange(stored, newline + 1, stored.length);
            return Optional.of(new Stored(verifier.verify(catalog, signature), catalog));
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the accepted catalog in " + dir, e);
        } catch (PimiCatalogException e) {
            return Optional.empty();
        }
    }

    /** The base64 signature on the first line, then the catalog's exact bytes. */
    private void write(byte[] catalog, byte[] signature) {
        byte[] line = (new String(signature, StandardCharsets.US_ASCII).replaceAll("\\s", "") + "\n")
                .getBytes(StandardCharsets.US_ASCII);
        byte[] stored = Arrays.copyOf(line, line.length + catalog.length);
        System.arraycopy(catalog, 0, stored, line.length, catalog.length);
        try {
            OwnerOnlyFiles.writeAtomically(dir, FILE, stored);
        } catch (IOException e) {
            throw new UncheckedIOException("Can't keep the accepted catalog in " + dir, e);
        }
    }

    private static int indexOf(byte[] bytes, byte wanted) {
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == wanted) {
                return i;
            }
        }
        return -1;
    }
}
