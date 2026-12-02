package com.knoden.pim.storage;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.storage.file.FileRefused;
import com.knoden.pim.storage.portable.ImportRefused;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;

/**
 * Storage's Messenger for moving a person's data: on {@link ProfileMessage.Export} and
 * {@link ProfileMessage.Import}, {@link ProfileDataPorter} writes or reads storage's part in the
 * {@code storage} subfolder, and one {@link ProfileMessage.Exported} or {@link ProfileMessage.Imported}
 * answers for it. Switched with storage ({@code pim.storage.active}).
 */
@Slf4j
@Service
public class ProfilePortabilityEventService extends BaseEventService {

    private static final String SOMETHING_WENT_WRONG = "Storage couldn't read the data in. See the log for details.";

    private final ProfileDataPorter porter;

    public ProfilePortabilityEventService(ApplicationEventPublisher publisher, Environment env, ProfileDataPorter porter) {
        super(publisher, env);
        this.porter = porter;
    }

    @EventListener
    public void onExport(ProfileMessage.Export export) {
        if (!isActive()) return;
        String failure = null;
        try {
            porter.exportTo(export.profileId(), Path.of(export.folder()).resolve(ProfileMessage.Erased.STORAGE));
        } catch (RuntimeException e) {
            log.error("Couldn't export profile {}", export.profileId(), e);
            failure = e.getClass().getSimpleName();
        }
        send(new ProfileMessage.Exported(export.correlationId(), export.profileId(), ProfileMessage.Erased.STORAGE, failure));
    }

    @EventListener
    public void onImport(ProfileMessage.Import request) {
        if (!isActive()) return;
        String failure = null;
        List<String> leftOut = List.of();
        try {
            leftOut = porter.importFrom(request.profileId(), Path.of(request.folder()).resolve(ProfileMessage.Erased.STORAGE)).leftOut();
        } catch (ImportRefused | FileRefused e) {
            log.warn("Refused to import into profile {}: {}", request.profileId(), e.getMessage());
            failure = e.getMessage();
        } catch (RuntimeException e) {
            log.error("Couldn't import into profile {}", request.profileId(), e);
            failure = SOMETHING_WENT_WRONG;
        }
        send(new ProfileMessage.Imported(request.correlationId(), request.profileId(), ProfileMessage.Erased.STORAGE,
                failure, leftOut));
    }
}
