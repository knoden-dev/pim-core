package com.knoden.pim.workspaces.jpa;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Maps the table only a pimi's own migration creates (see PimiMigrationsBeforeJpaTest). */
@Entity
@Table(name = "pimi_note")
public class PimiNote {
    @Id
    private UUID id;

    private String text;

    protected PimiNote() {
    }

    public UUID getId() {
        return id;
    }

    public String getText() {
        return text;
    }
}
