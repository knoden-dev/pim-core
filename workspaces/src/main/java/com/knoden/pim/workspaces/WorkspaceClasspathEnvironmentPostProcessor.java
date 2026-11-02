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

    private final PimiLog log;

    /** Spring Boot supplies the factory; see {@link PimiLog} for why the loader can't log directly. */
    public WorkspaceClasspathEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = new PimiLog(logFactory.getLog(WorkspaceClasspathEnvironmentPostProcessor.class));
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
        List<URL> urls = new ArrayList<>();
        for (String pimiId : manifest.get().pimiIds()) {
            if (!VALID_ID.matcher(pimiId).matches()) {
                log.warn("[pimi] Workspace '{}' references invalid pimi id '{}' - skipping it.", workspaceId, pimiId);
                continue;
            }
            Optional<Path> found = pimiSearchPath.stream().map(dir -> dir.resolve(pimiId + ".pimi"))
                    .filter(Files::isRegularFile).findFirst();
            if (found.isEmpty()) {
                log.warn("[pimi] Workspace '{}' references pimi '{}', but no {}.pimi in {} - skipping it.",
                        workspaceId, pimiId, pimiId, pimiSearchPath);
                continue;
            }
            Path pimiPackage = found.get();
            Optional<Path> verified = stager.stage(pimiId, pimiPackage);
            if (verified.isEmpty()) {
                refused.add(pimiId);
                continue;
            }
            Optional<PimiDescriptor> descriptor = packageReader.read(verified.get());
            if (descriptor.isEmpty()) {
                continue;
            }
            try {
                urls.add(verified.get().toUri().toURL());
                descriptors.add(descriptor.get());
            } catch (MalformedURLException e) {
                log.warn("[pimi] Skipping {} - could not resolve as a URL.", pimiPackage, e);
            }
        }

        if (!urls.isEmpty()) {
            ClassLoader parent = Thread.currentThread().getContextClassLoader();
            URLClassLoader combined = new URLClassLoader(urls.toArray(new URL[0]), parent);
            Thread.currentThread().setContextClassLoader(combined);
            log.info("[pimi] Loaded {} pimi package(s) for workspace '{}' from {}: {}", descriptors.size(), workspaceId,
                    pimiSearchPath, descriptors.stream().map(PimiDescriptor::id).toList());
        }

        if (!descriptors.isEmpty() || !refused.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource(LOADED_PROPERTY_SOURCE, Map.of(LOADED_KEY,
                    new WorkspaceLoadResult(workspaceId, manifest.get().name(), List.copyOf(descriptors), List.copyOf(refused)))));
        }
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
