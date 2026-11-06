package com.knoden.pim.workspaces;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.ModuleColorMessage;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Announces, once per startup, which pimis got loaded for the active workspace and which were
 * refused - reading back the {@link WorkspaceLoadResult} {@link WorkspaceClasspathEnvironmentPostProcessor}
 * stashed in the {@code Environment} before any context existed - and sends the loaded pimis'
 * declared colours to the UI. Listens for {@code ApplicationStartedEvent} rather than
 * {@code ApplicationReadyEvent}: the latter never fires in upstream PIM's Shell mode.
 * <p>
 * One narration line covers all loaded pimis (and one all refused ones) rather than one per pimi:
 * a startup batch gets a summary, not a stream. A pimi that doesn't run on this pim-core gets a line
 * of its own, since each has its own reason. A workspace listing more pimis than it holds gets one
 * line naming the ones left out.
 */
@Component
public class WorkspaceStartupNarrator extends BaseEventService {

    public WorkspaceStartupNarrator(ApplicationEventPublisher applicationEventPublisher, Environment environment) {
        super(applicationEventPublisher, environment);
    }

    @EventListener(ApplicationStartedEvent.class)
    public void onApplicationStarted() {
        WorkspaceLoadResult result = WorkspaceLoadResult.from(getEnvironment()).orElse(null);
        if (result == null) {
            return;
        }

        List<PimiDescriptor> descriptors = result.descriptors();
        if (!descriptors.isEmpty()) {
            String names = descriptors.stream().map(PimiDescriptor::name).collect(Collectors.joining(", "));
            narrate("pimi", descriptors.size() == 1
                    ? "Loaded your " + names + " app in your \"" + result.workspaceName() + "\" workspace."
                    : "Loaded " + descriptors.size() + " apps in your \"" + result.workspaceName() + "\" workspace: " + names + ".");
            send(new ModuleColorMessage(colorsByModuleId(descriptors)));
        }

        List<String> refused = result.refusedPimiIds();
        if (!refused.isEmpty()) {
            narrate("pimi", "Didn't load " + String.join(", ", refused) + ": "
                    + (refused.size() == 1 ? "it isn't" : "they aren't") + " on the trusted list for this installation.");
        }

        for (WorkspaceLoadResult.IncompatiblePimi pimi : result.incompatiblePimis()) {
            narrate("pimi", "Didn't load " + pimi.name() + " " + pimi.version() + ": " + pimi.reason() + ".");
        }

        List<String> leftOut = result.leftOutPimiIds();
        if (!leftOut.isEmpty()) {
            narrate("pimi", "Your \"" + result.workspaceName() + "\" workspace lists more apps than the "
                    + WorkspaceManifest.MAX_PIMIS + " a workspace holds, so " + String.join(", ", leftOut)
                    + " didn't open. Remove apps from the workspace to choose which " + WorkspaceManifest.MAX_PIMIS + " open.");
        }
    }

    /** Only pimis that actually set the optional {@code color} field get an entry - see
     * {@link ModuleColorMessage}'s own Javadoc for why a missing one isn't an error. */
    private Map<String, String> colorsByModuleId(List<PimiDescriptor> descriptors) {
        Map<String, String> colors = new LinkedHashMap<>();
        for (PimiDescriptor descriptor : descriptors) {
            if (descriptor.color() != null && !descriptor.color().isBlank()) {
                colors.put(descriptor.id(), descriptor.color());
            }
        }
        return colors;
    }
}
