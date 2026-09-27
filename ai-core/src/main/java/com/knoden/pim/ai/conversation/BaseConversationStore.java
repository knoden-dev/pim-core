package com.knoden.pim.ai.conversation;

import com.knoden.pim.profile.CurrentProfile;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enhanced base implementation with thread-safe list operations and
 * automatic message windowing.
 */
@Slf4j
public abstract class BaseConversationStore implements ConversationStore {

    // Keyed by profile AND conversation id (see ScopedConversationId): upstream keyed by the
    // client-chosen id alone, so another profile reusing that id read and changed the conversation.
    protected final ConcurrentHashMap<ScopedConversationId, List<Message>> conversations = new ConcurrentHashMap<>();
    protected final ConcurrentHashMap<ScopedConversationId, ConversationContext> contexts = new ConcurrentHashMap<>();

    private final CurrentProfile currentProfile;

    protected BaseConversationStore(CurrentProfile currentProfile) {
        this.currentProfile = currentProfile;
    }

    /** Fails closed: with no authenticated profile, {@link CurrentProfile#profileId()} throws. */
    private ScopedConversationId key(UUID conversationId) {
        return new ScopedConversationId(currentProfile.profileId(), conversationId);
    }

    @Override
    public void save(UUID conversationId, Message message) {
        conversations.compute(key(conversationId), (id, messages) -> {
            List<Message> list = (messages == null) ? Collections.synchronizedList(new ArrayList<>()) : messages;
            list.add(message);
            applyWindowing(conversationId, list);
            return list;
        });
        touchContext(conversationId);
        log.debug("Saved message to conversation {}", conversationId);
    }

    @Override
    public void saveAll(UUID conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) return;
        conversations.compute(key(conversationId), (id, existingList) -> {
            List<Message> list = (existingList == null) ? Collections.synchronizedList(new ArrayList<>()) : existingList;
            list.addAll(messages);
            applyWindowing(conversationId, list);
            return list;
        });
        touchContext(conversationId);
    }

    private void applyWindowing(UUID conversationId, List<Message> messages) {
        getContext(conversationId).ifPresent(ctx -> {
            Integer max = ctx.getMaxMessages();
            if (max != null && messages.size() > max) {
                int toRemove = messages.size() - max;
                for (int i = 0; i < toRemove; i++) {
                    messages.remove(0);
                }
            }
        });
    }

    @Override
    public List<Message> get(UUID conversationId) {
        List<Message> messages = conversations.get(key(conversationId));
        if (messages == null) return List.of();
        synchronized (messages) {
            return new ArrayList<>(messages);
        }
    }

    @Override
    public List<Message> get(UUID conversationId, int limit) {
        List<Message> messages = conversations.get(key(conversationId));
        if (messages == null || messages.isEmpty()) return List.of();

        synchronized (messages) {
            int size = messages.size();
            int fromIndex = Math.max(0, size - limit);
            return new ArrayList<>(messages.subList(fromIndex, size));
        }
    }

    @Override
    public Optional<ConversationContext> getContext(UUID conversationId) {
        return Optional.ofNullable(contexts.get(key(conversationId)));
    }

    @Override
    public void saveContext(ConversationContext context) {
        if (context == null || context.getConversationId() == null) {
            throw new IllegalArgumentException("Context and conversationId must not be null");
        }
        contexts.put(key(context.getConversationId()), context);
    }

    @Override
    public void clear(UUID conversationId) {
        List<Message> messages = conversations.get(key(conversationId));
        if (messages != null) {
            messages.clear();
        }
    }

    @Override
    public void delete(UUID conversationId) {
        conversations.remove(key(conversationId));
        contexts.remove(key(conversationId));
    }

    @Override
    public boolean exists(UUID conversationId) {
        return contexts.containsKey(key(conversationId));
    }

    @Override
    public int getMessageCount(UUID conversationId) {
        List<Message> messages = conversations.get(key(conversationId));
        return messages != null ? messages.size() : 0;
    }

    @Override
    public List<UUID> listConversationsByUser(String userId) {
        String profileId = currentProfile.profileId();
        return contexts.entrySet().stream()
                .filter(entry -> entry.getKey().profileId().equals(profileId))
                .map(java.util.Map.Entry::getValue)
                .filter(ctx -> userId.equals(ctx.getUserId()))
                .map(ConversationContext::getConversationId)
                .toList();
    }

    protected void touchContext(UUID conversationId) {
        contexts.computeIfAbsent(key(conversationId), scoped ->
                ConversationContext.builder().conversationId(scoped.conversationId()).build()
        ).touch();
    }
}