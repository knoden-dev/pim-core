package com.knoden.pim.household;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.messages.ClientSessionMessage;
import com.knoden.pim.events.messages.HouseholdMessage;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.Profile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The household Messenger, as in PIM: checks each {@link HouseholdMessage.HouseholdRequest} with
 * {@link HouseholdService} against a {@link HouseholdDirectory} snapshot and, if it may go ahead,
 * sends storage a {@link HouseholdMessage.HouseholdCommand}. What to tell the person is decided when
 * the command is sent, but only answered ({@link HouseholdMessage.RequestAnswered}) once storage
 * says how it went ({@link HouseholdMessage.MembershipChanged}) - so a change storage refused
 * because the snapshot was stale is never announced as done. The last member leaving deletes the
 * household and everything shared in it, so that is answered with the question first.
 * <p>
 * PIM took these as typed {@code /household} subcommands; here they arrive as requests from a page,
 * so people never need to type a command, and this module needs nothing from the app layer.
 * Pending invitations and removals are told once, when someone's session starts.
 */
@Slf4j
public abstract class BaseHouseholdEventService extends BaseEventService implements HouseholdEventService {

    private static final String MODULE = "household";

    private final HouseholdService householdService;
    private final HouseholdDirectory directory;
    private final CurrentProfile currentProfile;
    private final Supplier<List<Profile>> roster;

    /** A command sent to storage: the request it answers, whose it is, and what to say if it's applied. */
    private record Pending(UUID requestId, String profileId, String lineWhenDone) {}

    /** The commands storage hasn't answered yet, by correlation id (ours, never a client's). */
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    protected BaseHouseholdEventService(ApplicationEventPublisher publisher, Environment env,
                                        HouseholdService householdService, HouseholdDirectory directory,
                                        CurrentProfile currentProfile, Supplier<List<Profile>> roster) {
        super(publisher, env);
        this.householdService = householdService;
        this.directory = directory;
        this.currentProfile = currentProfile;
        this.roster = roster;
    }

    @Override
    @EventListener
    public void onCreate(HouseholdMessage.CreateRequested request) {
        if (!isActive()) return;
        String name = request.name() == null ? "" : request.name().strip();
        String rejection = householdService.validateCreate(name, current());
        if (rejection != null) {
            refuse(request.requestId(), rejection);
            return;
        }
        dispatch(request.requestId(), new HouseholdMessage.CreateAction(UUID.randomUUID(), name),
                "Started " + name + " - invite someone to it.");
    }

    @Override
    @EventListener
    public void onInvite(HouseholdMessage.InviteRequested request) {
        if (!isActive()) return;
        List<Profile> people = people();
        Optional<Household> household = current();
        Optional<Profile> invitee = householdService.findProfile(request.person(), people);
        String rejection = householdService.validateInvite(currentProfile.profileId(), invitee, request.person(), household);
        if (rejection != null) {
            refuse(request.requestId(), rejection);
            return;
        }
        dispatch(request.requestId(),
                new HouseholdMessage.InviteAction(UUID.randomUUID(), household.orElseThrow().id(), invitee.orElseThrow().id()),
                "Invited " + invitee.get().displayName() + " to " + household.get().name() + ".");
    }

    @Override
    @EventListener
    public void onAccept(HouseholdMessage.AcceptRequested request) {
        if (!isActive()) return;
        Optional<HouseholdInvite> invite = openInvite(request.householdId());
        String rejection = invite.isEmpty() ? "that invitation isn't open any more" : householdService.validateAccept(current());
        if (rejection != null) {
            refuse(request.requestId(), rejection);
            return;
        }
        dispatch(request.requestId(), new HouseholdMessage.AcceptAction(UUID.randomUUID(), invite.get().householdId()),
                "You're in " + invite.get().householdName() + " now.");
    }

    @Override
    @EventListener
    public void onDecline(HouseholdMessage.DeclineRequested request) {
        if (!isActive()) return;
        Optional<HouseholdInvite> invite = openInvite(request.householdId());
        if (invite.isEmpty()) {
            refuse(request.requestId(), "that invitation isn't open any more");
            return;
        }
        dispatch(request.requestId(), new HouseholdMessage.DeclineAction(UUID.randomUUID(), invite.get().householdId()),
                "Turned down the invitation to " + invite.get().householdName() + ".");
    }

