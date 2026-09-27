// ChatArchive.java
package com.knoden.pim.events.data;

import lombok.Data;

import java.time.Instant;
import java.util.UUID;

@Data
public class AiChatEventData {

    public enum Role { USER, AI }
    public enum FeedbackType { HELPFUL, INCORRECT, NEUTRAL, PENDING }

    protected UUID id; // Changed from String to UUID type

    protected Instant timestamp;

    protected Role role;

    protected String content;

    protected UUID conversationId; // Use UUID for consistency

    protected UUID parentMessageId;

    protected String modelVersion;

    protected FeedbackType feedback;

    protected String error;

    protected boolean usedForTraining = false;

    protected Long version; // Optimistic locking (H2 handles this)
}
