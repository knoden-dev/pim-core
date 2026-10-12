package com.knoden.pim.workspaces;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.List;
import java.util.Optional;

/**
 * What {@link WorkspaceClasspathEnvironmentPostProcessor} loaded, and which referenced pimis it
 * refused (not trusted, or not matching their trusted checksum), handed to
 * {@link WorkspaceStartupNarrator} via the {@code Environment}. {@code workspaceName} is the
 * manifest's name, what the user sees.
 */
public record WorkspaceLoadResult(String workspaceId, String workspaceName, List<PimiDescriptor> descriptors,
                                  List<String> refusedPimiIds) {

    public WorkspaceLoadResult {
        if (workspaceName == null || workspaceName.isBlank()) {
            workspaceName = workspaceId;
        }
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
