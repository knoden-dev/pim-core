package com.knoden.pim.storage.database.repository;

import com.knoden.pim.storage.database.entity.ConversationRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<ConversationRecord, UUID> {

    /** The current profile's stored copy of a conversation in one context (rows are tenant-scoped);
     * the oldest, should an earlier version have stored it more than once. */
    Optional<ConversationRecord> findFirstByConversationIdAndContextOrderByCreatedAtAsc(UUID conversationId,
                                                                                        String context);
}
