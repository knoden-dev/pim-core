package com.knoden.pim.events.data;

import java.time.LocalDateTime;

/**
 * One turn of a conversation passed to an AISL skill as history. Same shape as upstream PIM's
 * {@code DiaryMessage}, which the core can't use because it lives with the Diary app (see
 * UPSTREAM.md).
 */
public record ConversationTurn(Role role, String content, LocalDateTime timestamp) {
    public enum Role { USER, AI, SYSTEM }

    public ConversationTurn(Role role, String content) {
        this(role, content, LocalDateTime.now());
    }
}
