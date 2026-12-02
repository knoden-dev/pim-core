package com.knoden.pim.storage;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.ProfileMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * Storage's Messenger for erasing a person whose account is being deleted: on
 * {@link ProfileMessage.Erase}, {@link ProfileDataEraser} deletes everything they kept in storage,
 * and one {@link ProfileMessage.Erased} answers for storage's part. Switched with storage
 * ({@code pim.storage.active}).
 */
@Slf4j
@Service
public class ProfileErasureEventService extends BaseEventService {

    private final ProfileDataEraser eraser;

    public ProfileErasureEventService(ApplicationEventPublisher publisher, Environment env, ProfileDataEraser eraser) {
        super(publisher, env);
        this.eraser = eraser;
    }

    @EventListener
    public void onErase(ProfileMessage.Erase erase) {
        if (!isActive()) return;
        String failure = null;
        try {
            eraser.erase(erase.profileId());
        } catch (RuntimeException e) {
            log.error("Couldn't erase profile {}", erase.profileId(), e);
            failure = e.getClass().getSimpleName();
        }
        send(new ProfileMessage.Erased(erase.correlationId(), erase.profileId(), ProfileMessage.Erased.STORAGE, failure));
    }
}
