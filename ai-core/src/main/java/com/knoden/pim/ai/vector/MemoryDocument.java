package com.knoden.pim.ai.vector;

import org.springframework.ai.document.Document;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A typed, immutable value wrapper around a Spring AI {@link Document}.
 *
 * <p>Standardises the metadata schema used across all vector store entries so
 * that metadata filtering is reliable. Every document stored through
 * {@link VectorStoreService} is represented as a {@code MemoryDocument} first,
 * then converted to a Spring AI {@link Document} for embedding and storage.
 *
 * <h2>Metadata fields</h2>
 * The following fields are written to {@link Document} metadata:
 * <ul>
 *   <li>{@value #FIELD_TYPE}            — {@link MemoryType} name</li>
 *   <li>{@value #FIELD_USER_ID}         — owning user identifier</li>
 *   <li>{@value #FIELD_CONVERSATION_ID} — conversation UUID (may be null)</li>
 *   <li>{@value #FIELD_TIMESTAMP}       — ISO-8601 creation time</li>
 *   <li>{@value #FIELD_SOURCE}          — free-form source label</li>
 *   <li>{@value #FIELD_CITATION}        — optional; how an answer names this text, e.g.
 *       {@code Lease, page 4} (an extra field, set with {@link Builder#metadata})</li>
 *   <li>{@value #FIELD_FIRST_DAY}, {@value #FIELD_LAST_DAY} — optional; the days an app record is
 *       about, as epoch days (extra fields)</li>
 *   <li>{@value #FIELD_PEOPLE} — optional; who an app record is about, as {@link PeopleWords} (an
 *       extra field)</li>
 * </ul>
 *
 * <h2>Construction</h2>
 * Use the {@link Builder} or the convenience factory methods
 * ({@link #journalEntry}, {@link #conversationTurn}, {@link #fact}).
 */
public final class MemoryDocument {

    // ── Metadata field-name constants ──────────────────────────────────────────

    public static final String FIELD_TYPE            = "memoryType";
    public static final String FIELD_USER_ID         = "userId";
    public static final String FIELD_CONVERSATION_ID = "conversationId";
    public static final String FIELD_TIMESTAMP       = "timestamp";
    public static final String FIELD_SOURCE          = "source";
    /** How an answer names this text, e.g. {@code Lease, page 4}. Chat's memory recall names every
     * recalled text that has one in the reply's "Sources:" line, and recalls a
     * {@link MemoryType#DOCUMENT_FILE} passage only with one: an answer from a user's document must
     * say which document it came from. */
    public static final String FIELD_CITATION        = "citation";
    /** The first and last day an {@link MemoryType#APP_RECORD} is about (an appointment's, a task's due
     * date, a diary entry's), as {@link java.time.LocalDate#toEpochDay() epoch days}: numbers, which both
     * stores' filters compare. Recall by meaning misses a question about days ("what's on next week?");
     * PIM picks the records in those days by these instead (see VectorStoreService#datedWithin). */
    public static final String FIELD_FIRST_DAY       = "firstDay";
    public static final String FIELD_LAST_DAY        = "lastDay";
    /** Who an {@link MemoryType#APP_RECORD} is about besides the user, as {@link PeopleWords}: a list of
     * lowercased name words and email addresses. Recall by meaning misses "what do I email Marta
     * about?" (a name is a few words of a long text); PIM picks every record about the people a
     * question names by this instead (see VectorStoreService#about). Both stores' filters match a
     * list field when any of its words equals the one asked for. */
    public static final String FIELD_PEOPLE          = "people";

    // ── Memory types ───────────────────────────────────────────────────────────

    /**
     * The semantic category of a memory document.
     * Used for metadata-filtered retrieval via {@link VectorStoreService#searchByType}.
     */
    public enum MemoryType {
        /** A personal journal or journal entry. */
        JOURNAL_ENTRY,
        /** A single turn (user or assistant) from a conversation. */
        CONVERSATION_TURN,
        /** A discrete fact or note injected by the system or user. */
        FACT,
        /** A summary generated from a completed conversation. */
        CONVERSATION_SUMMARY,
        /** One Author document segment, indexed for retrieval scoped to its documentId. */
        AUTHOR_SEGMENT,
        /** One Task item. */
        TASK_ITEM,
        /** A finalized Plan session's discussion/narrative. */
        PLAN_SESSION,
        /** A single mail the Signal Gate classified as SIGNAL (see comm.email + ai.mail.FilteringSkill). */
        MAIL_MESSAGE,
        /** One Calendar appointment. */
        CALENDAR_APPOINTMENT,
        /** One Worklog time entry. */
        WORKLOG_ENTRY,
        /** One inbound IM message, across every platform (see pimi-im + ai.im.ImAnalysisSkill). */
        IM_MESSAGE,
        /** One chunk of a saved personal document's extracted text, scoped to its documentId
         * (see records.documents + ai.documents.DocumentRagBridge). */
        DOCUMENT_FILE,
        /** One discarded Notes post-it, archived on discard rather than lost outright
         * (see journal.notes + ai.DefaultNotesArchiveService). */
        QUICK_NOTE,
        /** One record an app asked the assistant to remember (MemoryMessage.Remember), e.g. a
         * Diary entry; its app is the document's source. */
        APP_RECORD,
        /** Bookkeeping, never recalled: marks that a profile's memory has had an app's records caught
         * up (MemoryMessage.CatchUp; see BaseAppMemoryService). */
        MEMORY_MARKER
    }

    // ── Fields ─────────────────────────────────────────────────────────────────

    private final String id;
    private final String text;
    private final MemoryType type;
    private final String userId;
    private final UUID conversationId;   // nullable
    private final Instant timestamp;
    private final String source;
    private final Map<String, Object> extraMetadata;

    // ── Constructor ────────────────────────────────────────────────────────────

    private MemoryDocument(Builder builder) {
        this.id             = builder.id != null ? builder.id : UUID.randomUUID().toString();
        this.text           = builder.text;
        this.type           = builder.type;
        this.userId         = builder.userId;
        this.conversationId = builder.conversationId;
        this.timestamp      = builder.timestamp != null ? builder.timestamp : Instant.now();
        this.source         = builder.source != null ? builder.source : "";
        // Drop null keys/values before the immutable copy: Map.copyOf rejects them with an NPE,
        // and callers legitimately pass an absent optional field as null (e.g.
        // DefaultWorklogArchiveService indexing an entry with no projectId).
        Map<String, Object> cleanedMetadata = new HashMap<>();
        builder.extraMetadata.forEach((key, value) -> {
            if (key != null && value != null) cleanedMetadata.put(key, value);
        });
        this.extraMetadata  = Map.copyOf(cleanedMetadata);
    }

    // ── Factory methods ────────────────────────────────────────────────────────

    /** Convenience factory: creates a journal-entry memory. */
    public static MemoryDocument journalEntry(String userId, String entryText) {
        return builder().userId(userId).type(MemoryType.JOURNAL_ENTRY).text(entryText).build();
    }

    /** Convenience factory: creates a conversation-turn memory. */
    public static MemoryDocument conversationTurn(String userId,
                                                  UUID conversationId,
                                                  String turnText) {
        return builder()
                .userId(userId)
                .conversationId(conversationId)
                .type(MemoryType.CONVERSATION_TURN)
                .text(turnText)
                .build();
    }

    /** Convenience factory: creates a discrete fact memory. */
    public static MemoryDocument fact(String userId, String factText, String source) {
        return builder()
                .userId(userId)
                .type(MemoryType.FACT)
                .text(factText)
                .source(source)
                .build();
    }

    // ── Conversion ─────────────────────────────────────────────────────────────

    /**
     * Convert to a Spring AI {@link Document} ready for embedding and storage.
     * All standard metadata fields are written; extra metadata is merged on top.
     */
    public Document toDocument() {
        Map<String, Object> metadata = new HashMap<>(extraMetadata);
        metadata.put(FIELD_TYPE,  type.name());
        metadata.put(FIELD_USER_ID, userId != null ? userId : "");
        metadata.put(FIELD_TIMESTAMP, timestamp.toString());
        metadata.put(FIELD_SOURCE, source);
        if (conversationId != null) {
            metadata.put(FIELD_CONVERSATION_ID, conversationId.toString());
        }
        return Document.builder()
                .id(id)
                .text(text)
                .metadata(metadata)
                .build();
    }

    /**
     * Reconstruct a {@code MemoryDocument} from a Spring AI {@link Document}
     * retrieved from the vector store.
     */
    public static MemoryDocument fromDocument(Document doc) {
        Map<String, Object> meta = doc.getMetadata();

        MemoryType type = MemoryType.FACT;
        Object rawType = meta.get(FIELD_TYPE);
        if (rawType instanceof String s) {
            try { type = MemoryType.valueOf(s); } catch (IllegalArgumentException ignore) {}
        }

        UUID conversationId = null;
        Object rawCid = meta.get(FIELD_CONVERSATION_ID);
        if (rawCid instanceof String s && !s.isBlank()) {
            try { conversationId = UUID.fromString(s); } catch (Exception ignore) {}
        }

        Instant timestamp = Instant.now();
        Object rawTs = meta.get(FIELD_TIMESTAMP);
        if (rawTs instanceof String s) {
            try { timestamp = Instant.parse(s); } catch (Exception ignore) {}
        }

        Map<String, Object> extra = new HashMap<>(meta);
        extra.remove(FIELD_TYPE);
        extra.remove(FIELD_USER_ID);
        extra.remove(FIELD_CONVERSATION_ID);
        extra.remove(FIELD_TIMESTAMP);
        extra.remove(FIELD_SOURCE);

        return builder()
                .id(doc.getId())
                .text(doc.getText())
                .type(type)
                .userId((String) meta.getOrDefault(FIELD_USER_ID, ""))
                .conversationId(conversationId)
                .timestamp(timestamp)
                .source((String) meta.getOrDefault(FIELD_SOURCE, ""))
                .extraMetadata(extra)
                .build();
    }

    // ── Accessors ──────────────────────────────────────────────────────────────

    public String getId()                    { return id; }
    public String getText()                  { return text; }
    public MemoryType getType()              { return type; }
    public String getUserId()                { return userId; }
    public UUID getConversationId()          { return conversationId; }
    public Instant getTimestamp()            { return timestamp; }
    public String getSource()                { return source; }
    public Map<String, Object> getExtraMetadata() { return extraMetadata; }

    @Override
    public String toString() {
        return "MemoryDocument{id=" + id + ", type=" + type
                + ", userId=" + userId + ", ts=" + timestamp + "}";
    }

    // ── Builder ────────────────────────────────────────────────────────────────

    public static Builder builder() { return new Builder(); }

    /** A builder pre-populated with this document's current fields, for producing a modified copy. */
    public Builder toBuilder() {
        return builder()
                .id(id)
                .text(text)
                .type(type)
                .userId(userId)
                .conversationId(conversationId)
                .timestamp(timestamp)
                .source(source)
                .extraMetadata(extraMetadata);
    }

    public static final class Builder {
        private String id;
        private String text;
        private MemoryType type = MemoryType.FACT;
        private String userId;
        private UUID conversationId;
        private Instant timestamp;
        private String source;
        private final Map<String, Object> extraMetadata = new HashMap<>();

        public Builder id(String id)                       { this.id = id; return this; }
        public Builder text(String text)                   { this.text = text; return this; }
        public Builder type(MemoryType type)               { this.type = type; return this; }
        public Builder userId(String userId)               { this.userId = userId; return this; }
        public Builder conversationId(UUID cid)            { this.conversationId = cid; return this; }
        public Builder timestamp(Instant ts)               { this.timestamp = ts; return this; }
        public Builder source(String source)               { this.source = source; return this; }
        public Builder metadata(String key, Object value)  { this.extraMetadata.put(key, value); return this; }
        public Builder extraMetadata(Map<String, Object> m){ this.extraMetadata.putAll(m); return this; }

        public MemoryDocument build() {
            if (text == null || text.isBlank()) {
                throw new IllegalStateException("MemoryDocument text must not be blank");
            }
            return new MemoryDocument(this);
        }
    }
}