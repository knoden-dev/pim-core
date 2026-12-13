package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.PimAppsVersion;
import com.knoden.pim.workspaces.PimCoreVersion;
import com.knoden.pim.workspaces.PimiMigrations;
import com.knoden.pim.workspaces.PimiPackageReader;
import com.knoden.pim.workspaces.PimiVersions;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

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
 * <p>
 * Installing over a build already in one of the pimi folders is an update, and is refused
 * ({@link PimiInstallRefusedException}) where it couldn't run safely: a build older than the one
 * there (that build's database steps may already have run, and the older code wouldn't match the
 * data), or one that changes or drops a database step ({@code db/pimi/<id>/V*}) the build there
 * brings, since an applied migration is never edited. New steps are what an update brings; the
 * loader runs them at the next start ({@link PimiMigrations}). A build that doesn't run on this
 * pim-core ({@code core-min}/{@code core-max}) or on this release of the PIM apps layer
 * ({@code apps-min}/{@code apps-max}, {@link PimAppsVersion}) isn't installed either: neither as the
 * catalog lists it nor as the fetched package's own {@code pimi.properties} says, so the installer
 * never installs a build the loader would refuse.
 * <p>
 * A paid pimi ({@code licence=paid} in its catalog entry) installs only if a kept licence lists it
 * ({@link PimiLicenceStore}) and the build was released on or before that licence's
 * {@code updates-until}: builds released later are refused, earlier ones install and keep working
 * forever. A paid entry with no {@code released} date is refused, so a catalog mistake never opens a
 * paid pimi to everyone. This is the only place a licence is consulted: the loader never checks one,
 * so a lapsed licence switches nothing off.
 */
public final class PimiInstaller {

    private final Path pimisDir;
    private final List<Path> otherPimiDirs;
    private final InstalledPimiTrust trust;
    private final Optional<String> coreVersion;
    private final PimAppsVersion appsVersion;
    private final Optional<PimiLicenceStore> licences;

    public PimiInstaller(Path pimisDir, InstalledPimiTrust trust) {
        this(pimisDir, List.of(), trust);
    }

    /** @param otherPimiDirs further folders the loader finds pimis in ({@code additional-pimis-dirs}) */
    public PimiInstaller(Path pimisDir, List<Path> otherPimiDirs, InstalledPimiTrust trust) {
        this(pimisDir, otherPimiDirs, trust, PimCoreVersion.current());
    }

    /**
     * @param licences the licences paid pimis are installed under; without them (the other
     *                 constructors), no paid pimi can be installed
     */
    public PimiInstaller(Path pimisDir, List<Path> otherPimiDirs, InstalledPimiTrust trust, PimiLicenceStore licences) {
        this(pimisDir, otherPimiDirs, trust, PimCoreVersion.current(), Optional.of(licences));
    }

    /** @param coreVersion the pim-core release to install for; empty for a development build */
    PimiInstaller(Path pimisDir, List<Path> otherPimiDirs, InstalledPimiTrust trust, Optional<String> coreVersion) {
        this(pimisDir, otherPimiDirs, trust, coreVersion, Optional.empty());
    }

    PimiInstaller(Path pimisDir, List<Path> otherPimiDirs, InstalledPimiTrust trust, Optional<String> coreVersion,
                  Optional<PimiLicenceStore> licences) {
        this(pimisDir, otherPimiDirs, trust, coreVersion, PimAppsVersion.current(), licences);
    }

    /** @param appsVersion the PIM apps layer to install for */
    PimiInstaller(Path pimisDir, List<Path> otherPimiDirs, InstalledPimiTrust trust, Optional<String> coreVersion,
                  PimAppsVersion appsVersion, Optional<PimiLicenceStore> licences) {
        this.pimisDir = pimisDir;
        this.otherPimiDirs = List.copyOf(otherPimiDirs);
        this.trust = trust;
        this.coreVersion = coreVersion;
        this.appsVersion = appsVersion;
        this.licences = licences;
    }

