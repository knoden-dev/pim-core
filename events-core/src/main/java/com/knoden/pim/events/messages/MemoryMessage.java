package com.knoden.pim.events.messages;

import java.time.LocalDate;
import java.util.List;

/**
 * The assistant's long-term memory of an app's records, for apps that aren't the AI module. What
 * the user saves is what PIM learns them from: an app keeps each record it saves where the
 * assistant recalls it ({@link Remember}) and drops one the user deletes ({@link Forget}). Each
 * record is named by its app ({@code source}, e.g. "diary") and the app's own {@code key} for it;
 * remembering the same source and key again replaces the earlier text.
 * <p>
 * Records saved before an app remembered them are caught up once per person: when the person
 * opens the app, it asks ({@link CatchUpCheck}); only if that person's memory hasn't had this
 * app's records at this {@code version} yet does the AI module answer {@link CatchUpWanted}, and
 * the app then sends them all ({@link CatchUp}). An app raises its version when what it remembers
 * changes, so everyone's memory is caught up again.
 * <p>
 * Records belong to the profile acting when the message is handled, so one profile can neither
 * read nor remove another's. Apps never depend on the AI stack; without an AI module, or an edition
 * without a vector store, nothing answers and nothing is kept.
 * <p>
 * Server-side only: none is client-sendable.
 */
public sealed interface MemoryMessage extends EventMessage
        permits MemoryMessage.Remember, MemoryMessage.Forget, MemoryMessage.CatchUpCheck,
                MemoryMessage.CatchUpWanted, MemoryMessage.CatchUp {

    /**
     * Remember {@code text} as the record {@code key} of {@code source}, replacing an earlier one.
     * {@code firstDay} and {@code lastDay} are the days it is about (an appointment's, a task's due
     * date, a diary entry's), so a question about those days finds it; both null when it has none.
     */
    record Remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay) implements MemoryMessage {
        public Remember {
            if (firstDay == null || lastDay == null) {
                firstDay = firstDay == null ? lastDay : firstDay;
                lastDay = lastDay == null ? firstDay : lastDay;
            } else if (lastDay.isBefore(firstDay)) {
                lastDay = firstDay;
            }
        }

        /** A record about no day in particular. */
        public Remember(String source, String key, String text) {
            this(source, key, text, null, null);
        }
    }

    /** Forget these records of {@code source}; keys never remembered are ignored. */
    record Forget(String source, List<String> keys) implements MemoryMessage {
        public Forget {
            keys = List.copyOf(keys);
        }
    }

    /** App -&gt; AI, when the person opens the app: has their memory had {@code source}'s records at {@code version}? */
    record CatchUpCheck(String source, int version) implements MemoryMessage {}

    /** AI -&gt; the app named {@code source}: it hasn't; send them ({@link CatchUp}). */
    record CatchUpWanted(String source, int version) implements MemoryMessage {}

    /** App -&gt; AI: every record of {@code source} the person has now, remembered as {@link Remember} would. */
    record CatchUp(String source, int version, List<Record> records) implements MemoryMessage {
        public CatchUp {
            records = List.copyOf(records);
        }
    }

    /** One record of a {@link CatchUp}: the app's key for it, the text to remember and its days (see {@link Remember}). */
    record Record(String key, String text, LocalDate firstDay, LocalDate lastDay) {
        public Record {
            if (firstDay == null || lastDay == null) {
                firstDay = firstDay == null ? lastDay : firstDay;
                lastDay = lastDay == null ? firstDay : lastDay;
            } else if (lastDay.isBefore(firstDay)) {
                lastDay = firstDay;
            }
        }

        /** A record about no day in particular. */
        public Record(String key, String text) {
            this(key, text, null, null);
        }
    }
}
