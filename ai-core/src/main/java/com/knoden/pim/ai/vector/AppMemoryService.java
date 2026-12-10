package com.knoden.pim.ai.vector;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Worker for the assistant's memory of app records (pim-core's {@code MemoryMessage}): keeps each
 * record as one {@link MemoryDocument.MemoryType#APP_RECORD} document in long-term memory, where
 * the assistant recalls it, under an id made from the acting profile, the app and the app's key.
 * Called by the AI module's Messenger; unaware of the event bus.
 */
public interface AppMemoryService {

    /** Keeps {@code text} as record {@code key} of {@code source}, replacing an earlier version. */
    default void remember(String source, String key, String text) {
        remember(source, key, text, null, null);
    }

    /**
     * As {@link #remember(String, String, String)}, with the days the record is about (both null for
     * none), so a question about those days finds it (see MemoryDocument#FIELD_FIRST_DAY).
     */
    default void remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay) {
        remember(source, key, text, firstDay, lastDay, List.of());
    }

    /**
     * As {@link #remember(String, String, String, LocalDate, LocalDate)}, with who the record is about
     * besides the user (names and email addresses; empty for none), so a question naming one of them
     * finds every record about them (see MemoryDocument#FIELD_PEOPLE).
     */
    void remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay, List<String> people);

    /** A record's text, the days it is about (both null for none) and its people, for {@link #catchUpDated}. */
    record Entry(String text, LocalDate firstDay, LocalDate lastDay, List<String> people) {
        public Entry {
            people = people == null ? List.of() : List.copyOf(people);
        }

        /** A record about no one in particular. */
        public Entry(String text, LocalDate firstDay, LocalDate lastDay) {
            this(text, firstDay, lastDay, List.of());
        }
    }

    /** Drops these records of {@code source} for the acting profile. */
    void forget(String source, List<String> keys);

    /**
     * Whether the acting profile's memory still needs {@code source}'s records at {@code version}
     * caught up, and no catch-up of them is already under way. True claims it: a second call
     * answers false until {@link #catchUp} has run or the claim has gone stale. False without a
     * vector store: there is nothing to catch up into.
     */
    boolean claimCatchUp(String source, int version);

    /**
     * Keeps every one of {@code records} (key to text) as {@link #remember} would, then marks
     * {@code source} at {@code version} as caught up for the acting profile. A failure part way
     * leaves it unmarked, so the next {@link #claimCatchUp} asks again.
     */
    default void catchUp(String source, int version, Map<String, String> records) {
        Map<String, Entry> entries = new java.util.LinkedHashMap<>();
        records.forEach((key, text) -> entries.put(key, new Entry(text, null, null)));
        catchUpDated(source, version, entries);
    }

    /** As {@link #catchUp}, each record with the days it is about. */
    void catchUpDated(String source, int version, Map<String, Entry> records);

    /**
     * Drops everything in the acting profile's memory, not only app records, and any catch-up of
     * theirs still under way. For erasing a person whose account is being deleted.
     */
    void forgetEverything();
}
