package com.knoden.pim.storage.portable.porttest;

import com.knoden.pim.storage.portable.NotAReference;
import com.knoden.pim.storage.portable.PortableReference;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/** Test-only: a UUID row pointing at a note by a plain field, and at an earlier photo of its own kind. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "port_photo")
public class PortPhotoRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @TenantId
    @Column(name = "profile_id", nullable = false)
    private String profileId;

    @PortableReference(PortNoteRecord.class)
    private Long noteId;

    @PortableReference(PortPhotoRecord.class)
    private UUID previousId;

    @NotAReference
    private String cameraId;

    @PortableReference(entity = "PortNoteRecord")
    private Long albumNoteId;

    @PortableReference(entity = "NotInstalledRecord")
    private Long elsewhereId;

    @Column(columnDefinition = "bytea")
    private byte[] data;
}
