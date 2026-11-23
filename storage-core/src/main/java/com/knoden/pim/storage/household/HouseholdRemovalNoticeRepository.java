package com.knoden.pim.storage.household;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HouseholdRemovalNoticeRepository extends JpaRepository<HouseholdRemovalNoticeRecord, Long> {

    List<HouseholdRemovalNoticeRecord> findByRemovedProfileIdOrderByCreatedAtAsc(String removedProfileId);

    void deleteByRemovedProfileId(String removedProfileId);

    void deleteByRemovedProfileIdAndHouseholdId(String removedProfileId, UUID householdId);
}
