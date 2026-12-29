package com.knoden.pim.ai;

import com.knoden.pim.ai.skill.AislSkillAdapter;
import com.knoden.pim.ai.skill.AskForms;
import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.ai.skill.SkillOutputException;
import com.knoden.pim.ai.vector.AppMemoryService;
import com.knoden.pim.ai.vector.SavedMemoryRecall;
import com.knoden.pim.ai.vector.SpaceMemoryScope;
import com.knoden.pim.events.data.ConversationResponse;
import com.knoden.pim.events.data.FormRequest;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.AiMessage;
import com.knoden.pim.events.data.ConversationTurn;
import com.knoden.pim.events.messages.MemoryMessage;
import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.events.messages.SkillMessage;
import com.knoden.pim.events.messages.SpaceMessage;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.events.messages.UiMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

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

    /** The storage context of an assistant conversation. */
    static final String AI_CHAT_CONTEXT = "ai_chat";
    private static final String REMEMBERED = "Remembered.";
    private static final String LEARNS = " I'll learn from this conversation to help you better.";
    /** After the first saved conversation, how many more until the person is told again that it is learned from. */
    private static final int REMIND_EVERY = 10;
    private static final String COULD_NOT_REMEMBER = "I couldn't remember this conversation. ";
    private static final String TRY_AGAIN = "Sorry, something went wrong — could you try saving again?";
    private static final String RETRY_REPLY = "Sorry, I ran into a problem with that — could you try again?";
    /** Said when the model server can't be reached at all; an edition can name its own engine. */
    private static final String DEFAULT_UNREACHABLE_REPLY =
            "I can't reach the AI engine right now, so I can't answer. Please check that it's running, then try again.";

    /** Said when the model server answers but hasn't got the model; an edition can say how to get it. */
    private static final String DEFAULT_MODEL_MISSING_REPLY =
            "The AI model isn't available yet, so I can't answer. Please check that it has been downloaded, then try again.";
    private static final Pattern MODEL_MISSING = Pattern.compile("\\bmodel\\b.{1,200}? not found", Pattern.CASE_INSENSITIVE);

    private final AiService aiService;
    private final ConversationSkillGate conversationSkillGate;
    private final AislSkillAdapter aislSkillAdapter;
    private final AppMemoryService appMemoryService;
    private final SavedMemoryRecall savedMemoryRecall;
    private final SpaceMemoryScope spaceMemory;
    private final String unreachableReply;
    private final String modelMissingReply;

    public DefaultAiEventService(ApplicationEventPublisher publisher,
                                 Environment env,
                                 AiService aiService,
                                 ConversationSkillGate conversationSkillGate,
                                 AislSkillAdapter aislSkillAdapter,
                                 AppMemoryService appMemoryService,
                                 SavedMemoryRecall savedMemoryRecall,
                                 SpaceMemoryScope spaceMemory) {
        super(publisher, env);
        this.aiService = aiService;
        this.conversationSkillGate = conversationSkillGate;
        this.aislSkillAdapter = aislSkillAdapter;
        this.appMemoryService = appMemoryService;
        this.savedMemoryRecall = savedMemoryRecall;
        this.spaceMemory = spaceMemory;
        conversationSkillGate.configureDefaultPersona(env.getProperty("pim.ai.conversation.persona"));
        this.unreachableReply = unreachableReply(env);
        String configuredMissing = env.getProperty("pim.ai.model-missing-reply");
        this.modelMissingReply = configuredMissing == null || configuredMissing.isBlank()
                ? DEFAULT_MODEL_MISSING_REPLY : configuredMissing;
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
            if (personaConfirmation.isEmpty()) {
                aiService.takeUnanswered(message.conversationId())
                        .ifPresent(question -> send(new AiMessage.Unanswered(message.conversationId(), question)));
            }
        } catch (Exception e) {
            logFailure("Processing disruption on query execution for " + message.conversationId(), e);
            send(new UiMessage.Response(message.conversationId(), replyFor(e, RETRY_REPLY), true));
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
            if (!aiService.hasSomethingToRemember(message.conversationId())) {
                narrate("ai", "There's nothing to remember yet: this conversation has no answered question.");
                return;
            }

            // Tier 2: the storage module writes the relational copy; ConversationMemoryObserver commits
            // tier 3 (the vector store, for semantic retrieval) in that same transaction.
            String messagesJson = aiService.extractConversationHistory(message.conversationId());
            send(new StorageMessage.AiConversationSaveCommand(message.conversationId(), AI_CHAT_CONTEXT, messagesJson));

            log.info("[Messenger] Save dispatch complete for conversation: {}", message.conversationId());
        } catch (Exception e) {
            logFailure("Failed to persist conversation " + message.conversationId(), e);
            // Without this the user sees only "Remembering..." and believes it was saved.
            narrate("ai", COULD_NOT_REMEMBER + replyFor(e, TRY_AGAIN));
        }
    }

    /** The storage module's follow-up: "Remembered." only once the conversation is committed - and
     * only for the AI chat's own saves, never an app's (Worklog archives its reviews the same way). */
    @EventListener
    public void onAiConversationSaved(StorageMessage.AiConversationSaved saved) {
        if (!isActive() || !AI_CHAT_CONTEXT.equals(saved.context())) return;
        narrate("ai", REMEMBERED + (remind(saved.nowSaved()) ? LEARNS : ""));
    }

    /** Saving is how a person says what matters, so they should know that it teaches the assistant, without
     * hearing it every time: at the first saved conversation and every tenth after. */
    private boolean remind(long nowSaved) {
        return nowSaved % REMIND_EVERY == 1 && aiService.learnsFromSaved();
    }

    @EventListener
    public void onAiConversationSaveFailed(StorageMessage.AiConversationSaveFailed failed) {
        if (!isActive() || !AI_CHAT_CONTEXT.equals(failed.context())) return;
        narrate("ai", COULD_NOT_REMEMBER + (failed.reason() != null ? failed.reason() : TRY_AGAIN));
    }

    /** What to say when the model server can't be reached: the edition's {@code pim.ai.unreachable-reply}, or ours. */
    static String unreachableReply(Environment env) {
        String configured = env.getProperty("pim.ai.unreachable-reply");
        return configured == null || configured.isBlank() ? DEFAULT_UNREACHABLE_REPLY : configured;
    }

    /** An app's record for the assistant to recall in conversation (see {@link MemoryMessage}).
     * Silent: the app has already told the user what it saved. */
    @EventListener
    public void onRemember(MemoryMessage.Remember message) {
        if (!isActive()) return;
        remember(message);
    }

    private void remember(MemoryMessage.Remember message) {
        try {
            appMemoryService.remember(message.source(), message.key(), message.text(), message.firstDay(), message.lastDay(),
                    message.people());
        } catch (Exception e) {
            // Not the message: it would name the record. The app's own copy is unaffected.
            log.warn("[Messenger] Couldn't remember a {} record ({})", message.source(), e.getClass().getSimpleName());
        }
    }

    @EventListener
    public void onForget(MemoryMessage.Forget message) {
        if (!isActive()) return;
        forget(message);
    }

    private void forget(MemoryMessage.Forget message) {
        try {
            appMemoryService.forget(message.source(), message.keys());
        } catch (Exception e) {
            log.error("[Messenger] Couldn't forget {} {} record(s) ({})",
                    message.keys().size(), message.source(), e.getClass().getSimpleName());
        }
    }

    /** The AI's part of deleting an account: everything in the person's memory goes. */
    @EventListener
    public void onErase(ProfileMessage.Erase erase) {
        if (!isActive()) return;
        String failure = null;
        try {
            ProfileContext.runAs(erase.profileId(), appMemoryService::forgetEverything);
        } catch (Exception e) {
            log.error("[Messenger] Couldn't erase the memory of profile {}", erase.profileId(), e);
            failure = e.getClass().getSimpleName();
        }
        send(new ProfileMessage.Erased(erase.correlationId(), erase.profileId(), ProfileMessage.Erased.MEMORY, failure));
    }

    /** An app the person just opened asks whether their memory has its records yet (see
     * {@link MemoryMessage}); answered only when it hasn't, so the app sends them once. */
    @EventListener
    public void onCatchUpCheck(MemoryMessage.CatchUpCheck check) {
        if (!isActive()) return;
        if (catchUpWanted(check)) {
            send(new MemoryMessage.CatchUpWanted(check.source(), check.version()));
        }
    }

    private boolean catchUpWanted(MemoryMessage.CatchUpCheck check) {
        try {
            return appMemoryService.claimCatchUp(check.source(), check.version());
        } catch (Exception e) {
            log.warn("[Messenger] Couldn't check the {} records in memory ({})", check.source(), e.getClass().getSimpleName());
            return false;
        }
    }

    /** Every record an app has for the person, remembered once; silent, like {@link #onRemember}. */
    @EventListener
    public void onCatchUp(MemoryMessage.CatchUp catchUp) {
        if (!isActive()) return;
        catchUp(catchUp);
    }

    private void catchUp(MemoryMessage.CatchUp catchUp) {
        Map<String, AppMemoryService.Entry> records = new LinkedHashMap<>();
        catchUp.records().forEach(record -> records.put(record.key(),
                new AppMemoryService.Entry(record.text(), record.firstDay(), record.lastDay(), record.people())));
        try {
            appMemoryService.catchUpDated(catchUp.source(), catchUp.version(), records);
        } catch (Exception e) {
            // Left unmarked: the next time the person opens the app, it is asked again.
            log.warn("[Messenger] Couldn't catch up the {} records in memory ({})", catchUp.source(), e.getClass().getSimpleName());
        }
    }

    /**
     * A memory message for a shared space (see {@link MemoryMessage.InSpace}): handled exactly as the
     * person's own would be, but as the space, so the record is kept and recalled only there. Dropped
     * when the person may not enter the space now; never falls back to their own memory.
     */
    @EventListener
    public void onMemoryInSpace(MemoryMessage.InSpace inSpace) {
        if (!isActive()) return;
        try {
            spaceMemory.runAs(inSpace.spaceId(), () -> {
                switch (inSpace.message()) {
                    case MemoryMessage.Remember remember -> remember(remember);
                    case MemoryMessage.Forget forget -> forget(forget);
                    case MemoryMessage.CatchUp catchUp -> catchUp(catchUp);
                    case MemoryMessage.CatchUpCheck check -> {
                        if (catchUpWanted(check)) {
                            send(new MemoryMessage.InSpace(inSpace.spaceId(),
                                    new MemoryMessage.CatchUpWanted(check.source(), check.version())));
                        }
                    }
                    default -> {
                        // CatchUpWanted is the AI module's own answer; nothing to do with it here.
                    }
                }
            });
            // A write still under way when the space was deleted (embedding takes a while) can reach
            // the store after the deletion's forget ran: now that it is down, forget again.
            boolean wrote = inSpace.message() instanceof MemoryMessage.Remember
                    || inSpace.message() instanceof MemoryMessage.CatchUp;
            if (wrote && spaceMemory.isGone(inSpace.spaceId())) {
                forgetDeletedSpace(inSpace.spaceId());
            }
        } catch (SpaceMemoryScope.SpaceMemoryRefused e) {
            log.warn("[Messenger] Dropped a memory message for a space: {}", e.getMessage());
        }
    }

    /** A deleted space's memory goes with it. */
    @EventListener
    public void onSpaceDeleted(SpaceMessage.Deleted deleted) {
        if (!isActive()) return;
        forgetDeletedSpace(deleted.spaceId());
    }

    private void forgetDeletedSpace(UUID spaceId) {
        try {
            spaceMemory.runAsDeleted(spaceId, appMemoryService::forgetEverything);
            log.info("[Messenger] Forgot the memory of deleted space {}", spaceId);
        } catch (RuntimeException e) {
            // Left behind under a tenant nobody can enter any more: unreachable, not exposed.
            log.error("[Messenger] Couldn't forget the memory of deleted space {} ({})", spaceId,
                    e.getClass().getSimpleName());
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
            logFailure("Summary compilation failure for " + message.conversationId(), e);
            send(new UiMessage.Response(message.conversationId(),
                    replyFor(e, "Sorry, I couldn't put together a summary just now — could you try again?"), true));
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

    /** The follow-up questions a reply has: a model may leave the list or an entry out (null). */
    static List<String> present(List<String> followUps) {
        return followUps == null ? List.of() : followUps.stream().filter(java.util.Objects::nonNull).toList();
    }

    /**
     * Runs an app's skill (see {@link SkillMessage.Invoke}) and always answers with one
     * {@link SkillMessage.Reply}, even on failure, so the app waiting on it never times out.
     * Ported from upstream PIM's Diary-only onRefineConversationRequest, generalised to any skill.
     */
    @EventListener
    public void onSkillInvoke(SkillMessage.Invoke request) {
        if (!isActive()) return;
        runSkill(request);
    }

    /**
     * An app's skill for work in a shared space (see {@link SkillMessage.InvokeInSpace}): run as the
     * space, so its {@code saved} memories are the space's only, never the person's own. Refused with a
     * reply when the person may not enter the space now.
     */
    @EventListener
    public void onSkillInvokeInSpace(SkillMessage.InvokeInSpace inSpace) {
        if (!isActive()) return;
        SkillMessage.Invoke request = inSpace.invoke();
        try {
            spaceMemory.runAs(inSpace.spaceId(), () -> runSkill(request));
        } catch (SpaceMemoryScope.SpaceMemoryRefused e) {
            log.warn("[Messenger] Refused skill '{}' in a space: {}", request.skill(), e.getMessage());
            send(new SkillMessage.Reply(request.conversationId(), request.skill(),
                    "You're not on that space, so I can't work on it.", List.of(), false));
        }
    }

    private void runSkill(SkillMessage.Invoke request) {
        Map<String, String> params = withSaved(request);
        try {
            AislSkillAdapter.SkillOutput output = aislSkillAdapter.invokeWithJson(request.skill(), request.conversationHistory(), params);
            ConversationResponse response = output.response();
            FormRequest form = AskForms.from(response.form());
            // Models repeat a form's questions as follow-ups; the form already asks them.
            List<String> followUps = form == null ? present(response.followUpQuestions()) : List.of();
            send(new SkillMessage.Reply(request.conversationId(), request.skill(), response.editedMarkdown(),
                    followUps, response.skillFinished(), output.json(), form));
        } catch (SkillOutputException e) {
            // The model answered in prose instead of the JSON envelope - common with small local
            // models when a clarifying question is called for. That prose is usually a good answer.
            log.warn("[Messenger] Skill '{}' fell back to raw model text for {}", request.skill(), request.conversationId());
            send(new SkillMessage.Reply(request.conversationId(), request.skill(),
                    e.isDisplayableProse() ? e.rawText()
                            : "I had trouble putting that into a structured response — could you rephrase, or add a bit more detail?",
                    List.of(), false));
        } catch (RuntimeException e) {
            logFailure("Skill '" + request.skill() + "' failed for " + request.conversationId(), e);
            send(new SkillMessage.Reply(request.conversationId(), request.skill(),
                    replyFor(e, "I encountered an error processing that. Could you please try again?"), List.of(), false));
        }
    }

    /**
     * The request's params, plus, for a skill that declares {@link SavedMemoryRecall#SKILL_PARAM}
     * and wasn't given it, what the user saved in PIM that comes closest to their last line: how an
     * app's skill knows who "my dentist" or "Ana" is. Left to the skill's own default when nothing
     * matches or the search fails (the model server down, say), so the skill still runs.
     */
    private Map<String, String> withSaved(SkillMessage.Invoke request) {
        Map<String, String> params = request.params() == null ? Map.of() : request.params();
        if (params.containsKey(SavedMemoryRecall.SKILL_PARAM)
                || !aislSkillAdapter.declaresParam(request.skill(), SavedMemoryRecall.SKILL_PARAM)) {
            return params;
        }
        String lastLine = lastUserLine(request.conversationHistory());
        try {
            String saved = savedMemoryRecall.closestTo(lastLine);
            if (saved.isBlank()) {
                return params;
            }
            Map<String, String> withSaved = new HashMap<>(params);
            withSaved.put(SavedMemoryRecall.SKILL_PARAM, saved);
            return withSaved;
        } catch (RuntimeException e) {
            log.warn("[Messenger] Skill '{}' runs without saved memories ({})", request.skill(), e.getClass().getSimpleName());
            return params;
        }
    }

    private static String lastUserLine(List<ConversationTurn> history) {
        if (history == null) {
            return null;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).role() == ConversationTurn.Role.USER) {
                return history.get(i).content();
            }
        }
        return null;
    }

    /**
     * The unreachable reply when the failure is a connection to the model server that couldn't be
     * made (refused, unknown host, no route), the model-missing reply when the server hasn't got
     * the model, otherwise the given one. Nothing of the exception reaches the user.
     */
    private String replyFor(Throwable failure, String otherwise) {
        return userServiceProblem(failure).orElse(isUnreachable(failure) ? unreachableReply
                : isModelMissing(failure) ? modelMissingReply : otherwise);
    }

    /** What to tell someone whose own AI service refused them: written for them, safe to show. */
    static Optional<String> userServiceProblem(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof UserAiServiceProblem problem) {
                return Optional.of(problem.getMessage());
            }
        }
        return Optional.empty();
    }

    /** By the words of Ollama's own answer ("model 'x' not found"): it reaches us with no type of its own. */
    static boolean isModelMissing(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t.getMessage() != null && MODEL_MISSING.matcher(t.getMessage()).find()) {
                return true;
            }
        }
        return false;
    }

    static boolean isUnreachable(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return true;
            }
        }
        return false;
    }

    /**
     * An unreachable model server is an operating condition, not a bug: one warning line, no stack
     * trace (it repeats on every turn while Ollama is stopped). Anything else is logged in full.
     */
    private static void logFailure(String what, Throwable failure) {
        if (isUnreachable(failure)) {
            log.warn("[Messenger] {}: the AI engine can't be reached", what);
        } else if (isModelMissing(failure)) {
            log.warn("[Messenger] {}: the AI engine hasn't got the model", what);
        } else {
            log.error("[Messenger] {}", what, failure);
        }
    }
}
