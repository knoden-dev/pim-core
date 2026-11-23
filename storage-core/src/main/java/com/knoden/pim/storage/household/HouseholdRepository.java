package com.knoden.pim.storage.household;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface HouseholdRepository extends JpaRepository<HouseholdRecord, UUID> {
}
