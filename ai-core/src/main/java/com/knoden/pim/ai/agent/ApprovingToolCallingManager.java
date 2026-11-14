package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.agent.AgentRun.ToolStep;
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
 * <p>It sits inside Spring AI's own tool loop ({@code ToolCallingAdvisor}) and leaves running the
 * tools, and counting them against the call limit, to Spring's manager it wraps. Decisions match a
 * call by its whole {@link ToolCall} (id, name and arguments), since local models' tool calls
 * don't always carry a usable id. One instance serves one stretch of one run.
 */
final class ApprovingToolCallingManager implements ToolCallingManager {

    static final String DECLINED = "The user declined this tool call. Don't ask for it again; answer without it.";

    private final ToolCallingManager delegate;
    private final Set<String> freeToUse;
    private final Set<ToolCall> approved;
    private final Set<ToolCall> declined;
    private final AgentListener listener;
    private final List<ToolStep> steps = new ArrayList<>();

    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse) {
        this(delegate, freeToUse, Set.of(), Set.of(), AgentListener.NONE);
    }

    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse,
                                Set<ToolCall> approved, Set<ToolCall> declined, AgentListener listener) {
        this.delegate = delegate;
        this.freeToUse = Set.copyOf(freeToUse);
        this.approved = Set.copyOf(approved);
        this.declined = Set.copyOf(declined);
        this.listener = listener;
    }

    /** The same manager, also knowing the user's answer on the calls a pause waited for. */
    ApprovingToolCallingManager deciding(Set<ToolCall> approvedCalls, Set<ToolCall> declinedCalls) {
        Set<ToolCall> allApproved = new HashSet<>(approved);
        allApproved.addAll(approvedCalls);
        Set<ToolCall> allDeclined = new HashSet<>(declined);
        allDeclined.addAll(declinedCalls);
        return new ApprovingToolCallingManager(delegate, freeToUse, allApproved, allDeclined, listener);
    }

    /** The calls this manager handled, in order: those that ran and those declined. */
    List<ToolStep> steps() {
        return List.copyOf(steps);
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
            runs.forEach(call -> listener.toolRunning(call.name()));
            AssistantMessage onlyRuns = asked.mutate().toolCalls(runs).build();
            ToolExecutionResult ran = delegate.executeToolCalls(prompt,
                    ChatResponse.builder().generations(List.of(new Generation(onlyRuns))).build());
            List<ToolResponse> responses = ((ToolResponseMessage) ran.conversationHistory().getLast()).getResponses();
            // The delegate answers the calls in the order it was given them.
            for (int i = 0; i < runs.size(); i++) answered.put(runs.get(i), responses.get(i));
        }

        List<ToolResponse> inOrder = new ArrayList<>();
        for (ToolCall call : asked.getToolCalls()) {
            ToolResponse response = answered.get(call);
            steps.add(new ToolStep(call.name(), response != null));
            inOrder.add(response != null ? response : new ToolResponse(call.id(), call.name(), DECLINED));
        }
        List<Message> history = new ArrayList<>(prompt.getInstructions());
        history.add(asked);
        history.add(ToolResponseMessage.builder().responses(inOrder).build());
        return ToolExecutionResult.builder().conversationHistory(history).build();
    }

    private boolean mayRun(ToolCall call) {
        return freeToUse.contains(call.name()) || approved.contains(call);
    }
}
