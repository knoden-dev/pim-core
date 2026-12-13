package com.knoden.pim.workspaces;

import com.knoden.pim.workspaces.catalog.InstalledPimiTrust;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Puts every trusted {@code .pimi} package belonging to the <b>active workspace</b> on the class
 * path before Spring's context refresh runs component, entity, and repository scanning.
 * <p>
 * A workspace is a {@link WorkspaceManifest} file in {@link WorkspaceProperties#getDir()} - e.g.
 * {@code <dir>/work.properties} - listing which pimi ids it references. Those ids are resolved
 * against the shared pool at {@link WorkspaceProperties#getPimisDir()} (then any
 * {@link WorkspaceProperties#getAdditionalPimisDirs() additional pools}, in order), where each {@code .pimi}
 * package lives exactly once regardless of how many workspaces' manifests name it. Only one
 * workspace is loaded: the one named by {@code pim.workspace.id} if set, else the saved selection
 * ({@link WorkspaceSelectionPreferences}), else the only manifest present; with several manifests
 * and no choice made, nothing is loaded.
 * <p>
 * Each referenced package must pass {@link TrustedPimiStager}: its SHA-256 must match the one
 * configured for its id, and only the verified private copy goes on the class path. A refused pimi
 * is logged and reported in the startup narration; the others still load.
 * <p>
 * When several pimi folders hold a trusted build of the same pimi (an update installed beside the
 * build an application ships), the newest that runs here loads: on this pim-core ({@code core-min}/
 * {@code core-max} in its {@code pimi.properties}, see {@link PimiVersions}) and on this release of
 * the PIM apps layer ({@code apps-min}/{@code apps-max}, see {@link PimAppsVersion}); at equal
 * versions the first folder's. A pimi with trusted builds of which none runs here isn't loaded, and the startup
 * narration says why, rather than loading it to fail later.
 * <p>
 * The build chosen must also carry only its own classes ({@link PimiContents}): one that bundles a
 * library, or a skill class an earlier pimi of the workspace already brought, isn't loaded either,
 * since on the shared class loader below it could only fail later, or make another pimi fail.
 * <p>
 * Pimis are first-party code, so there's no class loader isolation and no child Spring context: a
 * pimi's classes just need to become visible under {@code com.knoden.pim.**} the same way any
 * other module's classes are, for an application that scans {@code com.knoden.pim} (pimi code
 * lives under {@code com.knoden.pim.pimi.<pimiId>}).
 * <p>
 * {@code EnvironmentPostProcessor} is the extension point that runs early enough for this to
 * work: {@code SpringApplication} creates its {@code ApplicationContext} (and that context's
 * default {@code DefaultResourceLoader}, which captures the thread's context class loader at
 * construction time) only after environment post-processing completes. So swapping the thread's
 * context class loader here is picked up by the context that's about to be created, with no
 * explicit {@code SpringApplication.setResourceLoader(...)} call. Registered in this module's
 * {@code META-INF/spring.factories}, so having the module on the class path is enough.
 * <p>
 * Every loaded {@code .pimi} goes into a single {@link URLClassLoader} (parent = the class loader
 * that was current beforehand) rather than one loader per pimi, so pimis sharing transitive
 * dependencies don't end up with duplicate, non-interchangeable copies of the same class.
 * <p>
 * Ported from upstream PIM's workspaces module; the trust check, the configured (not
 * home-folder) locations and the stricter id check are this library's.
 */
public class WorkspaceClasspathEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String LOADED_PROPERTY_SOURCE = "workspaceLoadResult";
    static final String LOADED_KEY = "pim.workspaces.internal.loaded";

    /** Workspace and pimi ids name files, so they're kept to plain names: no separators, no dots. */
    private static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");

    /** Newest version first; a version that can't be compared counts as oldest. */
    private static final Comparator<PimiDescriptor> NEWEST_FIRST = (a, b) -> {
        boolean aKnown = PimiVersions.isVersion(a.version());
        boolean bKnown = PimiVersions.isVersion(b.version());
        if (aKnown && bKnown) {
            return PimiVersions.compare(b.version(), a.version());
        }
        return Boolean.compare(bKnown, aKnown);
    };

    private final PimiLog log;
    private final Optional<String> coreVersion;
    private final PimAppsVersion appsVersion;

    /** Spring Boot supplies the factory; see {@link PimiLog} for why the loader can't log directly. */
    public WorkspaceClasspathEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this(logFactory, PimCoreVersion.current());
    }

    /** @param coreVersion the pim-core release pimis must run on; empty for a development build */
    WorkspaceClasspathEnvironmentPostProcessor(DeferredLogFactory logFactory, Optional<String> coreVersion) {
        this(logFactory, coreVersion, PimAppsVersion.current());
    }

    /**
     * @param coreVersion the pim-core release pimis must run on; empty for a development build
     * @param appsVersion the PIM apps layer pimis that declare an apps range must run on
     */
    WorkspaceClasspathEnvironmentPostProcessor(DeferredLogFactory logFactory, Optional<String> coreVersion,
                                               PimAppsVersion appsVersion) {
        this.log = new PimiLog(logFactory.getLog(WorkspaceClasspathEnvironmentPostProcessor.class));
        this.coreVersion = coreVersion;
        this.appsVersion = appsVersion;
    }

    /** A trusted build of a pimi, the file it came from, and the versions it says it runs on. */
    private record Candidate(PimiDescriptor descriptor, Path source, PimiPackageReader.Ranges ranges) {

        boolean runsOn(Optional<String> core, PimAppsVersion apps) {
            return ranges.valid() && runsOnCore(core) && apps.runs(ranges.apps().min(), ranges.apps().max());
        }

        private boolean runsOnCore(Optional<String> core) {
            return PimCoreVersion.runs(core, ranges.core().min(), ranges.core().max());
        }

        /** Why it doesn't run here, in the words the person sees. */
        String whyNot(Optional<String> core, PimAppsVersion apps) {
            if (!ranges.valid()) {
                return "the PIM versions it runs on can't be read";
            }
            if (!runsOnCore(core)) {
                return core.filter(version -> !PimiVersions.meetsMin(version, ranges.core().min())).isPresent()
                        ? "it needs a newer PIM"
                        : "it was made for an older PIM and needs an update";
            }
            return apps.whyNot(ranges.apps().min());
        }
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        WorkspaceProperties properties = new WorkspaceProperties();
        Binder.get(environment).bind("pim.workspaces", Bindable.ofInstance(properties));

        if (!properties.isEnabled()) {
            return;
        }
        List<Path> pimiSearchPath = properties.pimiSearchPath().stream().map(Path::of).toList();
        if (isBlank(properties.getDir()) || pimiSearchPath.isEmpty()) {
            log.debug("[pimi] pim.workspaces.dir / pim.workspaces.pimis-dir not set - nothing to load.");
            return;
        }

        Path baseDir = Path.of(properties.getDir());
        if (!Files.isDirectory(baseDir)) {
            log.debug("[pimi] No workspaces directory at {} - nothing to load.", baseDir);
            return;
        }

        Optional<String> activeWorkspaceId = resolveActiveWorkspaceId(environment, properties, baseDir);
        if (activeWorkspaceId.isEmpty()) {
            return;
        }
        String workspaceId = activeWorkspaceId.get();

        Path manifestPath = baseDir.resolve(workspaceId + ".properties");
        Optional<WorkspaceManifest> manifest = WorkspaceManifest.readFrom(manifestPath, workspaceId);
        if (manifest.isEmpty()) {
            log.warn("[pimi] Active workspace '{}' has no manifest at {} - nothing to load.", workspaceId, manifestPath);
            return;
        }
        if (manifest.get().pimiIds().isEmpty()) {
            log.info("[pimi] Workspace '{}' references no pimi - nothing to load.", workspaceId);
            return;
        }

        TrustedPimiStager stager = new TrustedPimiStager(properties.getTrusted(), installedTrust(properties), log);
        PimiPackageReader packageReader = new PimiPackageReader(log);
        List<PimiDescriptor> descriptors = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        List<WorkspaceLoadResult.IncompatiblePimi> incompatible = new ArrayList<>();
        List<WorkspaceLoadResult.InstalledUpdate> updates = new ArrayList<>();
        Path installedDir = isBlank(properties.getPimisDir()) ? null
                : Path.of(properties.getPimisDir()).toAbsolutePath().normalize();
        List<URL> urls = new ArrayList<>();
        List<String> leftOut = new ArrayList<>();
        // Each class name the pimis loaded so far carry, and the name of the pimi that brought it.
        Map<String, String> classOwners = new HashMap<>();
        for (String pimiId : manifest.get().pimiIds()) {
            if (descriptors.size() >= WorkspaceManifest.MAX_PIMIS) {
                // A workspace holds MAX_PIMIS; one listing more opens the first that load and names the rest.
                leftOut.add(pimiId);
                continue;
            }
            if (!VALID_ID.matcher(pimiId).matches()) {
                log.warn("[pimi] Workspace '{}' references invalid pimi id '{}' - skipping it.", workspaceId, pimiId);
                continue;
            }
            List<Path> found = pimiSearchPath.stream().map(dir -> dir.resolve(pimiId + ".pimi"))
                    .filter(Files::isRegularFile).toList();
            if (found.isEmpty()) {
                log.warn("[pimi] Workspace '{}' references pimi '{}', but no {}.pimi in {} - skipping it.",
                        workspaceId, pimiId, pimiId, pimiSearchPath);
                continue;
            }
            List<Candidate> trusted = new ArrayList<>();
            for (Path pimiPackage : found) {
                Optional<Path> verified = stager.stage(pimiId, pimiPackage);
                Optional<PimiDescriptor> descriptor = verified.flatMap(packageReader::read);
                if (descriptor.isPresent()) {
                    trusted.add(new Candidate(descriptor.get(), pimiPackage, ranges(packageReader, verified.get())));
                }
            }
            if (trusted.isEmpty()) {
                refused.add(pimiId);
                continue;
            }
            // The newest build wins; at equal versions, the first folder's (a stable sort keeps search order).
            trusted.sort(Comparator.comparing(Candidate::descriptor, NEWEST_FIRST));
            Optional<Candidate> runnable = trusted.stream()
                    .filter(candidate -> candidate.runsOn(coreVersion, appsVersion)).findFirst();
            if (runnable.isEmpty()) {
                Candidate newest = trusted.getFirst();
                String reason = newest.whyNot(coreVersion, appsVersion);
                PimiPackageReader.Ranges ranges = newest.ranges();
                log.warn("[pimi] Not loading '{}' {}: {} (core-min '{}', core-max '{}', this core {}; "
                                + "apps-min '{}', apps-max '{}', these apps {}).", pimiId,
                        newest.descriptor().version(), reason, ranges.core().min(), ranges.core().max(),
                        coreVersion.orElse("a development build"), ranges.apps().min(), ranges.apps().max(),
                        appsVersion.describe());
                incompatible.add(new WorkspaceLoadResult.IncompatiblePimi(pimiId, newest.descriptor().name(),
                        newest.descriptor().version(), reason));
                continue;
            }
            PimiDescriptor chosen = runnable.get().descriptor();
            Optional<String> conflict = contentConflict(pimiId, chosen, classOwners);
            if (conflict.isPresent()) {
                incompatible.add(new WorkspaceLoadResult.IncompatiblePimi(pimiId, chosen.name(), chosen.version(),
                        conflict.get()));
                continue;
            }
            installedUpdate(runnable.get(), trusted, installedDir).ifPresent(updates::add);
            try {
                urls.add(chosen.pimiPath().toUri().toURL());
                descriptors.add(chosen);
            } catch (MalformedURLException e) {
                log.warn("[pimi] Skipping {} - could not resolve as a URL.", chosen.pimiPath(), e);
            }
        }

        if (!urls.isEmpty()) {
            ClassLoader parent = Thread.currentThread().getContextClassLoader();
            URLClassLoader combined = new URLClassLoader(urls.toArray(new URL[0]), parent);
            Thread.currentThread().setContextClassLoader(combined);
            log.info("[pimi] Loaded {} pimi package(s) for workspace '{}' from {}: {}", descriptors.size(), workspaceId,
                    pimiSearchPath, descriptors.stream().map(PimiDescriptor::id).toList());
        }

        if (!leftOut.isEmpty()) {
            log.warn("[pimi] Workspace '{}' lists {} pimis; a workspace holds {}: left out {}.", workspaceId,
                    manifest.get().pimiIds().size(), WorkspaceManifest.MAX_PIMIS, leftOut);
        }
        if (!descriptors.isEmpty() || !refused.isEmpty() || !incompatible.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource(LOADED_PROPERTY_SOURCE, Map.of(LOADED_KEY,
                    new WorkspaceLoadResult(workspaceId, manifest.get().name(), descriptors, refused, incompatible,
                            updates, leftOut))));
        }
    }

    /**
     * Why {@code chosen} can't share the workspace's class loader, in the words the person sees, or
     * empty if it can; when it can, its classes are recorded in {@code classOwners}.
     */
    private Optional<String> contentConflict(String pimiId, PimiDescriptor chosen, Map<String, String> classOwners) {
        List<String> classNames;
        try {
            classNames = PimiContents.classNames(chosen.pimiPath());
        } catch (IOException e) {
            log.warn("[pimi] Could not list the classes in {} - not loading it.", chosen.pimiPath().getFileName(), e);
            return Optional.of("its contents can't be read");
        }
        Optional<String> foreign = PimiContents.foreignClass(pimiId, classNames);
        if (foreign.isPresent()) {
            log.warn("[pimi] Not loading '{}' {}: it carries {}, outside its own package com.knoden.pim.pimi.{} - "
                    + "a pimi is compiled against the libraries the application provides, never packaged with them.",
                    pimiId, chosen.version(), foreign.get(), pimiId);
            return Optional.of("it brings its own copy of code PIM provides (" + foreign.get()
                    + ") and needs an update");
        }
        Optional<String> taken = classNames.stream().filter(classOwners::containsKey).findFirst();
        if (taken.isPresent()) {
            String owner = classOwners.get(taken.get());
            log.warn("[pimi] Not loading '{}' {}: {} is already provided by {}, loaded before it.", pimiId,
                    chosen.version(), taken.get(), owner);
            return Optional.of("it has code with the same name as " + owner + " (" + taken.get() + ")");
        }
        classNames.forEach(name -> classOwners.put(name, chosen.name()));
        return Optional.empty();
    }

    /**
     * {@code chosen}, if it is an update installed in the pimis folder and an older trusted build of
     * the same pimi runs here too: what {@link PimiMigrations} may set aside if its tables can't migrate.
     */
    private Optional<WorkspaceLoadResult.InstalledUpdate> installedUpdate(Candidate chosen, List<Candidate> trusted,
                                                                          Path installedDir) {
        if (installedDir == null || !installedDir.equals(chosen.source().toAbsolutePath().normalize().getParent())) {
            return Optional.empty();
        }
        String version = chosen.descriptor().version();
        return trusted.stream()
                .filter(candidate -> candidate != chosen && candidate.runsOn(coreVersion, appsVersion))
                .filter(candidate -> PimiVersions.isVersion(version)
                        && PimiVersions.isVersion(candidate.descriptor().version())
                        && PimiVersions.isNewer(version, candidate.descriptor().version()))
                .findFirst()
                .map(older -> new WorkspaceLoadResult.InstalledUpdate(chosen.descriptor().id(), chosen.descriptor().name(),
                        version, chosen.source(), older.descriptor().version()));
    }

    private Optional<String> resolveActiveWorkspaceId(ConfigurableEnvironment environment,
                                                      WorkspaceProperties properties, Path baseDir) {
        // An explicit pim.workspace.id (or PIM_WORKSPACE_ID) wins over the saved selection - it's
        // what lets an application skip its interactive picker on a headless boot.
        String explicit = environment.getProperty("pim.workspace.id");
        if (!isBlank(explicit)) {
            return validWorkspaceId(explicit);
        }

        if (!isBlank(properties.getSelectionFile())) {
            Optional<WorkspaceSelectionPreferences> preferences =
                    WorkspaceSelectionPreferences.readFrom(Path.of(properties.getSelectionFile()));
            if (preferences.isPresent()) {
                return validWorkspaceId(preferences.get().activeWorkspaceId());
            }
        }

        List<String> workspaceIds = listWorkspaceIds(baseDir);
        if (workspaceIds.size() == 1) {
            String id = workspaceIds.get(0);
            log.info("[pimi] No workspace selection saved yet - defaulting to the only workspace present: '{}'.", id);
            return validWorkspaceId(id);
        }
        if (workspaceIds.isEmpty()) {
            log.debug("[pimi] No workspace manifests under {} - nothing to load.", baseDir);
        } else {
            log.info("[pimi] {} workspaces present under {} but none selected yet - nothing loaded "
                    + "until a workspace is chosen.", workspaceIds.size(), baseDir);
        }
        return Optional.empty();
    }

    private Optional<String> validWorkspaceId(String id) {
        if (!VALID_ID.matcher(id).matches()) {
            log.warn("[pimi] Ignoring invalid active workspace id '{}'.", id);
            return Optional.empty();
        }
        return Optional.of(id);
    }

    private List<String> listWorkspaceIds(Path baseDir) {
        List<String> ids = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(baseDir, "*.properties")) {
            for (Path path : stream) {
                String fileName = path.getFileName().toString();
                ids.add(fileName.substring(0, fileName.length() - ".properties".length()));
            }
        } catch (IOException e) {
            log.warn("[pimi] Could not list workspace manifests in {}.", baseDir, e);
        }
        return ids;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** An unreadable range is one that can't be checked: the build doesn't run. */
    private PimiPackageReader.Ranges ranges(PimiPackageReader reader, Path verified) {
        try {
            return reader.ranges(verified);
        } catch (IOException e) {
            log.warn("[pimi] Could not read the PIM versions {} runs on.", verified.getFileName(), e);
            return new PimiPackageReader.Ranges(new PimiPackageReader.VersionRange("unreadable", ""),
                    PimiPackageReader.VersionRange.ANY);
        }
    }

    /** The installed pimis' checksums; none if the file can't be read, so those pimis are refused, not trusted. */
    private Map<String, String> installedTrust(WorkspaceProperties properties) {
        if (isBlank(properties.getInstalledTrustFile())) {
            return Map.of();
        }
        try {
            return InstalledPimiTrust.read(Path.of(properties.getInstalledTrustFile()));
        } catch (UncheckedIOException e) {
            log.warn("[pimi] Can't read the installed pimis' checksums in {} - pimis installed from the "
                    + "catalog won't load.", properties.getInstalledTrustFile(), e);
            return Map.of();
        }
    }
}
