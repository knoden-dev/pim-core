package com.knoden.pim.workspaces.catalog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The licences this installation has been given, each kept in its own owner-only file
 * ({@code <licence.id>.licence}) in signed form: the base64 signature on the first line, then the
 * licence's exact bytes, as the issuer sends it ({@link PimiCatalogStore#signedForm}).
 * <p>
 * Every valid licence is kept: a renewal is a new file, and the latest {@code updates-until} among
 * the licences that list a pimi is what counts for it ({@link #updatesUntil}), so an older file
 * never needs deleting. A licence id names one licence: the same file again is accepted as it is,
 * different contents under a kept id are refused. Stored files are verified again whenever they're
 * read, so a file edited on disk counts as no licence at all.
 */
public final class PimiLicenceStore {

    static final String SUFFIX = ".licence";

    private final Path dir;
    private final PimiLicenceVerifier verifier;

    public PimiLicenceStore(Path dir, PimiLicenceVerifier verifier) {
        this.dir = dir;
        this.verifier = verifier;
    }

    /**
     * Verifies and keeps a licence in signed form, the file the issuer sends.
     *
     * @return the accepted licence
     * @throws PimiLicenceException if it has no signature line, doesn't verify, isn't a valid
     *                              licence, or reuses the id of a different licence already kept
     */
    public synchronized PimiLicence importSigned(byte[] signed) {
        PimiCatalogStore.Signed parts = PimiCatalogStore.split(signed).orElseThrow(() ->
                new PimiLicenceException("The licence file has no signature line"));
        PimiLicence licence = verifier.verify(parts.catalog(), parts.signature());
        Path file = dir.resolve(licence.id() + SUFFIX);
        try {
            if (Files.isRegularFile(file)) {
                Optional<PimiCatalogStore.Signed> kept = PimiCatalogStore.split(Files.readAllBytes(file));
                if (kept.isPresent() && Arrays.equals(kept.get().catalog(), parts.catalog())) {
                    return licence;
                }
                if (read(file).isPresent()) {
                    throw new PimiLicenceException("A different licence with the id " + licence.id()
                            + " is already here");
                }
            }
            OwnerOnlyFiles.writeAtomically(dir, file.getFileName().toString(),
                    PimiCatalogStore.signedForm(parts.catalog(), parts.signature()));
            return licence;
        } catch (IOException e) {
            throw new UncheckedIOException("Can't keep the licence in " + dir, e);
        }
    }

    /** Every kept licence that still verifies, newest {@code updates-until} first. */
    public synchronized List<PimiLicence> licences() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<PimiLicence> licences = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(SUFFIX)).sorted().toList()) {
                // A copy kept under another file name counts once.
                read(file).filter(licence -> licences.stream().noneMatch(seen -> seen.id().equals(licence.id())))
                        .ifPresent(licences::add);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the licences in " + dir, e);
        }
        licences.sort(Comparator.comparing(PimiLicence::updatesUntil).reversed().thenComparing(PimiLicence::id));
        return List.copyOf(licences);
    }

    /** The latest {@code updates-until} among the kept licences that list {@code pimiId}; empty if none does. */
    public Optional<LocalDate> updatesUntil(String pimiId) {
        return licences().stream().filter(licence -> licence.covers(pimiId))
                .map(PimiLicence::updatesUntil).max(Comparator.naturalOrder());
    }

    private Optional<PimiLicence> read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        Optional<PimiCatalogStore.Signed> parts = PimiCatalogStore.split(Files.readAllBytes(file));
        if (parts.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(verifier.verify(parts.get().catalog(), parts.get().signature()));
        } catch (PimiLicenceException e) {
            return Optional.empty();
        }
    }
}
