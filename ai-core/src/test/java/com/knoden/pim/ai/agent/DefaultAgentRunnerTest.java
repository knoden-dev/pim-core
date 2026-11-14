package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.agent.AgentRun.PendingCall;
import com.knoden.pim.ai.agent.AgentRun.Stop;
import com.knoden.pim.ai.agent.AgentRun.ToolStep;
import com.knoden.pim.ai.tools.ToolPromptBudget;
import com.knoden.pim.events.messages.AgentMessage;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.knoden.pim.ai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultAgentRunnerTest {

    private final List<String> toolsRan = Collections.synchronizedList(new ArrayList<>());
    private final ToolCallback readNote = tool("readNote", "boiler serviced 2026-03-02");
    private final ToolCallback sendEmail = tool("sendEmail", "sent");
    private final ScriptedChatModel model = new ScriptedChatModel();
    private String signedIn = "sam";
    private final CurrentProfile profile = new CurrentProfile() {
        @Override
        public String profileId() {
            return signedIn;
        }
    };
    private final DefaultAgentRunner runner = new DefaultAgentRunner(model, profile);

    private final Agent agent = Agent.named("notes.mail")
            .instructions("Answer from the user's notes; mail when asked.")
            .tools(ToolCallbackProvider.from(readNote, sendEmail))
            .freeToUse("readNote")
            .build();

    private final ToolCall read = call("c1", "readNote", "{}");
    private final ToolCall send = call("c2", "sendEmail", "{\"to\":\"landlord\"}");

    @Test
    void aRunWithFreeToolsAnswersAndLeavesNoAuditRecord() {
        model.callsTools(read).answers(" Serviced in March. ");
        List<String> progress = new ArrayList<>();

        AgentRun run = runner.run(agent, "When was the boiler serviced?", progress::add);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(run.answer()).isEqualTo("Serviced in March.");
        assertThat(run.steps()).containsExactly(new ToolStep("readNote", true));
        assertThat(progress).containsExactly("readNote");
        assertThat(run.profileId()).isEqualTo("sam");
        assertThat(run.auditRecord()).isEmpty();
        assertThat(model.prompts().getFirst().getInstructions())
                .first().isInstanceOf(SystemMessage.class)
                .extracting(m -> m.getText()).isEqualTo("Answer from the user's notes; mail when asked.");
    }

    @Test
    void aToolNeedingApprovalPausesWithWhatWouldHappen() {
        model.callsTools(send);

        AgentRun run = runner.run(agent, "Email the landlord.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.NEEDS_APPROVAL);
        assertThat(run.pending()).containsExactly(new PendingCall("sendEmail", "{\"to\":\"landlord\"}"));
        assertThat(run.auditRecord()).as("no record while it waits").isEmpty();
        assertThat(toolsRan).isEmpty();
    }

    @Test
    void approvedRunGoesOnAndIsAudited() {
        model.callsTools(read, send).answers("Mailed it.");
        AgentRun paused = runner.run(agent, "Email the landlord when the boiler was serviced.", AgentListener.NONE);

        AgentRun run = runner.resume(paused, Approval.yes(), AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(run.answer()).isEqualTo("Mailed it.");
        assertThat(toolsRan).containsExactly("readNote", "sendEmail");
        assertThat(run.auditRecord()).contains(new AgentMessage.RunFinished(
                "notes.mail", "sam", "ANSWERED", List.of("readNote", "sendEmail"), List.of()));
        assertThat(model.prompts().getLast().getInstructions())
                .as("the model sees the whole turn on resume")
                .hasAtLeastOneElementOfType(UserMessage.class)
                .last().isInstanceOf(ToolResponseMessage.class);
    }

    @Test
    void declinedRunNeverRunsTheToolAndIsAudited() {
        model.callsTools(send).answers("Not sent.");
        AgentRun paused = runner.run(agent, "Email the landlord.", AgentListener.NONE);

        AgentRun run = runner.resume(paused, Approval.no(), AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(toolsRan).isEmpty();
        assertThat(run.steps()).containsExactly(new ToolStep("sendEmail", false));
        assertThat(run.auditRecord().map(AgentMessage.RunFinished::toolsDeclined)).contains(List.of("sendEmail"));
    }

    @Test
    void aSecondCallOfAnApprovedToolAsksAgain() {
        model.callsTools(send).callsTools(call("c3", "sendEmail", "{\"to\":\"everyone\"}"));
        AgentRun first = runner.run(agent, "Email the landlord.", AgentListener.NONE);

        AgentRun second = runner.resume(first, Approval.yes(), AgentListener.NONE);

        assertThat(second.stop()).isEqualTo(Stop.NEEDS_APPROVAL);
        assertThat(second.pending()).containsExactly(new PendingCall("sendEmail", "{\"to\":\"everyone\"}"));
        assertThat(toolsRan).containsExactly("sendEmail");
    }

    @Test
    void theRunStopsAtItsToolCallLimit() {
        Agent short2 = Agent.named("notes.short").instructions("Read notes.")
                .tools(ToolCallbackProvider.from(readNote)).freeToUse("readNote").maxToolCalls(2).build();
        model.callsTools(call("a", "readNote", "{}"))
                .callsTools(call("b", "readNote", "{}"))
                .callsTools(call("c", "readNote", "{}"));

        AgentRun run = runner.run(short2, "Read everything.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.STEP_LIMIT);
        assertThat(toolsRan).hasSize(2);
        assertThat(run.answer()).isEmpty();
    }

    @Test
    void aHangingModelEndsInTimeout() {
        Agent quick = Agent.named("notes.quick").instructions("Answer.").timeout(Duration.ofMillis(200)).build();
        model.hangs(Duration.ofSeconds(10), "too late");

        AgentRun run = runner.run(quick, "Hello?", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.TIMEOUT);
        assertThat(run.took()).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void anUnreachableModelEndsPlainlyWithoutDetails() {
        model.fails();

        AgentRun run = runner.run(agent, "Hello?", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.MODEL_UNAVAILABLE);
        assertThat(run.answer()).isEmpty();
    }

    @Test
    void anEmptyAnswerIsNotAnAnswer() {
        model.answers("  ");

        assertThat(runner.run(agent, "Hello?", AgentListener.NONE).stop()).isEqualTo(Stop.NOT_ANSWERED);
    }

    @Test
    void noRunWithoutASignedInProfile() {
        signedIn = null;

        assertThatThrownBy(() -> runner.run(agent, "Hello?", AgentListener.NONE))
                .isInstanceOf(IllegalStateException.class);
        assertThat(model.prompts()).isEmpty();
    }

    @Test
    void onlyTheProfileThatStartedARunMayResumeIt() {
        model.callsTools(send);
        AgentRun paused = runner.run(agent, "Email the landlord.", AgentListener.NONE);
        signedIn = "alex";

        assertThatThrownBy(() -> runner.resume(paused, Approval.yes(), AgentListener.NONE))
                .isInstanceOf(IllegalStateException.class);
        assertThat(toolsRan).isEmpty();
    }

    @Test
    void toolsSeeTheCallersProfileBindingAndNoneWhenItHadNone() {
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        ToolCallback probe = new ToolCallback() {
            private final ToolDefinition definition = ToolDefinition.builder().name("probe").description("probe")
                    .inputSchema("{\"type\":\"object\",\"properties\":{}}").build();

            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                seen.add(String.valueOf(ProfileContext.get()));
                return "\"ok\"";
            }
        };
        Agent probing = Agent.named("x.probe").instructions("Probe.")
                .tools(ToolCallbackProvider.from(probe)).freeToUse("probe").build();

        model.callsTools(call("p1", "probe", "{}")).answers("desktop");
        runner.run(probing, "Go.", AgentListener.NONE);
        model.callsTools(call("p2", "probe", "{}")).answers("remote");
        ProfileContext.runAs("sam", () -> runner.run(probing, "Go.", AgentListener.NONE));

        assertThat(seen).as("a desktop run must not look remote").containsExactly("null", "sam");
    }

    @Test
    void anAgentCantListAToolItIsntOfferedAsFree() {
        assertThatThrownBy(() -> Agent.named("x.y").instructions("Do it.")
                .tools(ToolCallbackProvider.from(readNote)).freeToUse("sendEmail").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sendEmail");
    }

    @Test
    void anAgentMustFitThePromptBudget() {
        String tooLong = "x".repeat(ToolPromptBudget.DEFAULT_MAX_CHARS + 1);

        assertThatThrownBy(() -> Agent.named("x.y").instructions(tooLong).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Optional.of(Agent.named("x.y").instructions("Fits.").build())).isPresent();
    }

    private ToolCallback tool(String name, String result) {
        ToolDefinition definition = ToolDefinition.builder().name(name).description(name)
                .inputSchema("{\"type\":\"object\",\"properties\":{}}").build();
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                toolsRan.add(name);
                return "\"" + result + "\"";
            }
        };
    }
}
