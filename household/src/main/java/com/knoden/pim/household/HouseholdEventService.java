package com.knoden.pim.household;

import com.knoden.pim.events.EventService;
import com.knoden.pim.events.messages.ClientSessionMessage;
import com.knoden.pim.events.messages.HouseholdMessage;

/** The household Messenger's contract - see {@link BaseHouseholdEventService}. */
public interface HouseholdEventService extends EventService {

    void onCreate(HouseholdMessage.CreateRequested request);

    void onInvite(HouseholdMessage.InviteRequested request);

    void onAccept(HouseholdMessage.AcceptRequested request);

    void onDecline(HouseholdMessage.DeclineRequested request);

    void onLeave(HouseholdMessage.LeaveRequested request);

    void onRemove(HouseholdMessage.RemoveRequested request);

    void onMembershipChanged(HouseholdMessage.MembershipChanged event);

    void announceAtLaunch();

    void onClientSessionStarted(ClientSessionMessage.Started event);
}
