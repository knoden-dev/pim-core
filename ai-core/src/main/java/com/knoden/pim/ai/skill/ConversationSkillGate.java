package com.knoden.pim.ai.skill;

import com.knoden.pim.ai.conversation.ScopedConversationId;
import com.knoden.pim.profile.CurrentProfile;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracks the per-conversation {@code /persona} override for plain AI-mode chat
 * (AiMessage.Submit) — three-tier precedence, same shape as journal's Plan/Worklog style
 * config: a per-conversation {@code /persona} command (highest precedence), an
 * operator-configured default from {@code pim.ai.conversation.persona} (see
 * {@link #configureDefaultPersona}), and no persona styling at all as the ultimate fallback.
 * Consumed by {@link com.knoden.pim.ai.orchestration.DefaultAiOrchestrationService}'s
 * context-less system prompt.
 */
@Service
public class ConversationSkillGate {

    private static final Pattern PERSONA_COMMAND = Pattern.compile("^/persona(?:\\s+(.*))?$", Pattern.CASE_INSENSITIVE);

    static final String PERSONA_USAGE =
            "Say who I should be after /persona, for example: /persona a patient teacher";

    // Keyed by profile AND conversation id, like the conversation store: a client-chosen id alone
    // would let one profile set or clear another profile's persona.
    private final Map<ScopedConversationId, String> personaByConversation = new ConcurrentHashMap<>();

    private final CurrentProfile currentProfile;

    // Configured once by DefaultAiEventService's constructor from pim.ai.conversation.persona
    // (see application.yml); null means "unset, no persona styling by default".
    // volatile: written once during bean construction, read from event-listener threads after.
    private volatile String defaultPersona;

    public ConversationSkillGate(CurrentProfile currentProfile) {
        this.currentProfile = currentProfile;
    }

    private ScopedConversationId key(UUID conversationId) {
        return new ScopedConversationId(currentProfile.profileId(), conversationId);
    }

    /** Configures the fallback persona used when no {@code /persona} command has been issued for a conversation. */
    public void configureDefaultPersona(String defaultPersona) {
        this.defaultPersona = defaultPersona;
    }

    /**
     * If {@code input} is a {@code /persona <name>} command (e.g. "/persona a gardener"), stores
     * it for this conversation and returns a local confirmation — no AI round-trip. A bare
     * {@code /persona} gets the usage instead of going to the model as text. Returns empty for a
     * normal conversational turn.
     */
    public Optional<String> trySetPersona(UUID conversationId, String input) {
        Matcher matcher = PERSONA_COMMAND.matcher(input.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String persona = matcher.group(1) == null ? "" : matcher.group(1).trim();
        if (persona.isEmpty()) {
            return Optional.of(PERSONA_USAGE);
        }
        personaByConversation.put(key(conversationId), persona);
        return Optional.of("Persona set to \"" + persona + "\" for this conversation.");
    }

    /**
     * Per-conversation {@code /persona} override, else the configured default
     * (pim.ai.conversation.persona), else empty — no persona styling applied.
     */
    public Optional<String> resolvePersona(UUID conversationId) {
        return Optional.ofNullable(personaByConversation.getOrDefault(key(conversationId), defaultPersona));
    }

    public void clear(UUID conversationId) {
        personaByConversation.remove(key(conversationId));
    }
}
