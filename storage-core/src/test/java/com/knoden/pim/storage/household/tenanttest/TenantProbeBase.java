package com.knoden.pim.storage.household.tenanttest;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

/** The tenant column every per-person record carries (pim-apps' AbstractJournalRecord, a pimi's
 * own records), so what holds for the probes holds for them. */
@Getter
@Setter
@MappedSuperclass
public abstract class TenantProbeBase {

    @TenantId
    @Column(name = "profile_id")
    private String profileId;
}
