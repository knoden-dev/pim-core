package com.knoden.pim.ai.agent;

import com.knoden.pim.events.messages.AgentMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * How one run of an agent went, so far. A run that stopped with {@link Stop#NEEDS_APPROVAL} names
 * the {@link #pending()} calls to show the user, and goes on with
 * {@link AgentRunner#resume(AgentRun, Approval, AgentListener)}; it belongs to the profile that
 * started it.
 */
public final class AgentRun {

    /** How a run ended. */
    public enum Stop {
        /** The model answered; see {@link #answer()}. */
        ANSWERED,
        /** A tool call waits for the user; see {@link #pending()}. */
        NEEDS_APPROVAL,
        /** The run used up its tool calls before answering. */
        STEP_LIMIT,
        /** The run took longer than the agent's timeout. */
        TIMEOUT,
        /** The model ended without an answer. */
        NOT_ANSWERED,
        /** The model couldn't be reached or failed. */
        MODEL_UNAVAILABLE
    }

    /** One tool call the model asked for, and whether it ran (false: the user declined it). */
    public record ToolStep(String tool, boolean ran) {}

    /** A tool call waiting for the user's decision, as the approval popup should show it. */
    public record PendingCall(String tool, String arguments) {}

    private final Agent agent;
    private final String profileId;
    private final Stop stop;
    private final String answer;
    private final List<ToolStep> steps;
    private final Duration took;
    private final boolean approvalAsked;
    private final ApprovalNeeded paused;
    private final Set<ToolCall> approved;
    private final Set<ToolCall> declined;

    AgentRun(Agent agent, String profileId, Stop stop, String answer, List<ToolStep> steps, Duration took,
             boolean approvalAsked, ApprovalNeeded paused, Set<ToolCall> approved, Set<ToolCall> declined) {
        this.agent = agent;
        this.profileId = profileId;
        this.stop = stop;
        this.answer = answer;
        this.steps = List.copyOf(steps);
        this.took = took;
        this.approvalAsked = approvalAsked;
        this.paused = paused;
        this.approved = Set.copyOf(approved);
        this.declined = Set.copyOf(declined);
    }

    public String agentId() {
        return agent.id();
    }

    public String profileId() {
        return profileId;
    }

    public Stop stop() {
        return stop;
    }

    /** The model's answer when {@link #stop()} is {@link Stop#ANSWERED}, otherwise empty text. */
    public String answer() {
        return answer;
    }

    /** Every tool call of the run so far, in order. */
    public List<ToolStep> steps() {
        return steps;
    }

    /** Time the run spent working so far, not counting waits for the user. */
    public Duration took() {
        return took;
    }

    /** The calls waiting for the user; empty unless {@link Stop#NEEDS_APPROVAL}. */
    public List<PendingCall> pending() {
        return paused == null ? List.of()
                : paused.waiting().stream().map(call -> new PendingCall(call.name(), call.arguments())).toList();
    }

    /**
     * The audit record of a finished run that asked the user for approval, for the app's Messenger
     * to publish; empty while the run waits, and for runs that never asked.
     */
    public Optional<AgentMessage.RunFinished> auditRecord() {
        if (stop == Stop.NEEDS_APPROVAL || !approvalAsked) return Optional.empty();
        return Optional.of(new AgentMessage.RunFinished(agent.id(), profileId, stop.name(),
                steps.stream().filter(ToolStep::ran).map(ToolStep::tool).toList(),
                steps.stream().filter(step -> !step.ran()).map(ToolStep::tool).toList()));
    }

    Agent agent() {
        return agent;
    }

    boolean approvalAsked() {
        return approvalAsked;
    }

    ApprovalNeeded paused() {
        return paused;
    }

    Set<ToolCall> approved() {
        return approved;
    }

    Set<ToolCall> declined() {
        return declined;
    }
}
