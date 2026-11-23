package com.knoden.pim.storage.household.tenanttest;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/** Test-only tenant-scoped entity - the same {@code @TenantId} base every real per-person record
 * uses, so what holds here holds for them. Carries an {@code @ElementCollection} like Contacts'
 * phones or Task's tags, which a purge has to clear too. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "tenant_probe")
public class TenantProbeRecord extends TenantProbeBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String label;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tenant_probe_tags", joinColumns = @JoinColumn(name = "probe_id"))
    @Column(name = "tag")
    private Set<String> tags = new HashSet<>();

    public static TenantProbeRecord labelled(String label) {
        TenantProbeRecord record = new TenantProbeRecord();
        record.setLabel(label);
        record.getTags().add(label + "-tag");
        return record;
    }
}