    /**
     * @return the installed package, {@code <pimis-dir>/<id>.pimi}
     * @throws PimiInstallRefusedException if the build can't safely run here (see the class comment)
     * @throws PimiCatalogException        if the catalog doesn't offer {@code pimiId}, or {@code fetched}
     *                                     isn't the build it vouches for
     */
    public Path install(PimiCatalog catalog, String pimiId, Path fetched) {
        PimiCatalog.Entry entry = catalog.pimi(pimiId).orElseThrow(() ->
                new PimiCatalogException("The catalog doesn't offer a pimi called '" + pimiId + "'"));
        entry.whyNotOn(coreVersion, appsVersion).ifPresent(reason -> {
            throw new PimiInstallRefusedException(entry.name() + " " + entry.version() + " " + reason);
        });
        if (entry.isPaid()) {
            checkLicence(entry);
        }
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
                checkRuns(entry, copy);
                checkReplaces(entry, copy);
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

    /** Refuses a paid pimi's build unless a kept licence's updates cover its release date. */
    private void checkLicence(PimiCatalog.Entry entry) {
        String build = entry.name() + " " + entry.version();
        LocalDate released = entry.releasedOn().orElseThrow(() -> new PimiInstallRefusedException(build
                + " can't be installed: the catalog doesn't say when it was released"));
        Optional<LocalDate> until = licences.flatMap(store -> store.updatesUntil(entry.id()));
        if (until.isEmpty()) {
            throw new PimiInstallRefusedException(entry.name() + " needs a licence: import yours, then install it");
        }
        if (released.isAfter(until.get())) {
            throw new PimiInstallRefusedException(build + " was released on " + released
                    + ", after your licence's updates ended on " + until.get() + "; renew it to install this build");
        }
    }

    /** The package's own ranges, which the loader checks: the catalog may list fewer. */
    private void checkRuns(PimiCatalog.Entry entry, Path copy) throws IOException {
        Optional<String> reason = new PimiPackageReader().ranges(copy)
                .whyNotOn(coreVersion, appsVersion);
        if (reason.isPresent()) {
            throw new PimiInstallRefusedException(entry.name() + " " + entry.version() + " " + reason.get());
        }
    }

    /** Refuses {@code update} if it can't safely replace a build already in a pimi folder. */
    private void checkReplaces(PimiCatalog.Entry entry, Path update) throws IOException {
        Optional<Build> incoming = Build.read(update, entry.id());
        for (Path dir : searchPath()) {
            Optional<Build> present = Build.read(dir.resolve(entry.id() + ".pimi"), entry.id());
            if (present.isEmpty()) {
                continue;
            }
            if (PimiVersions.isNewer(present.get().version(), entry.version())) {
                throw new PimiInstallRefusedException(entry.name() + " " + entry.version() + " is older than the "
                        + present.get().version() + " already here, whose data it might not read");
            }
            List<String> changed = new ArrayList<>();
            present.get().migrations().forEach((script, bytes) -> {
                byte[] now = incoming.map(build -> build.migrations().get(script)).orElse(null);
                if (now == null || !Arrays.equals(bytes, now)) {
                    changed.add(script.substring(script.lastIndexOf('/') + 1));
                }
            });
            if (!changed.isEmpty()) {
                throw new PimiInstallRefusedException(entry.name() + " " + entry.version() + " changes database steps the "
                        + present.get().version() + " already here may have run (" + String.join(", ", changed)
                        + "), so it can't replace it safely");
            }
        }
    }

    private List<Path> searchPath() {
        List<Path> dirs = new ArrayList<>(List.of(pimisDir));
        dirs.addAll(otherPimiDirs);
        return dirs;
    }

    /** What an update is checked against: a build's version and its versioned database steps. */
    private record Build(String version, Map<String, byte[]> migrations) {

        /** Empty if there's no such file or it isn't a package (nothing to compare with). */
        static Optional<Build> read(Path pimi, String pimiId) throws IOException {
            if (!Files.isRegularFile(pimi)) {
                return Optional.empty();
            }
            String prefix = PimiMigrations.LOCATION_PREFIX + pimiId + "/";
            try (ZipFile zip = new ZipFile(pimi.toFile())) {
                Properties properties = new Properties();
                ZipEntry identity = zip.getEntry("pimi.properties");
                if (identity != null) {
                    try (InputStream in = zip.getInputStream(identity)) {
                        properties.load(in);
                    }
                }
                Map<String, byte[]> migrations = new TreeMap<>();
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    String fileName = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                    if (!entry.isDirectory() && entry.getName().startsWith(prefix) && fileName.startsWith("V")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            migrations.put(entry.getName(), in.readAllBytes());
                        }
                    }
                }
                return Optional.of(new Build(properties.getProperty("version", "").strip(), migrations));
            } catch (ZipException e) {
                return Optional.empty();
            }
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
