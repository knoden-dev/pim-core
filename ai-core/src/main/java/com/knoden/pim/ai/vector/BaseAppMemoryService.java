package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores app records through {@link VectorStoreService}, which scopes every document to the acting
 * profile. The document id is a name-based UUID of profile, source and key: remembering a record
 * again replaces it (both vector stores upsert by id), and a profile can only ever name, and so
 * forget, its own documents. Without a vector store (an edition that has none) all are no-ops.
 * <p>
 * A finished catch-up is marked with a {@link MemoryDocument.MemoryType#MEMORY_MARKER} document
 * beside the records it covers, so the mark lives and goes with the memory itself: a vector store
 * that is emptied is caught up again. Recall leaves markers out.
 * <p>
 * Never logs a record's text or key: they are the user's content.
 */
@Slf4j
public abstract class BaseAppMemoryService implements AppMemoryService {

    /** The marker's metadata naming what it covers: {@code <source>@<version>}. */
    static final String FIELD_CAUGHT_UP = "caughtUp";
    /** How many records are embedded per store call during a catch-up. */
    static final int CATCH_UP_BATCH = 32;
    /** How long a claim holds without its catch-up arriving (the app may be off, or its diary locked). */
    static final Duration CLAIM_TIMEOUT = Duration.ofMinutes(10);

    private final ObjectProvider<VectorStoreService> vectorStoreService;
    private final CurrentProfile currentProfile;
    private final Clock clock;
    /** Catch-ups claimed and not yet done, by profile, source and version, with when they were claimed. */
    private final Map<String, Instant> claims = new ConcurrentHashMap<>();

    protected BaseAppMemoryService(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile) {
        this(vectorStoreService, currentProfile, Clock.systemUTC());
    }

    protected BaseAppMemoryService(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile,
                                   Clock clock) {
        this.vectorStoreService = vectorStoreService;
        this.currentProfile = currentProfile;
        this.clock = clock;
    }

    @Override
    public void remember(String source, String key, String text, LocalDate firstDay, LocalDate lastDay, List<String> people) {
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store == null || text == null || text.isBlank()) {
            return;
        }
        store.store(record(source, key, new Entry(text, firstDay, lastDay, people)));
        log.debug("Remembered a {} record", source);
    }

    @Override
    public void forget(String source, List<String> keys) {
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store == null) {
            return;
        }
        keys.forEach(key -> store.delete(documentId(source, key)));
        log.debug("Forgot {} {} record(s)", keys.size(), source);
    }

    @Override
    public boolean claimCatchUp(String source, int version) {
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store == null) {
            return false;
        }
        String claim = claimKey(source, version);
        Instant now = clock.instant();
        Instant earlier = claims.get(claim);
        if (earlier != null && earlier.plus(CLAIM_TIMEOUT).isAfter(now)) {
            return false;
        }
        if (!store.searchByTypeAndMetadata(MemoryDocument.MemoryType.MEMORY_MARKER, FIELD_CAUGHT_UP,
                caughtUp(source, version), markerText(source, version), 1).isEmpty()) {
            return false;
        }
        // Only one of two racing checks wins the claim.
        return earlier == null ? claims.putIfAbsent(claim, now) == null : claims.replace(claim, earlier, now);
    }

    @Override
    public void catchUpDated(String source, int version, Map<String, Entry> records) {
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store == null) {
            return;
        }
        String claim = claimKey(source, version);
        try {
            List<MemoryDocument> batch = new ArrayList<>(CATCH_UP_BATCH);
            for (Map.Entry<String, Entry> entry : records.entrySet()) {
                if (entry.getValue() == null || entry.getValue().text() == null || entry.getValue().text().isBlank()) {
                    continue;
                }
                batch.add(record(source, entry.getKey(), entry.getValue()));
                if (batch.size() == CATCH_UP_BATCH) {
                    store.storeAll(batch);
                    batch = new ArrayList<>(CATCH_UP_BATCH);
                }
            }
            store.storeAll(batch);
            store.store(MemoryDocument.builder()
                    .id(markerId(source, version))
                    .type(MemoryDocument.MemoryType.MEMORY_MARKER)
                    .source(source)
                    .metadata(FIELD_CAUGHT_UP, caughtUp(source, version))
                    .text(markerText(source, version))
                    .build());
            log.info("Caught up {} {} record(s) into memory", records.size(), source);
        } finally {
            claims.remove(claim);
        }
    }

    @Override
    public void forgetEverything() {
        String claimsOfProfile = MemoryOwner.of(currentProfile) + "\u0000";
        claims.keySet().removeIf(claim -> claim.startsWith(claimsOfProfile));
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store != null) {
            store.deleteAll();
        }
    }

    private MemoryDocument record(String source, String key, Entry entry) {
        MemoryDocument.Builder record = MemoryDocument.builder()
                .id(documentId(source, key))
                .type(MemoryDocument.MemoryType.APP_RECORD)
                .source(source)
                .text(entry.text());
        LocalDate first = entry.firstDay() != null ? entry.firstDay() : entry.lastDay();
        LocalDate last = entry.lastDay() != null ? entry.lastDay() : entry.firstDay();
        if (first != null) {
            if (last.isBefore(first)) {
                last = first;
            }
            record.metadata(MemoryDocument.FIELD_FIRST_DAY, first.toEpochDay())
                    .metadata(MemoryDocument.FIELD_LAST_DAY, last.toEpochDay());
        }
        List<String> people = PeopleWords.of(entry.people());
        if (!people.isEmpty()) {
            record.metadata(MemoryDocument.FIELD_PEOPLE, people);
        }
        return record.build();
    }

    /** Throws when no profile is acting (CurrentProfile's rule), so nothing is kept for nobody. */
    private String documentId(String source, String key) {
        return nameUuid("app-record", source, key);
    }

    private String markerId(String source, int version) {
        return nameUuid("app-catch-up", source, Integer.toString(version));
    }

    private String claimKey(String source, int version) {
        return MemoryOwner.of(currentProfile) + "\u0000" + caughtUp(source, version);
    }

    private String nameUuid(String kind, String source, String key) {
        String name = kind + "\u0000" + MemoryOwner.of(currentProfile) + "\u0000" + source + "\u0000" + key;
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String caughtUp(String source, int version) {
        return source + "@" + version;
    }

    /** The marker's text, also what it is searched by: the same words, so it always matches itself. */
    private static String markerText(String source, int version) {
        return "PIM memory has the " + source + " records, version " + version + ".";
    }
}
