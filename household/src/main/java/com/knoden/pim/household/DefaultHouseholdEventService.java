package com.knoden.pim.household;

import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileRoster;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * The household Messenger as an edition wires it: the people who can be invited are the edition's
 * {@link ProfileRoster} (a server's accounts), asked on each use so someone added since start-up
 * counts. An edition with no roster (one person) has nobody to invite.
 */
@Service
public class DefaultHouseholdEventService extends BaseHouseholdEventService {

    public DefaultHouseholdEventService(ApplicationEventPublisher publisher, Environment env,
                                        HouseholdService householdService, HouseholdDirectory directory,
                                        CurrentProfile currentProfile, ObjectProvider<ProfileRoster> roster) {
        super(publisher, env, householdService, directory, currentProfile,
                () -> roster.stream().flatMap(r -> r.profiles().stream()).toList());
    }
}
