package com.knoden.pim.ai.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The AI's part of moving a person's data: their memory, as {@code memory.jsonl} (one document per
 * line: id, type, text, time, source, conversation and the other metadata; never the owner, never
 * the embedding) and {@code memory.json} (format and count). The current profile's, bound by the
 * caller.
 * <p>
 * Memory that is rebuilt from data that moves anyway stays behind: an app's records
 * ({@link MemoryDocument.MemoryType#APP_RECORD}) and their markers come back through the apps'
 * catch-up once their rows are in, and a document's passages ({@code DOCUMENT_FILE}) are tied to
 * the document's id, which changes, so the documents app indexes them again. Everything else (saved
 * conversations, facts, mail and messages kept for recall) is embedded again on the new PIM, with
 * the model there, under ids of the new owner's own.
 */
@Slf4j
@Component
public class MemoryPorter {

    static final String FILE = "memory.jsonl";
    static final String SUMMARY = "memory.json";
    static final int FORMAT = 1;
    private static final int BATCH = 32;
    private static final Set<MemoryDocument.MemoryType> REBUILT = Set.of(MemoryDocument.MemoryType.APP_RECORD,
            MemoryDocument.MemoryType.MEMORY_MARKER, MemoryDocument.MemoryType.DOCUMENT_FILE);
    private static final Set<String> STANDARD = Set.of("id", "type", "text", "timestamp", "source", "conversationId", "metadata");

    private final ObjectProvider<VectorStoreService> vectorStore;
    private final CurrentProfile currentProfile;
    private final int maxDocuments;
    private final int maxTextChars;
    private final ObjectMapper mapper = new ObjectMapper();

    public MemoryPorter(ObjectProvider<VectorStoreService> vectorStore, CurrentProfile currentProfile,
                        @Value("${pim.ai.import.max-memories:100000}") int maxDocuments,
                        @Value("${pim.ai.import.max-memory-chars:200000}") int maxTextChars) {
        this.vectorStore = vectorStore;
        this.currentProfile = currentProfile;
        this.maxDocuments = maxDocuments;
        this.maxTextChars = maxTextChars;
    }

    /** What an import took in, and what it left out (in words for the person). */
    public record Imported(int documents, List<String> leftOut) {}

    /** Writes the current profile's memory into {@code folder}. */
    public int exportTo(Path folder) {
        requirePersonal();
        VectorStoreService store = vectorStore.getIfAvailable();
        List<MemoryDocument> documents = store == null ? List.of() : store.allOfProfile(maxDocuments + 1);
        if (documents.size() > maxDocuments) {
            throw new IllegalStateException("More than " + maxDocuments + " memories to export");
        }
        String owner = currentProfile.profileId();
        int written = 0;
        try {
            Files.createDirectories(folder);
            try (BufferedWriter out = Files.newBufferedWriter(folder.resolve(FILE), StandardCharsets.UTF_8)) {
                for (MemoryDocument document : documents) {
                    if (!owner.equals(document.getUserId())) {
                        throw new IllegalStateException("Refusing to export a memory that belongs to someone else");
                    }
                    if (REBUILT.contains(document.getType())) {
                        continue;
                    }
                    out.write(mapper.writeValueAsString(toJson(document)));
                    out.write('\n');
                    written++;
                }
            }
            ObjectNode summary = mapper.createObjectNode().put("format", FORMAT).put("documents", written);
            mapper.writerWithDefaultPrettyPrinter().writeValue(folder.resolve(SUMMARY).toFile(), summary);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return written;
    }

    /**
     * Reads {@code folder} into the current profile's memory, which must hold nothing that moves.
     *
     * @throws MemoryImportRefused with words for the person
     */
    public Imported importFrom(Path folder) {
        requirePersonal();
        Path file = folder.resolve(FILE);
        if (!Files.isRegularFile(folder.resolve(SUMMARY)) || !Files.isRegularFile(file)) {
            return new Imported(0, List.of()); // an export without memory, or from a PIM that keeps none
        }
        Set<String> leftOut = new LinkedHashSet<>();
        VectorStoreService store = vectorStore.getIfAvailable();
        try {
            JsonNode summary = mapper.readTree(folder.resolve(SUMMARY).toFile());
            if (summary == null || !summary.path("format").isInt()) {
                throw new MemoryImportRefused("This file is damaged or incomplete.");
            }
            if (summary.path("format").asInt() > FORMAT) {
                throw new MemoryImportRefused("This file comes from a newer PIM. Update this PIM first.");
            }
            int listed = summary.path("documents").asInt();
            if (listed > maxDocuments) {
                throw new MemoryImportRefused("This file holds more memories than this PIM accepts.");
            }
            if (listed == 0) {
                return new Imported(0, List.of());
            }
            if (store == null) {
                return new Imported(0, List.of("The AI's memory, which this PIM doesn't keep"));
            }
            if (store.allOfProfile(maxDocuments).stream().anyMatch(d -> !REBUILT.contains(d.getType()))) {
                throw new MemoryImportRefused("This account's AI memory isn't empty. Data can only be moved into an empty account.");
            }
            int count = 0;
            List<MemoryDocument> batch = new ArrayList<>(BATCH);
            try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                for (String line; (line = in.readLine()) != null; ) {
                    if (line.isBlank()) {
                        continue;
                    }
                    if (++count > listed) {
                        throw new MemoryImportRefused("This file is damaged or incomplete.");
                    }
                    MemoryDocument document = fromJson(line, leftOut);
                    if (document == null) {
                        continue;
                    }
                    if (document.getType() == MemoryDocument.MemoryType.CONVERSATION_SUMMARY && document.getConversationId() != null) {
                        // Under the id the conversation's next save will use, so it replaces this one.
                        store.storeConversation(document.getConversationId(), document.getText());
                        continue;
                    }
                    batch.add(document);
                    if (batch.size() == BATCH) {
                        store.storeAll(batch);
                        batch = new ArrayList<>(BATCH);
                    }
                }
            }
            store.storeAll(batch);
            if (count != listed) {
                throw new MemoryImportRefused("This file is damaged or incomplete.");
            }
            log.info("Imported {} memories", count);
            return new Imported(count, new ArrayList<>(leftOut));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private ObjectNode toJson(MemoryDocument document) {
        ObjectNode node = mapper.createObjectNode();
        node.put("id", document.getId());
        node.put("type", document.getType().name());
        node.put("text", document.getText());
        node.put("timestamp", document.getTimestamp() == null ? null : document.getTimestamp().toString());
        node.put("source", document.getSource());
        node.put("conversationId", document.getConversationId() == null ? null : document.getConversationId().toString());
        ObjectNode metadata = node.putObject("metadata");
        document.getExtraMetadata().forEach((key, value) -> {
            if (!STANDARD_METADATA.contains(key)) {
                metadata.set(key, mapper.valueToTree(value));
            }
        });
        return node;
    }

    private static final Set<String> STANDARD_METADATA = Set.of(MemoryDocument.FIELD_TYPE, MemoryDocument.FIELD_USER_ID,
            MemoryDocument.FIELD_TIMESTAMP, MemoryDocument.FIELD_SOURCE, MemoryDocument.FIELD_CONVERSATION_ID, "distance");

    /** The document a line describes, as a new one of the current profile; null if it stays behind. */
    private MemoryDocument fromJson(String line, Set<String> leftOut) {
        JsonNode node;
        try {
            node = mapper.readTree(line);
        } catch (IOException e) {
            throw new MemoryImportRefused("This file is damaged or incomplete.");
        }
        if (node == null || !node.isObject() || !node.path("text").isTextual() || !node.path("type").isTextual()
                || !node.path("id").isTextual()) {
            throw new MemoryImportRefused("This file is damaged or incomplete.");
        }
        MemoryDocument.MemoryType type;
        try {
            type = MemoryDocument.MemoryType.valueOf(node.path("type").asText());
        } catch (IllegalArgumentException e) {
            leftOut.add("Memories of a kind this PIM doesn't keep (" + node.path("type").asText() + ")");
            return null;
        }
        if (REBUILT.contains(type)) {
            return null;
        }
        String text = node.path("text").asText();
        if (text.isBlank()) {
            return null;
        }
        if (text.length() > maxTextChars) {
            throw new MemoryImportRefused("A memory in this file is longer than this PIM accepts.");
        }
        String owner = currentProfile.profileId();
        MemoryDocument.Builder builder = MemoryDocument.builder()
                // An id of the new owner's own: one from the file could be someone else's here.
                .id(UUID.nameUUIDFromBytes(("moved\u0000" + owner + "\u0000" + node.path("id").asText())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .type(type)
                .text(text)
                .source(node.path("source").isTextual() ? node.path("source").asText() : null)
                .timestamp(instant(node.path("timestamp")));
        if (node.path("conversationId").isTextual()) {
            try {
                builder.conversationId(UUID.fromString(node.path("conversationId").asText()));
            } catch (IllegalArgumentException e) {
                throw new MemoryImportRefused("This file is damaged or incomplete.");
            }
        }
        for (Map.Entry<String, JsonNode> entry : node.path("metadata").properties()) {
            JsonNode value = entry.getValue();
            if (STANDARD_METADATA.contains(entry.getKey())) {
                continue;
            }
            if (value.isTextual()) {
                builder.metadata(entry.getKey(), value.asText());
            } else if (value.isIntegralNumber()) {
                builder.metadata(entry.getKey(), value.asLong());
            } else if (value.isNumber()) {
                builder.metadata(entry.getKey(), value.asDouble());
            } else if (value.isBoolean()) {
                builder.metadata(entry.getKey(), value.asBoolean());
            }
        }
        node.properties().stream().map(Map.Entry::getKey).filter(key -> !STANDARD.contains(key)).findAny()
                .ifPresent(key -> leftOut.add("Details of memories this PIM doesn't keep"));
        return builder.build();
    }

    private static Instant instant(JsonNode value) {
        if (!value.isTextual()) {
            return Instant.now();
        }
        try {
            return Instant.parse(value.asText());
        } catch (java.time.format.DateTimeParseException e) {
            throw new MemoryImportRefused("This file is damaged or incomplete.");
        }
    }

    /** Moving memory is a person's own: never while acting in a space or household, whose memory isn't theirs to take. */
    private static void requirePersonal() {
        if (TenantScope.active().isPresent()) {
            throw new IllegalStateException("Move a person's memory outside any space or household scope");
        }
    }
}
