package com.knoden.pim.apps;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.ModuleDirectoryMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Answers a Remote-mode client-launcher's ModuleDirectoryMessage.Request with the live
 * module/menu/form descriptors this process's own LiveModuleDirectory sees - genuinely populated
 * here (engine's own ApplicationContext, not client-launcher's - see LiveModuleDirectory's own
 * Javadoc). Harmlessly present in Local mode's single-process context too: nothing ever sends a
 * Request there, since the client-side RemoteModuleDirectory guards its own send on
 * {@code !liveModuleDirectory.hasAny()}, which is always true in Local mode.
 * <p>
 * A separate class rather than a new method on DefaultUiEventService - that class's listeners all
 * push content onto whatever's currently on screen (matching against a conversationId, forwarding
 * into JavaFxUiService); this is a one-shot metadata query/response exchange with no relationship
 * to screen state at all.
 */
@Slf4j
@Component
public class ModuleDirectoryRequestHandler extends BaseEventService {

    private final ClientSessionBroadcaster clientSessionBroadcaster;
    private final CurrentProfile currentProfile;
    private final LiveModuleDirectory liveModuleDirectory;

    public ModuleDirectoryRequestHandler(ApplicationEventPublisher publisher,
                                          Environment env,
                                          ClientSessionBroadcaster clientSessionBroadcaster,
                                          CurrentProfile currentProfile,
                                          LiveModuleDirectory liveModuleDirectory) {
        super(publisher, env);
        this.clientSessionBroadcaster = clientSessionBroadcaster;
        this.currentProfile = currentProfile;
        this.liveModuleDirectory = liveModuleDirectory;
    }

    @EventListener
    public void onModuleDirectoryRequest(ModuleDirectoryMessage.Request request) {
        if (!isActive()) return;
        List<ModuleDescriptor> modules = liveModuleDirectory.all();
        log.info("Replying to ModuleDirectoryMessage.Request {} with {} module descriptor(s) for profile {}",
                request.correlationId(), modules.size(), currentProfile.profileId());
        clientSessionBroadcaster.sendToUser(currentProfile.profileId(),
                new ModuleDirectoryMessage.Response(request.correlationId(), modules));
    }
}
