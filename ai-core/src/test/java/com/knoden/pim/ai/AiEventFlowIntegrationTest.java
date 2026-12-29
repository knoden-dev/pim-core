package com.knoden.pim.ai;

import com.knoden.pim.ai.skill.AislSkillAdapter;
import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.events.messages.AiMessage;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.events.messages.UiMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The headless edition's conversation flows through DefaultAiEventService. The per-app flows
 * upstream PIM also tests here belong to later editions.
 */
@ExtendWith(MockitoExtension.class)
class AiEventFlowIntegrationTest {

    @Mock
    private AislSkillAdapter aislSkillAdapter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private Environment environment;

    @Mock
    private AiService aiService;

    @Mock
    private com.knoden.pim.ai.vector.AppMemoryService appMemoryService;

    @Mock
    private com.knoden.pim.ai.vector.SavedMemoryRecall savedMemoryRecall;

    private ConversationSkillGate conversationSkillGate;
    private DefaultAiEventService aiEventService;
    private final UUID conversationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lenient().when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        // The constructor reads pim.ai.conversation.persona via the 1-arg overload; null = unset.
        lenient().when(environment.getProperty(anyString())).thenReturn(null);

        conversationSkillGate = new ConversationSkillGate(() -> "alice");
        aiEventService = new DefaultAiEventService(eventPublisher, environment, aiService, conversationSkillGate, aislSkillAdapter, appMemoryService, savedMemoryRecall, spaceMemoryScope());
    }

    @Test
    void submitRoutesStraightToOrchestration() {
        String input = "seaford delaware";
        String aiResponse = "Seaford is a city in Sussex County, Delaware.";
        when(aiService.processQuery(conversationId, input, null)).thenReturn(aiResponse);

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, input));

        verify(aiService).processQuery(conversationId, input, null);
        UiMessage.Response response = capturedResponse();
        assertThat(response.conversationId()).isEqualTo(conversationId);
        assertThat(response.text()).isEqualTo(aiResponse);
    }

    @Test
    void aQuestionPimCouldNotAnswer_isBroadcastAfterTheReply() {
        when(aiService.processQuery(conversationId, "how deep is the Mispillion River?", null))
                .thenReturn("I couldn't find how deep the Mispillion River is.");
        when(aiService.takeUnanswered(conversationId)).thenReturn(java.util.Optional.of("how deep is the Mispillion River?"));

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "how deep is the Mispillion River?"));

        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(sent.capture());
        assertThat(sent.getAllValues()).filteredOn(m -> m instanceof UiMessage.Response || m instanceof AiMessage.Unanswered)
                .containsExactly(new UiMessage.Response(conversationId, "I couldn't find how deep the Mispillion River is.", true),
                        new AiMessage.Unanswered(conversationId, "how deep is the Mispillion River?"));
    }

    @Test
    void submitFailureRepliesWithoutLeakingDetails() {
        when(aiService.processQuery(conversationId, "hello", null))
                .thenThrow(new IllegalStateException("connection refused: ollama:11434"));

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));

        assertThat(capturedResponse().text())
                .isEqualTo("Sorry, I ran into a problem with that — could you try again?")
                .doesNotContain("ollama");
    }

    // Ollama running but without the model (setup skipped): say so, instead of a retry that can't help.
    @Test
    void submitWithTheModelMissingSaysSo() {
        when(aiService.processQuery(conversationId, "hello", null))
                .thenThrow(new IllegalStateException("404 - {\"error\":\"model 'gemma4:latest' not found\"}"));

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));

        assertThat(capturedResponse().text())
                .isEqualTo("The AI model isn't available yet, so I can't answer. "
                        + "Please check that it has been downloaded, then try again.")
                .doesNotContain("gemma4");
    }

    // The model server down (Ollama not running): say so, instead of a retry that can't help.
    @Test
    void submitWithTheModelServerUnreachableSaysSo() {
        when(aiService.processQuery(conversationId, "hello", null))
                .thenThrow(new IllegalStateException("I/O error", new ConnectException("Connection refused")));

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));

        assertThat(capturedResponse().text())
                .isEqualTo("I can't reach the AI engine right now, so I can't answer. "
                        + "Please check that it's running, then try again.")
                .doesNotContain("Connection refused");
    }

    // Ollama stopped is an operating condition, not a bug: one warning line per turn, no stack trace.
    @Test
    void anUnreachableModelServerIsLoggedAsOneLineWithoutAStackTrace() {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(DefaultAiEventService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(aiService.processQuery(conversationId, "hello", null))
                    .thenThrow(new IllegalStateException("I/O error", new ConnectException("Connection refused")));

            aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).endsWith("the AI engine can't be reached");
        });
    }

    @Test
    void anAppsRecords_goToItsMemory_andAFailureStaysInTheAiModule() {
        java.time.LocalDate dec4 = java.time.LocalDate.of(2026, 12, 4);
        aiEventService.onRemember(new com.knoden.pim.events.messages.MemoryMessage.Remember("diary", "k1", "A walk.", dec4, null));
        aiEventService.onForget(new com.knoden.pim.events.messages.MemoryMessage.Forget("diary", java.util.List.of("k1")));

        verify(appMemoryService).remember("diary", "k1", "A walk.", dec4, dec4, java.util.List.of());
        verify(appMemoryService).forget("diary", java.util.List.of("k1"));

        org.mockito.Mockito.doThrow(new IllegalStateException("embedding model down"))
                .when(appMemoryService).remember("diary", "k2", "Text.", null, null, java.util.List.of());
        aiEventService.onRemember(new com.knoden.pim.events.messages.MemoryMessage.Remember("diary", "k2", "Text."));
        org.mockito.Mockito.verifyNoInteractions(eventPublisher);
    }

    @Test
    void aCatchUpCheck_isAnsweredOnlyWhenClaimed_andTheRecordsArriveInOrder() {
        when(appMemoryService.claimCatchUp("notes", 1)).thenReturn(true, false);
        aiEventService.onCatchUpCheck(new com.knoden.pim.events.messages.MemoryMessage.CatchUpCheck("notes", 1));
        aiEventService.onCatchUpCheck(new com.knoden.pim.events.messages.MemoryMessage.CatchUpCheck("notes", 1));

        verify(eventPublisher, org.mockito.Mockito.times(1))
                .publishEvent(new com.knoden.pim.events.messages.MemoryMessage.CatchUpWanted("notes", 1));

        aiEventService.onCatchUp(new com.knoden.pim.events.messages.MemoryMessage.CatchUp("notes", 1, java.util.List.of(
                new com.knoden.pim.events.messages.MemoryMessage.Record("b", "Second.", java.time.LocalDate.of(2026, 12, 8), null),
                new com.knoden.pim.events.messages.MemoryMessage.Record("a", "First."))));
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<java.util.Map<String, com.knoden.pim.ai.vector.AppMemoryService.Entry>> records =
                org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
        verify(appMemoryService).catchUpDated(org.mockito.ArgumentMatchers.eq("notes"), org.mockito.ArgumentMatchers.eq(1), records.capture());
        assertThat(records.getValue().keySet()).containsExactly("b", "a");
        assertThat(records.getValue().get("b").lastDay()).isEqualTo(java.time.LocalDate.of(2026, 12, 8));
        assertThat(records.getValue().get("a").firstDay()).isNull();
    }

    @Test
    void anEditionCanNameItsOwnEngineInTheUnreachableReply() {
        when(environment.getProperty("pim.ai.unreachable-reply")).thenReturn("Start Ollama, then try again.");
        DefaultAiEventService service = new DefaultAiEventService(
                eventPublisher, environment, aiService, conversationSkillGate, aislSkillAdapter, appMemoryService, savedMemoryRecall, spaceMemoryScope());
        when(aiService.processQuery(conversationId, "hello", null))
                .thenThrow(new IllegalStateException(new UnknownHostException("ollama")));

        service.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));

        assertThat(capturedResponse().text()).isEqualTo("Start Ollama, then try again.");
    }

    @Test
    void personaCommandIsHandledLocallyWithNoModelRoundTrip() {
        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "/persona a historian"));

        verifyNoInteractions(aiService);
        assertThat(capturedResponse().text()).isEqualTo("Persona set to \"a historian\" for this conversation.");
        assertThat(conversationSkillGate.resolvePersona(conversationId)).contains("a historian");
    }

    // Before, a bare "/persona" went to the model as ordinary text.
    @Test
    void barePersonaCommandExplainsItselfWithNoModelRoundTrip() {
        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "/persona  "));

        verifyNoInteractions(aiService);
        assertThat(capturedResponse().text())
                .isEqualTo("Say who I should be after /persona, for example: /persona a patient teacher");
        assertThat(conversationSkillGate.resolvePersona(conversationId)).isEmpty();
    }

    @Test
    void configuredDefaultPersonaAppliesWhenNoCommandIssued() {
        when(environment.getProperty("pim.ai.conversation.persona")).thenReturn("a gardener");
        ConversationSkillGate gate = new ConversationSkillGate(() -> "alice");
        DefaultAiEventService service = new DefaultAiEventService(eventPublisher, environment, aiService, gate, aislSkillAdapter, appMemoryService, savedMemoryRecall, spaceMemoryScope());
        when(aiService.processQuery(conversationId, "Hello", null)).thenReturn("Let's dig into that...");

        service.onAiMessageSubmit(new AiMessage.Submit(conversationId, "Hello"));

        assertThat(gate.resolvePersona(conversationId)).contains("a gardener");
    }

    @Test
    void personaCommandOverridesConfiguredDefault() {
        when(environment.getProperty("pim.ai.conversation.persona")).thenReturn("a gardener");
        ConversationSkillGate gate = new ConversationSkillGate(() -> "alice");
        DefaultAiEventService service = new DefaultAiEventService(eventPublisher, environment, aiService, gate, aislSkillAdapter, appMemoryService, savedMemoryRecall, spaceMemoryScope());

        service.onAiMessageSubmit(new AiMessage.Submit(conversationId, "/persona a historian"));

        assertThat(gate.resolvePersona(conversationId)).contains("a historian");
    }

    @Test
    void clearEndsTheSessionAndResetsPersona() {
        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "/persona a historian"));
        aiEventService.onAiMessageClear(new AiMessage.Clear(conversationId));

        verify(aiService).clearSession(conversationId);
        assertThat(conversationSkillGate.resolvePersona(conversationId)).isEmpty();
    }

    @Test
    void closeEndsTheSession() {
        aiEventService.onAiMessageClose(new AiMessage.Close(conversationId));

        verify(aiService).closeSession(conversationId);
    }

    // The vector store is written by ConversationMemoryObserver, in the storage module's transaction:
    // before, it was written here first, and stayed when the relational write then failed.
    @Test
    void saveSendsTheWriteToStorageWithoutTouchingTheVectorStore() {
        when(aiService.hasSomethingToRemember(conversationId)).thenReturn(true);
        when(aiService.extractConversationHistory(conversationId)).thenReturn("[]");

        aiEventService.onAiMessageSave(new AiMessage.Save(conversationId));

        verify(aiService, never()).persistMemoryProfile(any());
        verify(eventPublisher).publishEvent(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat", "[]"));
    }

    // "Remembered." waits for the storage module's follow-up: before, it was said as soon as the
    // write was dispatched, even when the write then failed.
    @Test
    void saveSaysWhenItIsDone() {
        when(aiService.hasSomethingToRemember(conversationId)).thenReturn(true);
        when(aiService.extractConversationHistory(conversationId)).thenReturn("[]");

        aiEventService.onAiMessageSave(new AiMessage.Save(conversationId));
        assertThat(narrations()).containsExactly("Remembering this conversation...");

        aiEventService.onAiConversationSaved(new StorageMessage.AiConversationSaved(conversationId, "ai_chat"));
        assertThat(narrations()).containsExactly("Remembering this conversation...", "Remembered.");
    }

    @Test
    void theFirstSaveAndEveryTenthAfter_sayThatItIsLearnedFrom() {
        when(aiService.learnsFromSaved()).thenReturn(true);
        for (long nowSaved : new long[]{1, 2, 10, 11, 0}) {
            aiEventService.onAiConversationSaved(new StorageMessage.AiConversationSaved(conversationId, "ai_chat", nowSaved));
        }
        String learns = "Remembered. I'll learn from this conversation to help you better.";
        assertThat(narrations()).containsExactly(learns, "Remembered.", "Remembered.", learns, "Remembered.");
    }

    @Test
    void withoutLongTermMemory_aSaveNeverClaimsToTeach() {
        aiEventService.onAiConversationSaved(new StorageMessage.AiConversationSaved(conversationId, "ai_chat", 1));
        assertThat(narrations()).containsExactly("Remembered.");
    }

    // An app's own conversation saved the same way (a Worklog review) isn't the AI chat's to announce.
    @Test
    void anotherAppsSave_isNotAnnounced() {
        aiEventService.onAiConversationSaved(new StorageMessage.AiConversationSaved(conversationId, "worklog"));
        aiEventService.onAiConversationSaveFailed(new StorageMessage.AiConversationSaveFailed(conversationId, "worklog", null));

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aFailedWriteTellsTheUser() {
        aiEventService.onAiConversationSaveFailed(new StorageMessage.AiConversationSaveFailed(conversationId, "ai_chat", null));

        assertThat(narrations()).containsExactly(
                "I couldn't remember this conversation. Sorry, something went wrong — could you try saving again?");
    }

    @Test
    void aFailedWriteWithAReasonSaysIt() {
        aiEventService.onAiConversationSaveFailed(new StorageMessage.AiConversationSaveFailed(conversationId, "ai_chat",
                "I can't reach the AI engine right now."));

        assertThat(narrations()).containsExactly(
                "I couldn't remember this conversation. I can't reach the AI engine right now.");
    }

    // Before, a conversation whose only turn failed was "Remembered." though nothing was stored.
    @Test
    void savingAConversationWithNothingInItSaysSo() {
        when(aiService.hasSomethingToRemember(conversationId)).thenReturn(false);

        aiEventService.onAiMessageSave(new AiMessage.Save(conversationId));

        assertThat(narrations()).containsExactly("Remembering this conversation...",
                "There's nothing to remember yet: this conversation has no answered question.");
        verify(eventPublisher, never()).publishEvent(any(StorageMessage.AiConversationSaveCommand.class));
    }

    // Before, a failed save was only logged: the user saw "Remembering..." and believed it was saved.
    @Test
    void aFailedSaveTellsTheUser() {
        doThrow(new IllegalStateException(new ConnectException("Connection refused")))
                .when(aiService).hasSomethingToRemember(conversationId);

        aiEventService.onAiMessageSave(new AiMessage.Save(conversationId));

        assertThat(narrations()).last().asString()
                .startsWith("I couldn't remember this conversation. I can't reach the AI engine");
        verify(eventPublisher, never()).publishEvent(any(StorageMessage.AiConversationSaveCommand.class));
    }

    @Test
    void summarizeRepliesWithTheSummary() {
        when(aiService.generateSummary(conversationId)).thenReturn("Mock Summary");

        aiEventService.onAiMessageSummarize(new AiMessage.Summarize(conversationId));

        UiMessage.Response response = capturedResponse();
        assertThat(response.conversationId()).isEqualTo(conversationId);
        assertThat(response.text()).isEqualTo("Mock Summary");
    }

    // Before, the orchestration swallowed this into "Summary generation failed.".
    @Test
    void summarizeWithTheModelServerUnreachableSaysSo() {
        when(aiService.generateSummary(conversationId))
                .thenThrow(new IllegalStateException(new ConnectException("Connection refused")));

        aiEventService.onAiMessageSummarize(new AiMessage.Summarize(conversationId));

        assertThat(capturedResponse().text()).startsWith("I can't reach the AI engine");
    }

    @Test
    void inactiveServiceIgnoresSubmit() {
        when(environment.getProperty("pim.ai.active", Boolean.class, true)).thenReturn(false);

        aiEventService.onAiMessageSubmit(new AiMessage.Submit(conversationId, "hello"));

        verifyNoInteractions(aiService);
    }

    private List<String> narrations() {
        ArgumentCaptor<UiMessage.Activity> captor = ArgumentCaptor.forClass(UiMessage.Activity.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
        return captor.getAllValues().stream().map(UiMessage.Activity::text).toList();
    }

    private UiMessage.Response capturedResponse() {
        ArgumentCaptor<UiMessage.Response> captor = ArgumentCaptor.forClass(UiMessage.Response.class);
        verify(eventPublisher).publishEvent(captor.capture());
        return captor.getValue();
    }

    // The AI's part of deleting an account runs as that person and answers for the memory part.
    @Test
    void erase_forgetsEverythingAsThatPerson_andAnswers() {
        java.util.UUID correlation = java.util.UUID.randomUUID();
        java.util.concurrent.atomic.AtomicReference<String> actingFor = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            actingFor.set(com.knoden.pim.profile.ProfileContext.get());
            return null;
        }).when(appMemoryService).forgetEverything();

        aiEventService.onErase(new com.knoden.pim.events.messages.ProfileMessage.Erase(correlation, "bob"));

        assertThat(actingFor.get()).isEqualTo("bob");
        assertThat(com.knoden.pim.profile.ProfileContext.get()).isNull();
        verify(eventPublisher).publishEvent(new com.knoden.pim.events.messages.ProfileMessage.Erased(
                correlation, "bob", com.knoden.pim.events.messages.ProfileMessage.Erased.MEMORY, null));
    }

    @Test
    void erase_whenTheStoreFails_saysSo() {
        java.util.UUID correlation = java.util.UUID.randomUUID();
        org.mockito.Mockito.doThrow(new IllegalStateException("database down")).when(appMemoryService).forgetEverything();

        aiEventService.onErase(new com.knoden.pim.events.messages.ProfileMessage.Erase(correlation, "bob"));

        verify(eventPublisher).publishEvent(new com.knoden.pim.events.messages.ProfileMessage.Erased(
                correlation, "bob", com.knoden.pim.events.messages.ProfileMessage.Erased.MEMORY, "IllegalStateException"));
    }

    /** No spaces in this edition: nobody gets into one. */
    private static com.knoden.pim.ai.vector.SpaceMemoryScope spaceMemoryScope() {
        return new com.knoden.pim.ai.vector.SpaceMemoryScope(
                new org.springframework.beans.factory.support.StaticListableBeanFactory()
                        .getBeanProvider(com.knoden.pim.events.SpaceDirectory.class), () -> "alice",
                new org.springframework.beans.factory.support.StaticListableBeanFactory()
                        .getBeanProvider(com.knoden.pim.events.SpaceAuditObserver.class));
    }
}
