package com.knoden.pim.storage.household.tenanttest;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantProbeRepository extends JpaRepository<TenantProbeRecord, Long> {
}
