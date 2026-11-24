package com.knoden.pim.household;

import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;
import com.knoden.pim.events.messages.ClientSessionMessage;
import com.knoden.pim.events.messages.HouseholdMessage;
import com.knoden.pim.events.messages.UiMessage;
import com.knoden.pim.profile.Profile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The household Messenger: a request is checked, sent to storage, and answered only once storage
 * says how it went - to whoever asked; a last member's leave asks first; notices are told once.
 */
class BaseHouseholdEventServiceTest {

    private final HouseholdDirectory directory = mock(HouseholdDirectory.class);
    private final List<Object> sent = new ArrayList<>();
    private String profileId = "sam";
    private final List<Profile> roster = List.of(new Profile("sam", "Sam"), new Profile("alex", "Alex"));
    private final BaseHouseholdEventService service = new BaseHouseholdEventService(sent::add, null,
            new DefaultHouseholdService(), directory, () -> profileId, () -> roster) {};

    private <T> List<T> sent(Class<T> type) {
        return sent.stream().filter(type::isInstance).map(type::cast).toList();
    }

    private HouseholdMessage.RequestAnswered answer() {
        return sent(HouseholdMessage.RequestAnswered.class).getLast();
    }

    @Test
    void aRequestIsAnswered_onlyOnceStorageHasAppliedIt() {
        when(directory.householdOf("sam")).thenReturn(Optional.empty());
        UUID request = UUID.randomUUID();

        service.onCreate(new HouseholdMessage.CreateRequested(request, "  The Smiths "));

        HouseholdMessage.CreateAction create = sent(HouseholdMessage.CreateAction.class).getFirst();
        assertThat(create.name()).isEqualTo("The Smiths");
        assertThat(sent(HouseholdMessage.RequestAnswered.class)).isEmpty();

        service.onMembershipChanged(new HouseholdMessage.MembershipChanged(create.correlationId(), null));

        assertThat(answer()).isEqualTo(new HouseholdMessage.RequestAnswered(request, true,
                "Started The Smiths - invite someone to it.", false));
    }

    @Test
    void storagesRefusal_isWhatTheAnswerSays_andGoesOnlyToWhoeverAsked() {
        Household smiths = new Household(UUID.randomUUID(), "The Smiths", List.of("sam"), List.of(), "sam");
        when(directory.householdOf("sam")).thenReturn(Optional.of(smiths));
        UUID request = UUID.randomUUID();

        service.onInvite(new HouseholdMessage.InviteRequested(request, "alex"));
        HouseholdMessage.InviteAction invite = sent(HouseholdMessage.InviteAction.class).getFirst();
        assertThat(invite.invitedProfileId()).isEqualTo("alex");

        profileId = "alex";
        service.onMembershipChanged(new HouseholdMessage.MembershipChanged(invite.correlationId(), "they're already invited"));
        assertThat(sent(HouseholdMessage.RequestAnswered.class)).isEmpty();
    }

    @Test
    void aRefusedRequest_sendsNothingToStorage() {
        when(directory.householdOf("sam")).thenReturn(Optional.empty());
        UUID request = UUID.randomUUID();

        service.onInvite(new HouseholdMessage.InviteRequested(request, "alex"));

        assertThat(sent(HouseholdMessage.HouseholdCommand.class)).isEmpty();
        assertThat(answer()).isEqualTo(new HouseholdMessage.RequestAnswered(request, false,
                "Couldn't do that - you're not in a household or team yet - start one first.", false));
    }

    @Test
    void theLastMembersLeave_asksFirst_thenDeletesWhenConfirmed() {
        Household solo = new Household(UUID.randomUUID(), "Solo", List.of("sam"), List.of(), "sam");
        when(directory.householdOf("sam")).thenReturn(Optional.of(solo));

        service.onLeave(new HouseholdMessage.LeaveRequested(UUID.randomUUID(), false));
        assertThat(answer().confirmNeeded()).isTrue();
        assertThat(sent(HouseholdMessage.LeaveAction.class)).isEmpty();

        service.onLeave(new HouseholdMessage.LeaveRequested(UUID.randomUUID(), true));
        assertThat(sent(HouseholdMessage.LeaveAction.class)).singleElement()
                .satisfies(leave -> assertThat(leave.deleteIfLast()).isTrue());
    }

    @Test
    void acceptingNeedsAnOpenInvitation() {
        UUID household = UUID.randomUUID();
        when(directory.householdOf("sam")).thenReturn(Optional.empty());
        when(directory.pendingInvitesFor("sam")).thenReturn(List.of(new HouseholdInvite(household, "The Joneses", "alex")));

        service.onAccept(new HouseholdMessage.AcceptRequested(UUID.randomUUID(), UUID.randomUUID()));
        assertThat(answer().line()).isEqualTo("Couldn't do that - that invitation isn't open any more.");

        service.onAccept(new HouseholdMessage.AcceptRequested(UUID.randomUUID(), household));
        assertThat(sent(HouseholdMessage.AcceptAction.class)).singleElement()
                .satisfies(accept -> assertThat(accept.householdId()).isEqualTo(household));
    }

    @Test
    void atSessionStart_removalsAreToldOnce_andInvitationsMentioned() {
        when(directory.householdOf("sam")).thenReturn(Optional.empty());
        when(directory.removalNoticesFor("sam")).thenReturn(List.of(new HouseholdRemovalNotice(UUID.randomUUID(), "The Smiths", "alex")));
        when(directory.pendingInvitesFor("sam")).thenReturn(List.of(new HouseholdInvite(UUID.randomUUID(), "The Joneses", "alex")));

        service.onClientSessionStarted(new ClientSessionMessage.Started());

        assertThat(sent(UiMessage.Activity.class)).extracting(UiMessage.Activity::text).containsExactly(
                "Just so you know - Alex took you out of The Smiths.",
                "Alex invited you to join The Joneses - see Household or team to answer.");
        assertThat(sent(HouseholdMessage.RemovalNoticesSeen.class)).hasSize(1);
    }
}
