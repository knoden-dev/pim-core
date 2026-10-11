package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Stores app records through {@link VectorStoreService}, which scopes every document to the acting
 * profile. The document id is a name-based UUID of profile, source and key: remembering a record
 * again replaces it (both vector stores upsert by id), and a profile can only ever name, and so
 * forget, its own documents. Without a vector store (an edition that has none) both are no-ops.
 * Never logs a record's text or key: they are the user's content.
 */
@Slf4j
public abstract class BaseAppMemoryService implements AppMemoryService {

    private final ObjectProvider<VectorStoreService> vectorStoreService;
    private final CurrentProfile currentProfile;

    protected BaseAppMemoryService(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile) {
        this.vectorStoreService = vectorStoreService;
        this.currentProfile = currentProfile;
    }

    @Override
    public void remember(String source, String key, String text) {
        VectorStoreService store = vectorStoreService.getIfAvailable();
        if (store == null || text == null || text.isBlank()) {
            return;
        }
        store.store(MemoryDocument.builder()
                .id(documentId(source, key))
                .type(MemoryDocument.MemoryType.APP_RECORD)
                .source(source)
                .text(text)
                .build());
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

    /** Throws when no profile is acting (CurrentProfile's rule), so nothing is kept for nobody. */
    private String documentId(String source, String key) {
        String name = "app-record\u0000" + currentProfile.profileId() + "\u0000" + source + "\u0000" + key;
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
