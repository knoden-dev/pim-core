package com.knoden.pim.storage.portable.porttest;

import com.knoden.pim.storage.portable.PortableFileLocation;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/** Test-only: a numbered row with what real records have (tags, timestamps, a version, a file). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "port_note")
public class PortNoteRecord {

    public enum Color { YELLOW, BLUE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "profile_id", nullable = false)
    private String profileId;

    @Size(max = 40)
    private String text;

    @Column(name = "note_day")
    private LocalDate day;

    private BigDecimal amount;

    private boolean pinned;

    @Enumerated(EnumType.STRING)
    private Color color;

    @PortableFileLocation
    private String filePath;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "port_note_tags", joinColumns = @JoinColumn(name = "note_id"))
    @Column(name = "tag")
    private Set<String> tags = new HashSet<>();

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @Version
    private Long version;
}
