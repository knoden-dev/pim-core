package com.knoden.pim.ai;

import com.knoden.pim.ai.skill.AislSkillAdapter;
import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.ai.skill.SkillOutputException;
import com.knoden.pim.ai.vector.SavedMemoryRecall;
import com.knoden.pim.events.data.ConversationResponse;
import com.knoden.pim.events.data.ConversationTurn;
import com.knoden.pim.events.data.FormRequest;
import com.knoden.pim.events.messages.SkillMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An app's skill, run through {@link SkillMessage.Invoke}: every request gets exactly one reply. */
@ExtendWith(MockitoExtension.class)
class SkillInvokeTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private AiService aiService;
    @Mock private ConversationSkillGate gate;
    @Mock private AislSkillAdapter adapter;
    @Mock private com.knoden.pim.ai.vector.AppMemoryService appMemoryService;
    @Mock private SavedMemoryRecall savedMemoryRecall;

    private DefaultAiEventService service;
    private final UUID conversationId = UUID.randomUUID();
    private final List<ConversationTurn> history =
            List.of(new ConversationTurn(ConversationTurn.Role.USER, "Today was long.", LocalDateTime.now()));

    @BeforeEach
    void setUp() {
        service = new DefaultAiEventService(publisher, new MockEnvironment(), aiService, gate, adapter, appMemoryService, savedMemoryRecall, spaceMemoryScope());
    }

    private SkillMessage.Reply reply() {
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(sent.capture());
        assertThat(sent.getValue()).isInstanceOf(SkillMessage.Reply.class);
        return (SkillMessage.Reply) sent.getValue();
    }

    @Test
    void skillAnswer_isRepliedInTheSharedEnvelope_withTheParamsPassedThrough() {
        Map<String, String> params = Map.of("style", "noir");
        when(adapter.invokeWithJson(eq("diaristSkill"), eq(history), eq(params)))
                .thenReturn(new AislSkillAdapter.SkillOutput(
                        new ConversationResponse("A long day, in shadows.", List.of("What made it long?"), false, null), "{}"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "diaristSkill", history, params));

        SkillMessage.Reply reply = reply();
        assertThat(reply.conversationId()).isEqualTo(conversationId);
        assertThat(reply.skill()).isEqualTo("diaristSkill");
        assertThat(reply.text()).isEqualTo("A long day, in shadows.");
        assertThat(reply.followUpQuestions()).containsExactly("What made it long?");
        assertThat(reply.finished()).isFalse();
    }

    // How an app's skill knows who "my dentist" is: what the user saved, closest to their last line.
    @Test
    void aSkillThatDeclaresSaved_getsTheClosestSavedMemories_forTheLastUserLine() {
        List<ConversationTurn> turns = List.of(new ConversationTurn(ConversationTurn.Role.SYSTEM, "Today is Friday."),
                new ConversationTurn(ConversationTurn.Role.USER, "first line"),
                new ConversationTurn(ConversationTurn.Role.AI, "ok"),
                new ConversationTurn(ConversationTurn.Role.USER, "book my dentist for Friday"));
        when(adapter.declaresParam("calendarSkill", SavedMemoryRecall.SKILL_PARAM)).thenReturn(true);
        when(savedMemoryRecall.closestTo("book my dentist for Friday")).thenReturn("- Contact: Dr. Okafor (dentist)");
        when(adapter.invokeWithJson(eq("calendarSkill"), eq(turns),
                eq(Map.of("x", "1", SavedMemoryRecall.SKILL_PARAM, "- Contact: Dr. Okafor (dentist)"))))
                .thenReturn(new AislSkillAdapter.SkillOutput(new ConversationResponse("Booked.", List.of(), true, null), "{}"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", turns, Map.of("x", "1")));

        assertThat(reply().text()).isEqualTo("Booked.");
    }

    @Test
    void nothingSavedMatches_orTheSearchFails_orTheAppGaveItsOwn_theParamsGoAsTheyWere() {
        when(adapter.declaresParam("calendarSkill", SavedMemoryRecall.SKILL_PARAM)).thenReturn(true);
        when(adapter.invokeWithJson(eq("calendarSkill"), anyList(), anyMap()))
                .thenReturn(new AislSkillAdapter.SkillOutput(new ConversationResponse("ok", List.of(), true, null), "{}"));

        when(savedMemoryRecall.closestTo(any())).thenReturn("");
        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history, Map.of()));
        org.mockito.Mockito.doThrow(new IllegalStateException("embedding model down")).when(savedMemoryRecall).closestTo(any());
        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history, Map.of()));
        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history,
                Map.of(SavedMemoryRecall.SKILL_PARAM, "the app's own")));

        verify(adapter, org.mockito.Mockito.times(2)).invokeWithJson("calendarSkill", history, Map.of());
        verify(adapter).invokeWithJson("calendarSkill", history, Map.of(SavedMemoryRecall.SKILL_PARAM, "the app's own"));
    }

    @Test
    void noParams_areSentAsEmpty() {
        when(adapter.invokeWithJson(eq("counselorSkill"), anyList(), eq(Map.of())))
                .thenReturn(new AislSkillAdapter.SkillOutput(new ConversationResponse("ok", List.of(), true, null), "{}"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "counselorSkill", history, null));

        assertThat(reply().finished()).isTrue();
    }

    // A skill with fields of its own (Worklog's proposedIntent): the app reads them from the JSON.
    @Test
    void theSkillsWholeAnswerTravelsAsJson() {
        String json = "{\"editedMarkdown\":\"Logged.\",\"proposedIntent\":{\"intentType\":\"LOG_WORK\"}}";
        when(adapter.invokeWithJson(any(), anyList(), anyMap()))
                .thenReturn(new AislSkillAdapter.SkillOutput(new ConversationResponse("Logged.", List.of(), false, null), json));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "workLogSkill", history, Map.of()));

        assertThat(reply().skillJson()).isEqualTo(json);
    }

    // Several details missing: the form asks them, so the questions the model repeated as
    // follow-ups are dropped; a field the model gave no name is left out.
    @Test
    void aFormComesWithTheReply_andItsQuestionsAreNotAskedTwice() {
        ConversationResponse.AskForm form = new ConversationResponse.AskForm("New meeting", java.util.Arrays.asList(
                new ConversationResponse.AskField("title", "What is it?", "text", true, null, "Dentist"),
                new ConversationResponse.AskField(" ", "Nameless", "text", false, null, null),
                null,
                new ConversationResponse.AskField("start", "When?", "datetime", true, List.of(), null)));
        when(adapter.invokeWithJson(any(), anyList(), anyMap())).thenReturn(new AislSkillAdapter.SkillOutput(
                new ConversationResponse("A few details are needed.", List.of("What is it?", "When?"), false, form), "{}"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history, Map.of()));

        SkillMessage.Reply reply = reply();
        assertThat(reply.followUpQuestions()).isEmpty();
        assertThat(reply.form().title()).isEqualTo("New meeting");
        assertThat(reply.form().fields()).extracting(FormRequest.Field::name).containsExactly("title", "start");
        assertThat(reply.form().fields().getFirst().value()).isEqualTo("Dentist");
    }

    // A form with nothing usable in it is no form: the reply keeps its follow-ups.
    @Test
    void aFormWithNoNamedFields_isNoForm() {
        ConversationResponse.AskForm form = new ConversationResponse.AskForm("Empty",
                List.of(new ConversationResponse.AskField(null, "Who?", "text", true, null, null)));
        when(adapter.invokeWithJson(any(), anyList(), anyMap())).thenReturn(new AislSkillAdapter.SkillOutput(
                new ConversationResponse("Who is it with?", List.of("Who?"), false, form), "{}"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history, Map.of()));

        SkillMessage.Reply reply = reply();
        assertThat(reply.form()).isNull();
        assertThat(reply.followUpQuestions()).containsExactly("Who?");
    }

    @Test
    void proseInsteadOfJson_carriesNoJson() {
        when(adapter.invokeWithJson(any(), anyList(), anyMap()))
                .thenThrow(new SkillOutputException("diaristSkill", "What made today feel so long?", new RuntimeException()));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "diaristSkill", history, Map.of()));

        assertThat(reply().skillJson()).isNull();
    }

    // Small local models often answer a clarifying question in plain prose; that prose is shown.
    @Test
    void proseInsteadOfJson_isRepliedAsText() {
        when(adapter.invokeWithJson(any(), anyList(), anyMap()))
                .thenThrow(new SkillOutputException("diaristSkill", "What made today feel so long?", new RuntimeException()));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "diaristSkill", history, Map.of()));

        assertThat(reply().text()).isEqualTo("What made today feel so long?");
    }

    @Test
    void brokenJsonInACodeFence_isNotShown() {
        // Live: qwen3:0.6b in Calendar, its envelope fenced and its form broken (2026-11-11).
        String fenced = "```json\n{\n\"proposedAppointment\": null,\n\"form\": {\n\"title\": \"What do I have on Friday?\"";
        when(adapter.invokeWithJson(any(), anyList(), anyMap()))
                .thenThrow(new SkillOutputException("calendarSkill", fenced, new RuntimeException()));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "calendarSkill", history, Map.of()));

        assertThat(reply().text()).startsWith("I had trouble putting that into a structured response").doesNotContain("{");
    }

    @Test
    void jsonKeysWithoutBraces_areNotShownEither() {
        assertThat(new SkillOutputException("calendarSkill", "Here you go:\n  \"proposedAppointment\": null", null)
                .isDisplayableProse()).isFalse();
        assertThat(new SkillOutputException("calendarSkill", "You have \"Lunch\": at noon, with Ana.", null)
                .isDisplayableProse()).isTrue();
    }

    // A failing skill still answers, so the app waiting on the reply doesn't sit out its timeout.
    @Test
    void failure_stillReplies() {
        when(adapter.invokeWithJson(any(), anyList(), anyMap())).thenThrow(new IllegalStateException("no such skill"));

        service.onSkillInvoke(new SkillMessage.Invoke(conversationId, "missingSkill", history, Map.of()));

        assertThat(reply().text()).contains("try again");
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
