package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * The single {@link VectorStoreService} implementation. Wraps the {@code pimVectorStore} bean
 * the configured backend declares (by default {@link PgVectorStore}), which persists on every write, so
 * {@link #save()} and {@link #load()} are no-ops here, per the contract {@link VectorStoreService}
 * documents for externally-backed stores.
 */
@Service
public class DefaultVectorStoreService extends BaseVectorStoreService {

    private final VectorStore vectorStore;

    public DefaultVectorStoreService(@Qualifier("pimVectorStore") VectorStore vectorStore, CurrentProfile currentProfile) {
        super(currentProfile);
        this.vectorStore = vectorStore;
    }

    // ── VectorStoreService ─────────────────────────────────────────────────────

    @Override
    public VectorStore getVectorStore() {
        return vectorStore;
    }

    @Override
    public void save() {
        // no-op: PgVectorStore persists on every write
    }

    @Override
    public void load() {
        // no-op: PgVectorStore persists on every write
    }
}
