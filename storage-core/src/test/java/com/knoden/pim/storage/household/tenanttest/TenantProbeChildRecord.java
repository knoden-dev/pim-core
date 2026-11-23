package com.knoden.pim.storage.household.tenanttest;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Test-only tenant-scoped entity pointing at another one (like Obra's candidate -> session), so a
 * purge has to remove it before the row it references. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "tenant_probe_child")
public class TenantProbeChildRecord extends TenantProbeBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", nullable = false)
    private TenantProbeRecord parent;

    public static TenantProbeChildRecord of(TenantProbeRecord parent) {
        TenantProbeChildRecord child = new TenantProbeChildRecord();
        child.setParent(parent);
        return child;
    }
}
