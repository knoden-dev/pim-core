package com.knoden.pim.storage.space;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.SpaceMessage;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Storage-side Messenger for spaces: applies each {@link SpaceMessage.SpaceCommand} through
 * {@link SpaceDatabaseHandler} as the current profile and answers with exactly one
 * {@link SpaceMessage.SpaceChanged}.
 */
@Slf4j
@Service
public class SpacePersistenceEventService extends BaseEventService {

    private final SpaceDatabaseHandler handler;
    private final SpaceDataPurger purger;
    private final CurrentProfile currentProfile;

    public SpacePersistenceEventService(ApplicationEventPublisher publisher, Environment env,
                                        SpaceDatabaseHandler handler, SpaceDataPurger purger,
                                        CurrentProfile currentProfile) {
        super(publisher, env);
        this.handler = handler;
        this.purger = purger;
        this.currentProfile = currentProfile;
    }

    @EventListener
    public void onOpen(SpaceMessage.OpenAction action) {
        UUID spaceId = UUID.randomUUID();
        String rejection = handler.open(currentProfile.profileId(), spaceId, action.name());
        answer(action.correlationId(), rejection == null ? spaceId : null, rejection);
    }

    @EventListener
    public void onAddMember(SpaceMessage.AddMemberAction action) {
        answer(action.correlationId(), action.spaceId(),
                handler.addMember(currentProfile.profileId(), action.spaceId(), action.profileId(), action.manager()));
    }

    @EventListener
    public void onRemoveMember(SpaceMessage.RemoveMemberAction action) {
        answer(action.correlationId(), action.spaceId(),
                handler.removeMember(currentProfile.profileId(), action.spaceId(), action.profileId()));
    }

    @EventListener
    public void onLeave(SpaceMessage.LeaveAction action) {
        answer(action.correlationId(), action.spaceId(), handler.leave(currentProfile.profileId(), action.spaceId()));
    }

    @EventListener
    public void onScreen(SpaceMessage.ScreenAction action) {
        answer(action.correlationId(), action.spaceId(),
                handler.screen(currentProfile.profileId(), action.spaceId(), action.profileId(), action.reason()));
    }

    @EventListener
    public void onLiftScreen(SpaceMessage.LiftScreenAction action) {
        answer(action.correlationId(), action.spaceId(),
                handler.liftScreen(currentProfile.profileId(), action.spaceId(), action.profileId()));
    }

    @EventListener
    public void onClose(SpaceMessage.CloseAction action) {
        answer(action.correlationId(), action.spaceId(), handler.close(currentProfile.profileId(), action.spaceId()));
    }

    @EventListener
    public void onReopen(SpaceMessage.ReopenAction action) {
        answer(action.correlationId(), action.spaceId(), handler.reopen(currentProfile.profileId(), action.spaceId()));
    }

    /** Without confirmation nothing is deleted. The purge runs in its own transaction, so a failure
     * there leaves the space sealed but intact - deleting again retries it. */
    @EventListener
    public void onDelete(SpaceMessage.DeleteAction action) {
        UUID spaceId = action.spaceId();
        if (!action.confirmed()) {
            answer(action.correlationId(), spaceId, "deleting removes everything kept in it for good - confirm to go ahead");
            return;
        }
        String actor = currentProfile.profileId();
        String rejection = handler.sealForDeletion(actor, spaceId);
        if (rejection == null) {
            try {
                purger.purge(spaceId);
                rejection = handler.deleteSealed(actor, spaceId);
            } catch (RuntimeException e) {
                log.error("Couldn't purge space {} - left it sealed", spaceId, e);
                rejection = "something went wrong clearing it out, so it's left closed off; try deleting it again";
            }
        }
        answer(action.correlationId(), spaceId, rejection);
        if (rejection == null) {
            send(new SpaceMessage.Deleted(spaceId));
        }
    }

    private void answer(UUID correlationId, UUID spaceId, String rejection) {
        send(new SpaceMessage.SpaceChanged(correlationId, spaceId, rejection));
    }
}
