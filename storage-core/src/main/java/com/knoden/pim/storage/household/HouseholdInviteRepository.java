package com.knoden.pim.storage.household;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HouseholdInviteRepository extends JpaRepository<HouseholdInviteRecord, Long> {

    List<HouseholdInviteRecord> findByInvitedProfileIdOrderByCreatedAtAsc(String invitedProfileId);

    List<HouseholdInviteRecord> findByHouseholdIdOrderByCreatedAtAsc(UUID householdId);

    Optional<HouseholdInviteRecord> findByHouseholdIdAndInvitedProfileId(UUID householdId, String invitedProfileId);

    void deleteByHouseholdId(UUID householdId);

    void deleteByInvitedProfileId(String invitedProfileId);
}
