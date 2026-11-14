package com.knoden.pim.ai.agent;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs the tool calls a model asks for, but only those that may run without asking: tools the
 * agent lists as free to use, and calls the user approved. When any call of a round still needs a
 * decision, none of that round runs and {@link ApprovalNeeded} carries the turn to the runner.
 * A declined call doesn't run either; the model is told so in its place.
 *
 * <p>Decisions match a call by its whole {@link ToolCall} (id, name and arguments), since local
 * models' tool calls don't always carry a usable id.
 */
final class ApprovingToolCallingManager implements ToolCallingManager {

    static final String DECLINED = "The user declined this tool call. Don't ask for it again; answer without it.";

    private final ToolCallingManager delegate;
    private final Set<String> freeToUse;
    private final Set<ToolCall> approved;
    private final Set<ToolCall> declined;

    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse) {
        this(delegate, freeToUse, Set.of(), Set.of());
    }

    private ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse,
                                        Set<ToolCall> approved, Set<ToolCall> declined) {
        this.delegate = delegate;
        this.freeToUse = Set.copyOf(freeToUse);
        this.approved = Set.copyOf(approved);
        this.declined = Set.copyOf(declined);
    }

    /** The same manager, also knowing the user's answer on the calls a pause waited for. */
    ApprovingToolCallingManager deciding(Set<ToolCall> approvedCalls, Set<ToolCall> declinedCalls) {
        Set<ToolCall> allApproved = new HashSet<>(approved);
        allApproved.addAll(approvedCalls);
        Set<ToolCall> allDeclined = new HashSet<>(declined);
        allDeclined.addAll(declinedCalls);
        return new ApprovingToolCallingManager(delegate, freeToUse, allApproved, allDeclined);
    }

    @Override
    public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions chatOptions) {
        return delegate.resolveToolDefinitions(chatOptions);
    }

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse chatResponse) {
        AssistantMessage asked = chatResponse.getResults().stream()
                .map(Generation::getOutput)
                .filter(AssistantMessage::hasToolCalls)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No tool call requested by the chat model"));

        List<ToolCall> waiting = asked.getToolCalls().stream()
                .filter(call -> !mayRun(call) && !declined.contains(call))
                .toList();
        if (!waiting.isEmpty()) throw new ApprovalNeeded(prompt.getInstructions(), asked, waiting);

        List<ToolCall> runs = asked.getToolCalls().stream().filter(this::mayRun).toList();
        Map<ToolCall, ToolResponse> answered = new HashMap<>();
        if (!runs.isEmpty()) {
            AssistantMessage onlyRuns = asked.mutate().toolCalls(runs).build();
            ToolExecutionResult ran = delegate.executeToolCalls(prompt,
                    ChatResponse.builder().generations(List.of(new Generation(onlyRuns))).build());
            List<ToolResponse> responses = ((ToolResponseMessage) ran.conversationHistory().getLast()).getResponses();
            // The delegate answers the calls in the order it was given them.
            for (int i = 0; i < runs.size(); i++) answered.put(runs.get(i), responses.get(i));
        }

        List<ToolResponse> inOrder = asked.getToolCalls().stream()
                .map(call -> answered.getOrDefault(call, new ToolResponse(call.id(), call.name(), DECLINED)))
                .toList();
        List<Message> history = new ArrayList<>(prompt.getInstructions());
        history.add(asked);
        history.add(ToolResponseMessage.builder().responses(inOrder).build());
        return ToolExecutionResult.builder().conversationHistory(history).build();
    }

    private boolean mayRun(ToolCall call) {
        return freeToUse.contains(call.name()) || approved.contains(call);
    }
}
