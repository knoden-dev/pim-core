package com.knoden.pim.workspaces;

import java.util.List;

/**
 * What {@link WorkspaceClasspathEnvironmentPostProcessor} loaded, and which referenced pimis it
 * refused (not trusted, or not matching their trusted checksum), handed to
 * {@link WorkspaceStartupNarrator} via the {@code Environment}.
 */
public record WorkspaceLoadResult(String workspaceId, List<PimiDescriptor> descriptors, List<String> refusedPimiIds) {
}
