package com.knoden.pim.ai.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Set;

import static com.knoden.pim.ai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * The phase 1 spike: Spring AI 2.0's own tool loop ({@link ToolCallingAdvisor}) with PIM's manager
 * inside pauses before a tool that needs approval, runs nothing of that round, and goes on after
 * the user's answer.
 */
class ApprovingToolCallingManagerTest {

    private final CountingTool readNote = new CountingTool("readNote", "note text: boiler serviced 2026-03-02");
    private final CountingTool sendEmail = new CountingTool("sendEmail", "sent");
    private final ScriptedChatModel model = new ScriptedChatModel();
    private final ApprovingToolCallingManager manager =
            new ApprovingToolCallingManager(ToolCallingManager.builder().build(), Set.of("readNote"));

    private final ToolCall read = call("c1", "readNote", "{}");
    private final ToolCall send = call("c2", "sendEmail", "{\"to\":\"landlord\"}");

    @Test
    void aFreeToolRunsAndTheModelAnswersFromIt() {
        model.callsTools(read).answers("Serviced in March.");

        String answer = ask(manager, "When was the boiler serviced?");

        assertThat(answer).isEqualTo("Serviced in March.");
        assertThat(readNote.calls).isEqualTo(1);
        assertThat(lastPromptToolResponses()).extracting(ToolResponseMessage.ToolResponse::responseData)
                .containsExactly("\"note text: boiler serviced 2026-03-02\"");
    }

    @Test
    void aToolNeedingApprovalStopsTheRoundBeforeAnythingRuns() {
        model.callsTools(read, send);

        ApprovalNeeded paused = catchThrowableOfType(ApprovalNeeded.class, () -> ask(manager, "Email the landlord."));

        assertThat(paused).isNotNull();
        assertThat(paused.waiting()).containsExactly(send);
        assertThat(paused.asked().getToolCalls()).containsExactly(read, send);
        assertThat(readNote.calls).as("the free call of a paused round waits too").isZero();
        assertThat(sendEmail.calls).isZero();
        assertThat(model.prompts()).hasSize(1);
    }

    @Test
    void anApprovedCallRunsOnResumeAndTheModelGoesOn() {
        model.callsTools(read, send).answers("Done, the landlord has it.");
        ApprovalNeeded paused = catchThrowableOfType(ApprovalNeeded.class, () -> ask(manager, "Email the landlord."));

        String answer = resume(paused, manager.deciding(Set.of(send), Set.of()));

        assertThat(answer).isEqualTo("Done, the landlord has it.");
        assertThat(readNote.calls).isEqualTo(1);
        assertThat(sendEmail.calls).isEqualTo(1);
        assertThat(lastPromptToolResponses()).extracting(ToolResponseMessage.ToolResponse::responseData)
                .containsExactly("\"note text: boiler serviced 2026-03-02\"", "\"sent\"");
        assertThat(model.finished()).isTrue();
    }

    @Test
    void aDeclinedCallNeverRunsAndTheModelIsToldSo() {
        model.callsTools(read, send).answers("I won't send it.");
        ApprovalNeeded paused = catchThrowableOfType(ApprovalNeeded.class, () -> ask(manager, "Email the landlord."));

        String answer = resume(paused, manager.deciding(Set.of(), Set.of(send)));

        assertThat(answer).isEqualTo("I won't send it.");
        assertThat(sendEmail.calls).isZero();
        assertThat(readNote.calls).isEqualTo(1);
        assertThat(lastPromptToolResponses()).extracting(ToolResponseMessage.ToolResponse::responseData)
                .containsExactly("\"note text: boiler serviced 2026-03-02\"", ApprovingToolCallingManager.DECLINED);
    }

    @Test
    void anApprovalCoversOnlyThatCallNotLaterOnesOfTheSameTool() {
        ToolCall sendAgain = call("c3", "sendEmail", "{\"to\":\"everyone\"}");
        model.callsTools(send).callsTools(sendAgain);
        ApprovalNeeded first = catchThrowableOfType(ApprovalNeeded.class, () -> ask(manager, "Email the landlord."));

        ApprovalNeeded second = catchThrowableOfType(ApprovalNeeded.class,
                () -> resume(first, manager.deciding(Set.of(send), Set.of())));

        assertThat(second).isNotNull();
        assertThat(second.waiting()).containsExactly(sendAgain);
        assertThat(sendEmail.calls).isEqualTo(1);
    }

    private String ask(ApprovingToolCallingManager using, String question) {
        return ChatClient.builder(model).build().prompt()
                .user(question)
                .tools((Object[]) new ToolCallback[] {readNote, sendEmail})
                .advisors(ToolCallingAdvisor.builder().toolCallingManager(using).build())
                .call().content();
    }

    /** What the runner will do: run the paused round with the decisions, then let the loop go on. */
    private String resume(ApprovalNeeded paused, ApprovingToolCallingManager decided) {
        ToolCallingChatOptions options = ToolCallingChatOptions.builder().toolCallbacks(readNote, sendEmail).build();
        List<Message> history = decided.executeToolCalls(new Prompt(paused.historyBefore(), options),
                        ChatResponse.builder().generations(List.of(new Generation(paused.asked()))).build())
                .conversationHistory();
        return ChatClient.builder(model).build().prompt()
                .messages(history)
                .tools((Object[]) new ToolCallback[] {readNote, sendEmail})
                .advisors(ToolCallingAdvisor.builder().toolCallingManager(decided).build())
                .call().content();
    }

    private List<ToolResponseMessage.ToolResponse> lastPromptToolResponses() {
        List<Message> sent = model.prompts().getLast().getInstructions();
        return ((ToolResponseMessage) sent.getLast()).getResponses();
    }

    private static final class CountingTool implements ToolCallback {
        private final ToolDefinition definition;
        private final String result;
        int calls;

        CountingTool(String name, String result) {
            this.definition = ToolDefinition.builder().name(name).description(name)
                    .inputSchema("{\"type\":\"object\",\"properties\":{}}").build();
            this.result = result;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String toolInput) {
            calls++;
            return "\"" + result + "\"";
        }
    }
}
