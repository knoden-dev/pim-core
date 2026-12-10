package com.knoden.pim.events.messages;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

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
 * Inside a shared space (docs/SHARED_SPACES.md, a law firm's matter) an app wraps the message in
 * {@link InSpace}: the record is then the space's, kept and recalled only there, and never enters the
 * person's own memory, so someone later taken off the space keeps nothing of it.
 * <p>
 * Server-side only: none is client-sendable.
 */
public sealed interface MemoryMessage extends EventMessage
        permits MemoryMessage.Remember, MemoryMessage.Forget, MemoryMessage.CatchUpCheck,
                MemoryMessage.CatchUpWanted, MemoryMessage.CatchUp, MemoryMessage.InSpace {

    /**
     * Remember {@code text} as the record {@code key} of {@code source}, replacing an earlier one.
     * {@code firstDay} and {@code lastDay} are the days it is about (an appointment's, a task's due
     * date, a diary entry's), so a question about those days finds it; both null when it has none.
     * {@code people} are who it is about other than the user, as the app knows them: names and email
     * addresses ("Marta Lindstrom", "marta@example.org"; an email's other people, an appointment's
     * attendees), so a question naming one of them finds every record about them; empty for none.
     */
    record Remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay,
                    List<String> people) implements MemoryMessage {
        public Remember {
            if (firstDay == null || lastDay == null) {
                firstDay = firstDay == null ? lastDay : firstDay;
                lastDay = lastDay == null ? firstDay : lastDay;
            } else if (lastDay.isBefore(firstDay)) {
                lastDay = firstDay;
            }
            people = MemoryMessage.cleanPeople(people);
        }

        /** A record about no one in particular. */
        public Remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay) {
            this(source, key, text, firstDay, lastDay, List.of());
        }

        /** A record about no day and no one in particular. */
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

    /** One record of a {@link CatchUp}: the app's key for it, the text to remember, its days and its people (see {@link Remember}). */
    record Record(String key, String text, LocalDate firstDay, LocalDate lastDay, List<String> people) {
        public Record {
            if (firstDay == null || lastDay == null) {
                firstDay = firstDay == null ? lastDay : firstDay;
                lastDay = lastDay == null ? firstDay : lastDay;
            } else if (lastDay.isBefore(firstDay)) {
                lastDay = firstDay;
            }
            people = MemoryMessage.cleanPeople(people);
        }

        /** A record about no one in particular. */
        public Record(String key, String text, LocalDate firstDay, LocalDate lastDay) {
            this(key, text, firstDay, lastDay, List.of());
        }

        /** A record about no day in particular. */
        public Record(String key, String text) {
            this(key, text, null, null);
        }
    }

    /** At most this many people per record, each at most {@value #PERSON_CHARS} characters, blanks dropped. */
    int MAX_PEOPLE = 50;
    int PERSON_CHARS = 320;

    private static List<String> cleanPeople(List<String> people) {
        return people == null ? List.of() : people.stream()
                .filter(java.util.Objects::nonNull).map(String::strip).filter(person -> !person.isEmpty())
                .map(person -> person.length() > PERSON_CHARS ? person.substring(0, PERSON_CHARS) : person)
                .distinct().limit(MAX_PEOPLE).toList();
    }

    /**
     * {@code message} for the shared space {@code spaceId} rather than the acting person: kept under
     * the space, recalled only for work in it. The AI module first checks that the acting person may
     * enter the space now ({@code SpaceDirectory#mayEnter}) and drops the message if not. A catch-up
     * check is answered in kind: {@code InSpace(spaceId, CatchUpWanted)}.
     */
    record InSpace(UUID spaceId, MemoryMessage message) implements MemoryMessage {
        public InSpace {
            java.util.Objects.requireNonNull(spaceId, "spaceId");
            if (!(message instanceof Remember || message instanceof Forget || message instanceof CatchUpCheck
                    || message instanceof CatchUp || message instanceof CatchUpWanted)) {
                throw new IllegalArgumentException("Not a message a space's memory takes: " + message);
            }
        }
    }
}
