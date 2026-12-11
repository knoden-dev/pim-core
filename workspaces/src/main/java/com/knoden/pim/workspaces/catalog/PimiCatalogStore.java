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

    /**
     * Verifies and keeps a catalog in its published form, {@code catalog.signed}: the base64
     * signature on the first line, then the catalog's exact bytes - the form this store keeps it in,
     * so a reader never gets a catalog beside the wrong signature.
     *
     * @throws PimiCatalogException as {@link #accept}, or if the file has no signature line
     */
    public PimiCatalog acceptSigned(byte[] signed) {
        Signed parts = split(signed).orElseThrow(() ->
                new PimiCatalogException("The signed catalog has no signature line"));
        return accept(parts.catalog(), parts.signature());
    }

    /** The published form of {@code catalog} under {@code signature}: see {@link #acceptSigned}. */
    public static byte[] signedForm(byte[] catalog, byte[] signature) {
        byte[] line = (new String(signature, StandardCharsets.US_ASCII).replaceAll("\\s", "") + "\n")
                .getBytes(StandardCharsets.US_ASCII);
        byte[] signed = Arrays.copyOf(line, line.length + catalog.length);
        System.arraycopy(catalog, 0, signed, line.length, catalog.length);
        return signed;
    }

    /** A file in signed form, split into its signature line and the signed bytes after it. */
    record Signed(byte[] signature, byte[] catalog) {
    }

    /** Splits a file in signed form; empty if it has no signature line. */
    static Optional<Signed> split(byte[] signed) {
        int newline = indexOf(signed, (byte) '\n');
        if (newline < 0) {
            return Optional.empty();
        }
        return Optional.of(new Signed(Arrays.copyOfRange(signed, 0, newline),
                Arrays.copyOfRange(signed, newline + 1, signed.length)));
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
            Optional<Signed> parts = split(Files.readAllBytes(file));
            if (parts.isEmpty()) {
                return Optional.empty();
            }
            byte[] catalog = parts.get().catalog();
            return Optional.of(new Stored(verifier.verify(catalog, parts.get().signature()), catalog));
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the accepted catalog in " + dir, e);
        } catch (PimiCatalogException e) {
            return Optional.empty();
        }
    }

    private void write(byte[] catalog, byte[] signature) {
        try {
            OwnerOnlyFiles.writeAtomically(dir, FILE, signedForm(catalog, signature));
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
