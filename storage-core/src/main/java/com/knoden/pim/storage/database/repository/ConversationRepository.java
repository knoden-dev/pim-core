package com.knoden.pim.storage.database.repository;

import com.knoden.pim.storage.database.entity.ConversationRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<ConversationRecord, UUID> {
}
