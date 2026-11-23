package com.knoden.pim.storage.household;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HouseholdMemberRepository extends JpaRepository<HouseholdMemberRecord, Long> {

    List<HouseholdMemberRecord> findByProfileId(String profileId);

    List<HouseholdMemberRecord> findByHouseholdIdOrderByJoinedAtAsc(UUID householdId);

    boolean existsByHouseholdIdAndProfileId(UUID householdId, String profileId);

    void deleteByHouseholdIdAndProfileId(UUID householdId, String profileId);

    void deleteByHouseholdId(UUID householdId);
}