    @Override
    @EventListener
    public void onLeave(HouseholdMessage.LeaveRequested request) {
        if (!isActive()) return;
        Optional<Household> household = current();
        String rejection = householdService.validateLeave(household);
        if (rejection != null) {
            refuse(request.requestId(), rejection);
            return;
        }
        Household h = household.get();
        boolean deletes = householdService.leavingDeletes(currentProfile.profileId(), h);
        if (deletes && !request.confirmDelete()) {
            send(new HouseholdMessage.RequestAnswered(request.requestId(), false, "You're the only one in " + h.name()
                    + " - leaving deletes it and everything shared in it.", true));
            return;
        }
        dispatch(request.requestId(), new HouseholdMessage.LeaveAction(UUID.randomUUID(), h.id(), deletes),
                deletes ? "Deleted " + h.name() + " and everything shared in it." : "You've left " + h.name() + ".");
    }

    @Override
    @EventListener
    public void onRemove(HouseholdMessage.RemoveRequested request) {
        if (!isActive()) return;
        List<Profile> people = people();
        Optional<Household> household = current();
        String rejection = householdService.validateRemove(currentProfile.profileId(), request.profileId(), household, people);
        if (rejection != null) {
            refuse(request.requestId(), rejection);
            return;
        }
        dispatch(request.requestId(),
                new HouseholdMessage.RemoveAction(UUID.randomUUID(), household.get().id(), request.profileId()),
                "Took " + householdService.displayName(request.profileId(), people) + " out of " + household.get().name() + ".");
    }

    /** Storage's answer: the request it belongs to is answered now - only to whoever asked. */
    @Override
    @EventListener
    public void onMembershipChanged(HouseholdMessage.MembershipChanged event) {
        Pending asked = pending.remove(event.correlationId());
        if (asked == null || !asked.profileId().equals(currentProfile.profileId())) return;
        send(new HouseholdMessage.RequestAnswered(asked.requestId(), event.applied(),
                event.applied() ? asked.lineWhenDone() : couldnt(event.rejection()), false));
    }

    /** {@code ApplicationStartedEvent}: a single-person edition's start, where that person is bound. */
    @Override
    @EventListener(ApplicationStartedEvent.class)
    public void announceAtLaunch() {
        if (!isActive() || currentProfile.boundProfileId().isEmpty()) return;
        announce();
    }

    /** A server's: when someone's client connects, with their profile bound, so only they hear it. */
    @Override
    @EventListener
    public void onClientSessionStarted(ClientSessionMessage.Started event) {
        if (!isActive()) return;
        announce();
    }

    /** At most one line about removals (told once, then marked told) and one about invitations. */
    private void announce() {
        String actor = currentProfile.profileId();
        List<Profile> people = people();
        String removal = householdService.removalNotice(directory.removalNoticesFor(actor), people);
        if (removal != null) {
            narrate(MODULE, removal);
            send(new HouseholdMessage.RemovalNoticesSeen(UUID.randomUUID()));
        }
        String invites = householdService.inviteNotice(directory.pendingInvitesFor(actor), people);
        if (invites != null) {
            narrate(MODULE, invites);
        }
    }

    /** The roster, plus whoever the person already shares something with (fellow members, who
     * invited or removed them), shown by id when the roster doesn't list them. */
    private List<Profile> people() {
        String actor = currentProfile.profileId();
        List<Profile> listed = roster.get();
        Set<String> known = new HashSet<>();
        current().ifPresent(h -> known.addAll(h.memberProfileIds()));
        directory.pendingInvitesFor(actor).forEach(i -> known.add(i.invitedByProfileId()));
        directory.removalNoticesFor(actor).forEach(n -> known.add(n.removedByProfileId()));
        List<Profile> people = new ArrayList<>(listed);
        known.stream()
                .filter(id -> listed.stream().noneMatch(p -> p.id().equals(id)))
                .forEach(id -> people.add(new Profile(id, id)));
        return people;
    }

    private Optional<Household> current() {
        return directory.householdOf(currentProfile.profileId());
    }

    private Optional<HouseholdInvite> openInvite(UUID householdId) {
        return householdId == null ? Optional.empty()
                : householdService.inviteTo(directory.pendingInvitesFor(currentProfile.profileId()), householdId);
    }

    private void dispatch(UUID requestId, HouseholdMessage.HouseholdCommand command, String lineWhenDone) {
        pending.put(command.correlationId(), new Pending(requestId, currentProfile.profileId(), lineWhenDone));
        send(command);
    }

    private void refuse(UUID requestId, String rejection) {
        send(new HouseholdMessage.RequestAnswered(requestId, false, couldnt(rejection), false));
    }

    private static String couldnt(String rejection) {
        return "Couldn't do that - " + rejection + ".";
    }
}
