package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.agent.AgentRun.PendingCall;
import com.knoden.pim.ai.agent.AgentRun.Stop;
import com.knoden.pim.ai.tools.KindedToolCallbackProvider;
import com.knoden.pim.ai.tools.ToolKind;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.knoden.pim.ai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Skills users write, run as agents: what they may do follows the tools' kinds and the user's grants. */
class UserSkillAgentsTest {

    private final List<String> toolsRan = Collections.synchronizedList(new ArrayList<>());
    private final ScriptedChatModel model = new ScriptedChatModel();
    private final CurrentProfile profile = () -> "sam";
    private final DefaultAgentRunner runner = new DefaultAgentRunner(model, profile);

    private final KindedToolCallbackProvider offered = KindedToolCallbackProvider.of(
            ToolCallbackProvider.from(tool("searchNotes"), tool("searchWeb"), tool("saveNote"), tool("sendMail"),
                    tool("unkinded")),
            Map.of("searchNotes", ToolKind.READ_MINE, "searchWeb", ToolKind.READ_OTHERS,
                    "saveNote", ToolKind.CHANGE, "sendMail", ToolKind.SEND));

    private final Agent skill = UserSkillAgents.build("skills.landlord", "Write as I do to my landlord.",
            List.of(offered), Set.of("searchNotes", "searchWeb", "saveNote", "sendMail"), Set.of("saveNote"));

    private final ToolCall web = call("w", "searchWeb", "{}");
    private final ToolCall save = call("s", "saveNote", "{\"text\":\"letter\"}");
    private final ToolCall mail = call("m", "sendMail", "{\"to\":\"landlord\",\"body\":\"...\"}");

    @Test
    void aSkillGetsOnlyItsGrantedTools_readsFree_changesAsAllowed_sendNever() {
        assertThat(Arrays.stream(skill.toolCallbacks()).map(tool -> tool.getToolDefinition().name()))
                .containsExactlyInAnyOrder("searchNotes", "searchWeb", "saveNote", "sendMail");
        assertThat(skill.freeToUse()).containsExactlyInAnyOrder("searchNotes", "searchWeb", "saveNote");
        assertThat(skill.instructions()).startsWith(UserSkillAgents.RULES).endsWith("Write as I do to my landlord.");
        assertThat(skill.kindOf("sendMail")).contains(ToolKind.SEND);

        Agent careful = UserSkillAgents.build("skills.careful", "Read only.", List.of(offered),
                Set.of("searchNotes", "saveNote"), Set.of());
        assertThat(careful.freeToUse()).containsExactly("searchNotes");
    }

    @Test
    void whatCantBeGranted_isRefused() {
        assertThatThrownBy(() -> UserSkillAgents.build("s.x", "Go.", List.of(offered), Set.of("unkinded"), Set.of()))
                .hasMessageContaining("have no kind: [unkinded]");
        assertThatThrownBy(() -> UserSkillAgents.build("s.x", "Go.", List.of(offered), Set.of("runShell"), Set.of()))
                .hasMessageContaining("aren't offered: [runShell]");
        assertThatThrownBy(() -> UserSkillAgents.build("s.x", "Go.", List.of(offered), Set.of("sendMail"), Set.of("sendMail")))
                .hasMessageContaining("only granted change tools, not: [sendMail]");
        assertThatThrownBy(() -> UserSkillAgents.build("s.x", "Go.", List.of(offered), Set.of(), Set.of("saveNote")))
                .hasMessageContaining("not: [saveNote]");
        assertThatThrownBy(() -> UserSkillAgents.build("s.x", "x".repeat(com.knoden.pim.ai.tools.ToolPromptBudget.DEFAULT_MAX_CHARS), List.of(offered), Set.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSendTool_isNeverFreeToUse_evenForAnAppsOwnAgent() {
        assertThatThrownBy(() -> Agent.named("x.mail").instructions("Mail.").tools(offered).freeToUse("sendMail").build())
                .hasMessageContaining("always ask: [sendMail]");
    }

    @Test
    void aChangeAllowedFreely_runsWithoutAsking_whileNothingOfOthersWasRead() {
        model.callsTools(save).answers("Saved.");

        AgentRun run = runner.run(skill, "Save my letter.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(toolsRan).containsExactly("saveNote");
    }

    @Test
    void afterReadingOthersText_aChangeAsks_evenOneAllowedFreely() {
        model.callsTools(web).callsTools(save);

        AgentRun run = runner.run(skill, "Look up the rent law and save a note.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.NEEDS_APPROVAL);
        assertThat(run.pending()).containsExactly(new PendingCall("saveNote", "{\"text\":\"letter\"}"));
        assertThat(toolsRan).containsExactly("searchWeb");
    }

    @Test
    void aChangeAskedBesideTheRead_wasAskedWithoutItsText_andRuns() {
        model.callsTools(web, save).answers("Done.");

        AgentRun run = runner.run(skill, "Look it up and save my letter.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(toolsRan).containsExactly("searchWeb", "saveNote");
    }

    @Test
    void theRunRemembersOthersTextAcrossAPause() {
        model.callsTools(web).callsTools(mail).callsTools(save).answers("Done.");
        AgentRun first = runner.run(skill, "Look it up, mail the landlord, save a note.", AgentListener.NONE);
        assertThat(first.pending()).extracting(PendingCall::tool).containsExactly("sendMail");

        AgentRun second = runner.resume(first, Approval.yes(), AgentListener.NONE);

        assertThat(second.stop()).isEqualTo(Stop.NEEDS_APPROVAL);
        assertThat(second.pending()).extracting(PendingCall::tool).containsExactly("saveNote");
        assertThat(toolsRan).containsExactly("searchWeb", "sendMail");
    }

    @Test
    void readingMyOwnData_doesntMakeChangesAsk() {
        model.callsTools(call("n", "searchNotes", "{}")).callsTools(save).answers("Saved.");

        AgentRun run = runner.run(skill, "Find my note and save a letter.", AgentListener.NONE);

        assertThat(run.stop()).isEqualTo(Stop.ANSWERED);
        assertThat(toolsRan).containsExactly("searchNotes", "saveNote");
    }

    @Test
    void kindsMustNameOfferedTools() {
        assertThatThrownBy(() -> KindedToolCallbackProvider.of(ToolCallbackProvider.from(tool("a")),
                Map.of("b", ToolKind.READ_MINE))).hasMessageContaining("[b]");
    }

    private ToolCallback tool(String name) {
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
                return "\"ok\"";
            }
        };
    }
}
