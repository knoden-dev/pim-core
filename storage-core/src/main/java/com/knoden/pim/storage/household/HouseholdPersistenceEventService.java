package com.knoden.pim.storage.household;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.HouseholdMessage;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Storage-side Messenger for household membership: applies each
 * {@link HouseholdMessage.HouseholdCommand} via {@link HouseholdDatabaseHandler} as the current
 * profile and answers with one {@link HouseholdMessage.MembershipChanged}. It doesn't speak to the
 * person - the household module does, once it knows how the change went.
 */
@Slf4j
@Service
public class HouseholdPersistenceEventService extends BaseEventService {

    private final HouseholdDatabaseHandler handler;
    private final HouseholdDataPurger purger;
    private final CurrentProfile currentProfile;

    public HouseholdPersistenceEventService(ApplicationEventPublisher publisher, Environment env,
                                            HouseholdDatabaseHandler handler, HouseholdDataPurger purger,
                                            CurrentProfile currentProfile) {
        super(publisher, env);
        this.handler = handler;
        this.purger = purger;
        this.currentProfile = currentProfile;
    }

    @EventListener
    public void onCreate(HouseholdMessage.CreateAction action) {
        answer(action.correlationId(), handler.create(currentProfile.profileId(), action.name()));
    }

    @EventListener
    public void onInvite(HouseholdMessage.InviteAction action) {
        answer(action.correlationId(),
                handler.invite(currentProfile.profileId(), action.householdId(), action.invitedProfileId()));
    }

    @EventListener
    public void onAccept(HouseholdMessage.AcceptAction action) {
        answer(action.correlationId(), handler.accept(currentProfile.profileId(), action.householdId()));
    }

    @EventListener
    public void onDecline(HouseholdMessage.DeclineAction action) {
        answer(action.correlationId(), handler.decline(currentProfile.profileId(), action.householdId()));
    }

    @EventListener
    public void onRemove(HouseholdMessage.RemoveAction action) {
        answer(action.correlationId(),
                handler.remove(currentProfile.profileId(), action.householdId(), action.removedProfileId()));
    }

    @EventListener
    public void onRemovalNoticesSeen(HouseholdMessage.RemovalNoticesSeen action) {
        answer(action.correlationId(), handler.acknowledgeRemovals(currentProfile.profileId()));
    }

    /** A plain leave is refused for the last member ({@link HouseholdDatabaseHandler#leave}); a
     * confirmed delete is refused if anyone else is in it by now. Neither ever turns into the other,
     * so what PIM announces is always what happened. */
    @EventListener
    public void onLeave(HouseholdMessage.LeaveAction action) {
        String actor = currentProfile.profileId();
        UUID householdId = action.householdId();
        if (!action.deleteIfLast()) {
            answer(action.correlationId(), handler.leave(actor, householdId));
            return;
        }
        String rejection = handler.sealForDeletion(actor, householdId);
        if (rejection == null) {
            rejection = purgeAndDelete(actor, householdId);
        }
        answer(action.correlationId(), rejection);
    }

    /** The purge runs in its own transaction, so a failure there rolls back cleanly and leaves the
     * household sealed but intact - leaving again retries it. */
    private String purgeAndDelete(String actor, UUID householdId) {
        try {
            purger.purge(householdId);
        } catch (RuntimeException e) {
            log.error("Couldn't purge household {} - left it in place", householdId, e);
            return "something went wrong clearing out what it shared, so I left it as it was";
        }
        return handler.deleteSealed(actor, householdId);
    }

    private void answer(UUID correlationId, String rejection) {
        send(new HouseholdMessage.MembershipChanged(correlationId, rejection));
    }
}
