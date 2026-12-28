package com.knoden.pim.ai.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.events.data.ConversationResponse;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.context.ApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AislSkillAdapterTest {

    @Mock
    private ApplicationContext context;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private AislSkillAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new AislSkillAdapter(context, objectMapper, validator);
    }

    @Test
    void invoke_resolvesGeneratedBeanReflectivelyAndFillsDeclaredParamsWithBlanks() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(
                "{\"editedMarkdown\":\"draft\",\"followUpQuestions\":[\"more?\"],\"skillFinished\":false}");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        List<com.knoden.pim.events.data.ConversationTurn> history = List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "Today was good"));

        ConversationResponse response = adapter.invoke("diaristSkill", history);

        // Arg 0 is the flattened history; declared @AislParam params (person/style) get blank
        // strings here since the adapter has no per-skill knowledge of them — AislInterceptor
        // is what substitutes their declared defaults.
        assertThat(bean.lastInput).isEqualTo("USER: Today was good");
        assertThat(bean.lastPerson).isEmpty();
        assertThat(bean.lastStyle).isEmpty();
        assertThat(response).isEqualTo(new ConversationResponse("draft", List.of("more?"), false, null));
    }

    @Test
    void invoke_stripsMarkdownJsonFenceBeforeParsing() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(
                "```json\n{\"editedMarkdown\":\"draft\",\"followUpQuestions\":[],\"skillFinished\":true}\n```");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        ConversationResponse response = adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")));

        assertThat(response).isEqualTo(new ConversationResponse("draft", List.of(), true, null));
    }

    // A skill with a field of its own beyond the envelope: the envelope still parses, and the
    // whole cleaned-up answer comes back for the app that owns the skill.
    @Test
    void invokeWithJson_returnsTheEnvelopeAndTheSkillsOwnFields() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("```json\n{\"editedMarkdown\":\"Logged it.\","
                + "\"proposedIntent\":{\"intentType\":\"LOG_WORK\",\"description\":\"API\"},"
                + "\"followUpQuestions\":[],\"skillFinished\":false}\n```");
        when(context.getBean("workLogSkill")).thenReturn(bean);

        AislSkillAdapter.SkillOutput output = adapter.invokeWithJson("workLogSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "2h on the API")),
                java.util.Map.of());

        assertThat(output.response()).isEqualTo(new ConversationResponse("Logged it.", List.of(), false, null));
        assertThat(output.json()).startsWith("{").contains("\"proposedIntent\"").doesNotContain("```");
    }

    // A form as local models write it (the probe of 2026-10-18): fenced, a type outside the list,
    // a field with no options; it parses as given and the AI module sorts out what is usable.
    @Test
    void invokeWithJson_parsesTheFormASkillAskedFor() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("```json\n{\"form\":{\"title\":\"New meeting\",\"fields\":["
                + "{\"name\":\"title\",\"label\":\"What is it?\",\"type\":\"text\",\"required\":true,\"options\":[],\"value\":null},"
                + "{\"name\":\"start\",\"label\":\"When?\",\"type\":\"datetime\",\"required\":true}]},"
                + "\"editedMarkdown\":\"A few details are needed.\",\"followUpQuestions\":[\"What is it?\"],\"skillFinished\":false}\n```");
        when(context.getBean("calendarSkill")).thenReturn(bean);

        ConversationResponse.AskForm form = adapter.invokeWithJson("calendarSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "Set up a meeting")),
                java.util.Map.of()).response().form();

        assertThat(form.title()).isEqualTo("New meeting");
        assertThat(form.fields()).extracting(ConversationResponse.AskField::type).containsExactly("text", "datetime");
        assertThat(form.fields().get(1).options()).isNull();
    }

    @Test
    void invoke_throwsWhenNoBeanRegisteredForSkill() {
        when(context.getBean("diaristSkill")).thenThrow(new NoSuchBeanDefinitionException("diaristSkill"));

        assertThatThrownBy(() -> adapter.invoke("diaristSkill", List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("diaristSkill");
    }

    @Test
    void invoke_throwsWhenGeneratedSkillReturnsNonJson() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("not json");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        List<com.knoden.pim.events.data.ConversationTurn> history = List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi"));

        assertThatThrownBy(() -> adapter.invoke("diaristSkill", history))
                .isInstanceOf(SkillOutputException.class)
                .hasMessageContaining("invalid output");
        // Exhausted every retry attempt before giving up.
        assertThat(bean.callCount).isEqualTo(2);
    }

    @Test
    void invoke_retriesWhenParsedResponseFailsValidation() {
        // Syntactically valid JSON, but editedMarkdown is explicitly null — TodoRefinementResponse
        // (and ConversationResponse) declare it @NotNull, so this must not silently propagate
        // a null into domain logic; it should be treated like malformed JSON and retried.
        FakeGeneratedSkill bean = new FakeGeneratedSkill(List.of(
                "{\"editedMarkdown\":null,\"followUpQuestions\":[],\"skillFinished\":false}",
                "{\"editedMarkdown\":\"draft\",\"followUpQuestions\":[],\"skillFinished\":false}"));
        when(context.getBean("diaristSkill")).thenReturn(bean);

        ConversationResponse response = adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")));

        assertThat(response).isEqualTo(new ConversationResponse("draft", List.of(), false, null));
        assertThat(bean.callCount).isEqualTo(2);
    }

    @Test
    void invoke_throwsNamingTheViolatedFieldWhenValidationFailsOnEveryAttempt() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(
                "{\"editedMarkdown\":null,\"followUpQuestions\":[],\"skillFinished\":false}");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        assertThatThrownBy(() -> adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi"))))
                .isInstanceOf(SkillOutputException.class)
                .hasMessageContaining("invalid output")
                .hasRootCauseInstanceOf(jakarta.validation.ConstraintViolationException.class);
        assertThat(bean.callCount).isEqualTo(2);
    }

    @Test
    void invoke_repairsAKnownFieldNameTypoWithoutNeedingARetry() {
        // Observed in production: the model produces otherwise-valid JSON but appends a stray
        // suffix to a known key (e.g. "editedMarkdown pretty_format").
        FakeGeneratedSkill bean = new FakeGeneratedSkill(
                "{\"editedMarkdown pretty_format\":\"draft\",\"followUpQuestions\":[],\"skillFinished\":false}");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        ConversationResponse response = adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")));

        assertThat(response).isEqualTo(new ConversationResponse("draft", List.of(), false, null));
        assertThat(bean.callCount).isEqualTo(1);
    }

    // Observed with gemma4 (Author): a complete reply one "}" short, its own object last.
    @Test
    void invokeWithJson_closesAReplyThatStopsShortOfItsLastBrace_withoutARetry() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("{\"editedMarkdown\":\"Drafted {and} [kept].\","
                + "\"followUpQuestions\":[\"Next?\"],\"skillFinished\":false,"
                + "\"proposedIntent\":{\"intentType\":\"CREATE_SEGMENT\",\"content\":\"She said \\\"go}\\\".\"}\n");
        when(context.getBean("authorSkill")).thenReturn(bean);

        AislSkillAdapter.SkillOutput output = adapter.invokeWithJson("authorSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")), java.util.Map.of());

        assertThat(output.response()).isEqualTo(new ConversationResponse("Drafted {and} [kept].", List.of("Next?"), false, null));
        assertThat(output.json()).endsWith("}}");
        assertThat(bean.callCount).isEqualTo(1);
    }

    @Test
    void invokeWithJson_readsAReplyWithRealLineBreaksInItsText_withoutARetry() throws Exception {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("```json\n{\n  \"editedMarkdown\": \"Situation: \\\"short\\\" of breath.\nBackground:\tasthma.\r\nDone\",\n"
                + "  \"followUpQuestions\": [\"One\ntwo?\"],\n  \"skillFinished\": true\n}\n```");
        when(context.getBean("callSkill")).thenReturn(bean);

        AislSkillAdapter.SkillOutput output = adapter.invokeWithJson("callSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")), java.util.Map.of());

        assertThat(output.response()).isEqualTo(new ConversationResponse(
                "Situation: \"short\" of breath.\nBackground:\tasthma.\r\nDone", List.of("One\ntwo?"), true, null));
        // An app reads its own fields from this JSON, so it must be readable too.
        assertThat(objectMapper.readTree(output.json()).get("editedMarkdown").asText()).isEqualTo(output.response().editedMarkdown());
        assertThat(bean.callCount).isEqualTo(1);
    }

    // Observed with gpt-oss:120b (a skill whose text is several lines): the lines as a JSON array,
    // on both attempts, which lost a good answer.
    @Test
    void invokeWithJson_joinsATextSentAsAListOfLines_withoutARetry() throws Exception {
        FakeGeneratedSkill bean = new FakeGeneratedSkill("```json\n{\"editedMarkdown\":[\"Monday: \\\"halves\\\", [a] {b}\",\"Tuesday: thirds\"],"
                + "\"followUpQuestions\":[\"One?\",\"Two?\"],\"skillFinished\":true,"
                + "\"items\":[\"kept\",\"a list\"],\"amount\":12345678901234567.89}\n```");
        when(context.getBean("weekSkill")).thenReturn(bean);

        AislSkillAdapter.SkillOutput output = adapter.invokeWithJson("weekSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")), java.util.Map.of());

        assertThat(output.response()).isEqualTo(new ConversationResponse(
                "Monday: \"halves\", [a] {b}\nTuesday: thirds", List.of("One?", "Two?"), true, null));
        // An app reads the same text from the JSON, and its own fields as the model sent them.
        assertThat(objectMapper.readTree(output.json()).get("editedMarkdown").asText()).isEqualTo(output.response().editedMarkdown());
        assertThat(output.json()).contains("\"items\":[\"kept\",\"a list\"]").contains("12345678901234567.89");
        assertThat(bean.callCount).isEqualTo(1);
    }

    @Test
    void invoke_joinsATextSentAsAListOfLines() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(
                "{\"editedMarkdown\":[\"one\",\"two\"],\"followUpQuestions\":[],\"skillFinished\":false}");
        when(context.getBean("diaristSkill")).thenReturn(bean);

        assertThat(adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi"))))
                .isEqualTo(new ConversationResponse("one\ntwo", List.of(), false, null));
        assertThat(bean.callCount).isEqualTo(1);
    }

    // What a list of anything but text means isn't known, and an empty one says nothing: both get the retry.
    @Test
    void invoke_retriesWhenTheListIsEmptyOrHoldsMoreThanText() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(List.of(
                "{\"editedMarkdown\":[\"one\",{\"day\":\"two\"}],\"followUpQuestions\":[],\"skillFinished\":false}",
                "{\"editedMarkdown\":[],\"followUpQuestions\":[],\"skillFinished\":false}"));
        when(context.getBean("diaristSkill")).thenReturn(bean);

        assertThatThrownBy(() -> adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi"))))
                .isInstanceOf(SkillOutputException.class);
        assertThat(bean.callCount).isEqualTo(2);
    }

    @Test
    void escapeControls_changesOnlyControlCharactersInsideStrings() {
        String valid = "{\n\t\"a\": \"x\\ny \\\\\",\r\n \"b\": [\"\\\"\", 1]\n}";
        assertThat(AislSkillAdapter.escapeControls(valid)).isEqualTo(valid);
        assertThat(AislSkillAdapter.escapeControls("{\"a\":\"x\\\ny\u0001\"}")).isEqualTo("{\"a\":\"x\\ny\\u0001\"}");
        assertThat(AislSkillAdapter.escapeControls("not json\n")).isEqualTo("not json\n");
    }

    @Test
    void closeUnclosed_leavesBalancedJsonAndATruncatedStringAlone() {
        assertThat(AislSkillAdapter.closeUnclosed("{\"a\":[1,{\"b\":2}]}")).isEqualTo("{\"a\":[1,{\"b\":2}]}");
        assertThat(AislSkillAdapter.closeUnclosed("{\"a\":[1,{\"b\":2")).isEqualTo("{\"a\":[1,{\"b\":2}]}");
        // Cut off mid-string: real truncation, left for the retry.
        assertThat(AislSkillAdapter.closeUnclosed("{\"a\":\"half a sent")).isEqualTo("{\"a\":\"half a sent");
    }

    @Test
    void invoke_retriesOnceAfterMalformedJsonThenSucceeds() {
        FakeGeneratedSkill bean = new FakeGeneratedSkill(List.of(
                "this isn't JSON at all",
                "{\"editedMarkdown\":\"draft\",\"followUpQuestions\":[],\"skillFinished\":false}"));
        when(context.getBean("diaristSkill")).thenReturn(bean);

        ConversationResponse response = adapter.invoke("diaristSkill", List.of(
                new com.knoden.pim.events.data.ConversationTurn(com.knoden.pim.events.data.ConversationTurn.Role.USER, "hi")));

        assertThat(response).isEqualTo(new ConversationResponse("draft", List.of(), false, null));
        assertThat(bean.callCount).isEqualTo(2);
    }

    /**
     * Mirrors the shape AislGenerator actually produces: a plain class with exactly one public
     * action method (no shared interface), matching com.knoden.aisl.generated.DiaristSkill's
     * {@code reflect(String input, String person, String style)}.
     */
    static class FakeGeneratedSkill {
        private final List<String> responses;
        int callCount;
        String lastInput;
        String lastPerson;
        String lastStyle;

        FakeGeneratedSkill(String jsonToReturn) {
            this(List.of(jsonToReturn));
        }

        /** Returns each queued response in order, repeating the last once exhausted — models a retry succeeding on a later attempt. */
        FakeGeneratedSkill(List<String> responses) {
            this.responses = responses;
        }

        public String reflect(String input, String person, String style) {
            this.lastInput = input;
            this.lastPerson = person;
            this.lastStyle = style;
            String response = responses.get(Math.min(callCount, responses.size() - 1));
            callCount++;
            return response;
        }
    }
}
