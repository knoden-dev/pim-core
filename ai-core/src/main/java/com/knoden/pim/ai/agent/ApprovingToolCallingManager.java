package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.agent.AgentRun.ToolStep;
import com.knoden.pim.ai.tools.ToolKind;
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
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Runs the tool calls a model asks for, but only those that may run without asking: tools the
 * agent lists as free to use, and calls the user approved. When any call of a round still needs a
 * decision, none of that round runs and {@link ApprovalNeeded} carries the turn to the runner.
 * A declined call doesn't run either; the model is told so in its place. Tools with a
 * {@link ToolKind} follow its rules too: once a tool reading someone else's text has run, tools that
 * change or send something ask, even those free to use.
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
    private final Function<String, Optional<ToolKind>> kinds;
    private final List<ToolStep> steps = new ArrayList<>();
    // Set once a READ_OTHERS tool has run in this run; from then on CHANGE tools ask. One run's
    // stretch works on one thread, but Spring's loop and resume() may hand it over between threads.
    private volatile boolean othersRead;

    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse) {
        this(delegate, freeToUse, Set.of(), Set.of(), AgentListener.NONE);
    }

    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse,
                                Set<ToolCall> approved, Set<ToolCall> declined, AgentListener listener) {
        this(delegate, freeToUse, approved, declined, listener, name -> Optional.empty(), false);
    }

    /**
     * @param kinds      the kind of each tool, by name (see {@link Agent#kindOf(String)})
     * @param othersRead whether the run already read someone else's text before this stretch
     */
    ApprovingToolCallingManager(ToolCallingManager delegate, Set<String> freeToUse,
                                Set<ToolCall> approved, Set<ToolCall> declined, AgentListener listener,
                                Function<String, Optional<ToolKind>> kinds, boolean othersRead) {
        this.kinds = kinds;
        this.othersRead = othersRead;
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
        return new ApprovingToolCallingManager(delegate, freeToUse, allApproved, allDeclined, listener, kinds, othersRead);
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
            // Read in this round, the text reaches the model only with the next one: the change
            // calls asked beside it were asked without it.
            if (runs.stream().anyMatch(call -> kinds.apply(call.name()).map(ToolKind::readsOthers).orElse(false))) {
                othersRead = true;
            }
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

    /** Whether a READ_OTHERS tool has run in this run so far. */
    boolean othersRead() {
        return othersRead;
    }

    private boolean mayRun(ToolCall call) {
        if (approved.contains(call)) return true;
        if (!freeToUse.contains(call.name())) return false;
        Optional<ToolKind> kind = kinds.apply(call.name());
        if (kind.isEmpty()) return true;
        return kind.get().mayBeFree() && !(othersRead && kind.get().asksAfterOthersRead());
    }
}
