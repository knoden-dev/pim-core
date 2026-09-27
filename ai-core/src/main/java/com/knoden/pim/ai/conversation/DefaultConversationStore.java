package com.knoden.pim.ai.conversation;

import com.knoden.pim.profile.CurrentProfile;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Default implementation of {@link ConversationStore}.
 *
 * <p>Provides pure in-memory conversation storage with no persistence.
 * All conversations are lost when the application shuts down. Suitable
 * for development, testing, and scenarios where conversation history
 * is not required to survive restarts.
 *
 * <h2>Characteristics</h2>
 * <ul>
 *   <li>Thread-safe via {@link BaseConversationStore}'s {@code ConcurrentHashMap}</li>
 *   <li>No file I/O or database dependencies</li>
 *   <li>Fast access — all operations are O(1) or O(n) in memory</li>
 *   <li>Zero configuration required</li>
 * </ul>
 *
 * <h2>When to use</h2>
 * <ul>
 *   <li>Development and testing environments</li>
 *   <li>Stateless chat applications where history is not needed</li>
 *   <li>Proof-of-concept implementations</li>
 * </ul>
 *
 * <h2>Upgrading to persistent storage</h2>
 * <p>Replace this bean with a file-backed or database-backed implementation
 * by extending {@link BaseConversationStore} and overriding persistence methods.
 * All consuming code remains unchanged.
 *
 * @see BaseConversationStore
 */
@Slf4j
@Service
@Primary
public class DefaultConversationStore extends BaseConversationStore {

    public DefaultConversationStore(CurrentProfile currentProfile) {
        super(currentProfile);
        log.info("DefaultConversationStore initialized (in-memory, no persistence)");
    }

    // Don't override get() - use the BaseConversationStore implementation
    // which actually returns the stored messages from the ConcurrentHashMap
}
