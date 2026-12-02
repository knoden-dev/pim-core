package com.knoden.pim.ai;

import com.knoden.pim.ai.vector.MemoryImportRefused;
import com.knoden.pim.ai.vector.MemoryPorter;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.profile.ProfileContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;

/**
 * The AI's Messenger for moving a person's data: on {@link ProfileMessage.Export} and
 * {@link ProfileMessage.Import}, {@link MemoryPorter} writes or reads their memory in the
 * {@code memory} subfolder, as that person, and one {@link ProfileMessage.Exported} or
 * {@link ProfileMessage.Imported} answers for it. Kept apart from {@link DefaultAiEventService} so
 * that one's constructor, which editions' tests build, stays as it is. Switched with the AI
 * ({@code pim.ai.active}).
 */
@Slf4j
@Service
public class MemoryPortabilityEventService extends BaseEventService {

    private static final String SOMETHING_WENT_WRONG = "The AI's memory couldn't be read in. See the log for details.";

    private final MemoryPorter porter;

    public MemoryPortabilityEventService(ApplicationEventPublisher publisher, Environment env, MemoryPorter porter) {
        super(publisher, env);
        this.porter = porter;
    }

    @EventListener
    public void onExport(ProfileMessage.Export export) {
        if (!isActive()) return;
        String failure = null;
        try {
            Path folder = Path.of(export.folder()).resolve(ProfileMessage.Erased.MEMORY);
            ProfileContext.runAs(export.profileId(), () -> porter.exportTo(folder));
        } catch (RuntimeException e) {
            log.error("[Messenger] Couldn't export the memory of profile {}", export.profileId(), e);
            failure = e.getClass().getSimpleName();
        }
        send(new ProfileMessage.Exported(export.correlationId(), export.profileId(), ProfileMessage.Erased.MEMORY, failure));
    }

    @EventListener
    public void onImport(ProfileMessage.Import request) {
        if (!isActive()) return;
        String failure = null;
        List<String> leftOut = List.of();
        try {
            Path folder = Path.of(request.folder()).resolve(ProfileMessage.Erased.MEMORY);
            MemoryPorter.Imported[] imported = new MemoryPorter.Imported[1];
            ProfileContext.runAs(request.profileId(), () -> imported[0] = porter.importFrom(folder));
            leftOut = imported[0].leftOut();
        } catch (MemoryImportRefused e) {
            log.warn("[Messenger] Refused to import memory into profile {}: {}", request.profileId(), e.getMessage());
            failure = e.getMessage();
        } catch (RuntimeException e) {
            log.error("[Messenger] Couldn't import the memory of profile {}", request.profileId(), e);
            failure = SOMETHING_WENT_WRONG;
        }
        send(new ProfileMessage.Imported(request.correlationId(), request.profileId(), ProfileMessage.Erased.MEMORY,
                failure, leftOut));
    }
}
