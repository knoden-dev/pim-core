package com.knoden.pim.ai;

import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.AiMessage;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.events.messages.UiMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * The only messaging gateway for the AI module: listens for AiMessage events, enforces the
 * activation rule, and routes to the Worker ({@link AiService}).
 * <p>
 * Headless-edition subset of upstream PIM's class (see UPSTREAM.md): the conversation handlers
 * only. The per-app bridges (Mail, IM, Calendar, Contacts, Finance, Task, Worklog, Author, Plan,
 * Project, Obra, Facilitator, RSS, Diary, Journal, Notes) and the PimModule/ContextHandler UI
 * registration belong to later editions, which contribute them as their own Messengers.
 */
@Slf4j
@Service("ai")
public class DefaultAiEventService extends BaseEventService {

    private static final String RETRY_REPLY = "Sorry, I ran into a problem with that — could you try again?";

    private final AiService aiService;
    private final ConversationSkillGate conversationSkillGate;

    public DefaultAiEventService(ApplicationEventPublisher publisher,
                                 Environment env,
                                 AiService aiService,
                                 ConversationSkillGate conversationSkillGate) {
        super(publisher, env);
        this.aiService = aiService;
        this.conversationSkillGate = conversationSkillGate;
        conversationSkillGate.configureDefaultPersona(env.getProperty("pim.ai.conversation.persona"));
    }

    @EventListener
    public void onAiMessageSubmit(AiMessage.Submit message) {
        if (!isActive()) return;

        log.debug("[Messenger] Intercepted AiMessage.Submit for conversation: {}", message.conversationId());
        narrate("ai", "Thinking...");
        try {
            // A standalone "/persona <name>" command is handled locally with no model round-trip
            // (see ConversationSkillGate#trySetPersona); every other turn goes to orchestration.
            Optional<String> personaConfirmation =
                    conversationSkillGate.trySetPersona(message.conversationId(), message.input());
            String aiResult = personaConfirmation
                    .orElseGet(() -> aiService.processQuery(message.conversationId(), message.input(), message.context()));

            send(new UiMessage.Response(message.conversationId(), aiResult, true));
        } catch (Exception e) {
            log.error("[Messenger] Processing disruption on query execution: {}", e.getMessage(), e);
            send(new UiMessage.Response(message.conversationId(), RETRY_REPLY, true));
        }
    }

    @EventListener
    public void onAiMessageClear(AiMessage.Clear message) {
        if (!isActive()) return;
        try {
            aiService.clearSession(message.conversationId());
            conversationSkillGate.clear(message.conversationId());
            log.debug("[Messenger] Cleared session: {}", message.conversationId());
        } catch (Exception e) {
            log.error("[Messenger] Failed to clear session {}: {}", message.conversationId(), e.getMessage(), e);
        }
    }

    @EventListener
    public void onAiMessageClose(AiMessage.Close message) {
        if (!isActive()) return;
        try {
            aiService.closeSession(message.conversationId());
            conversationSkillGate.clear(message.conversationId());
            log.debug("[Messenger] Closed session: {}", message.conversationId());
        } catch (Exception e) {
            log.error("[Messenger] Failed to close session {}: {}", message.conversationId(), e.getMessage(), e);
        }
    }

    @EventListener
    public void onAiMessageSave(AiMessage.Save message) {
        if (!isActive()) return;
        log.info("[Messenger] Save signal received for conversation: {}", message.conversationId());
        narrate("ai", "Remembering this conversation...");
        try {
            // Tier 3: commit to the vector store for semantic retrieval.
            aiService.persistMemoryProfile(message.conversationId());

            // Tier 2: commit to the relational database through the storage module.
            String messagesJson = aiService.extractConversationHistory(message.conversationId());
            send(new StorageMessage.AiConversationSaveCommand(message.conversationId(), "ai_chat", messagesJson));

            log.info("[Messenger] Save dispatch complete for conversation: {}", message.conversationId());
        } catch (Exception e) {
            log.error("[Messenger] Failed to persist conversation {}: {}", message.conversationId(), e.getMessage(), e);
        }
    }

    @EventListener
    public void onAiMessageSummarize(AiMessage.Summarize message) {
        if (!isActive()) return;
        narrate("ai", "Putting together a summary...");
        try {
            String summaryText = aiService.generateSummary(message.conversationId());
            send(new UiMessage.Response(message.conversationId(), summaryText, true));
        } catch (Exception e) {
            log.error("[Messenger] Summary compilation failure for {}: {}", message.conversationId(), e.getMessage(), e);
            send(new UiMessage.Response(message.conversationId(),
                    "Sorry, I couldn't put together a summary just now — could you try again?", true));
        }
    }

    @EventListener
    public void onHistoryExtractionResponse(AiMessage.ExtractResponse message) {
        if (!isActive()) return;
        try {
            log.debug("[Messenger] Received re-hydration data payload from system archives.");
            aiService.rehydrateSessionHistory(message.conversationId(), message.matchingHistoryText());
        } catch (Exception e) {
            log.error("[Messenger] Failed to rehydrate session {}: {}", message.conversationId(), e.getMessage(), e);
        }
    }
}
