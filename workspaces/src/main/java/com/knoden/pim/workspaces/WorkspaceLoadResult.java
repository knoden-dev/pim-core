package com.knoden.pim.workspaces;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * What {@link WorkspaceClasspathEnvironmentPostProcessor} loaded, and which referenced pimis it
 * refused (not trusted, or not matching their trusted checksum) or couldn't run (no trusted build
 * runs on this pim-core, or it carries classes that aren't its own), handed to {@link WorkspaceStartupNarrator} via the {@code Environment}.
 * {@code workspaceName} is the manifest's name, what the user sees. {@code leftOutPimiIds} are the
 * pimis a workspace listing more than {@link WorkspaceManifest#MAX_PIMIS} had beyond the ones loaded.
 */
public record WorkspaceLoadResult(String workspaceId, String workspaceName, List<PimiDescriptor> descriptors,
                                  List<String> refusedPimiIds, List<IncompatiblePimi> incompatiblePimis,
                                  List<InstalledUpdate> installedUpdates, List<String> leftOutPimiIds) {

    /**
     * A loaded build that is an update installed in the pimis folder, beside an older trusted build
     * that also runs here (the one the application ships): if the update can't migrate its tables,
     * {@link PimiMigrations} sets it aside so the older build loads from the next start.
     *
     * @param source          the update's own file in the pimis folder (not the verified copy loaded)
     * @param fallbackVersion the older build's version
     */
    public record InstalledUpdate(String id, String name, String version, Path source, String fallbackVersion) {
    }

    /**
     * A trusted pimi that wasn't loaded because no build of it runs on this pim-core, or because the
     * build that would have loaded carries classes that aren't its own ({@link PimiContents}).
     *
     * @param name   its display name
     * @param reason why, in plain words ("it needs a newer PIM")
     */
    public record IncompatiblePimi(String id, String name, String version, String reason) {
    }

    public WorkspaceLoadResult {
        if (workspaceName == null || workspaceName.isBlank()) {
            workspaceName = workspaceId;
        }
        descriptors = List.copyOf(descriptors);
        refusedPimiIds = List.copyOf(refusedPimiIds);
        incompatiblePimis = List.copyOf(incompatiblePimis);
        installedUpdates = List.copyOf(installedUpdates);
        leftOutPimiIds = leftOutPimiIds == null ? List.of() : List.copyOf(leftOutPimiIds);
    }

    /** A result that left no pimi out for the workspace limit. */
    public WorkspaceLoadResult(String workspaceId, String workspaceName, List<PimiDescriptor> descriptors,
                               List<String> refusedPimiIds, List<IncompatiblePimi> incompatiblePimis,
                               List<InstalledUpdate> installedUpdates) {
        this(workspaceId, workspaceName, descriptors, refusedPimiIds, incompatiblePimis, installedUpdates, List.of());
    }

    /** A result with no installed update to fall back from. */
    public WorkspaceLoadResult(String workspaceId, String workspaceName, List<PimiDescriptor> descriptors,
                               List<String> refusedPimiIds, List<IncompatiblePimi> incompatiblePimis) {
        this(workspaceId, workspaceName, descriptors, refusedPimiIds, incompatiblePimis, List.of());
    }

    /** A result in which every trusted pimi ran on this core. */
    public WorkspaceLoadResult(String workspaceId, String workspaceName, List<PimiDescriptor> descriptors,
                               List<String> refusedPimiIds) {
        this(workspaceId, workspaceName, descriptors, refusedPimiIds, List.of());
    }

    /** A workspace named by its id. */
    public WorkspaceLoadResult(String workspaceId, List<PimiDescriptor> descriptors, List<String> refusedPimiIds) {
        this(workspaceId, workspaceId, descriptors, refusedPimiIds);
    }

    /** What was loaded at startup, if anything: read back from where the loader left it. */
    public static Optional<WorkspaceLoadResult> from(Environment environment) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) {
            return Optional.empty();
        }
        PropertySource<?> source = configurable.getPropertySources()
                .get(WorkspaceClasspathEnvironmentPostProcessor.LOADED_PROPERTY_SOURCE);
        if (source == null) {
            return Optional.empty();
        }
        return source.getProperty(WorkspaceClasspathEnvironmentPostProcessor.LOADED_KEY) instanceof WorkspaceLoadResult result
                ? Optional.of(result)
                : Optional.empty();
    }
}
