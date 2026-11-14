package com.knoden.pim.ai.agent;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;

import java.io.Serial;
import java.util.List;

/**
 * An agent stopped before a tool call that needs the user's approval. Nothing of that round ran:
 * the turn so far ({@link #historyBefore()} and the model's {@link #asked()} message) is all a
 * resume needs, together with the user's decision on each of {@link #waiting()}.
 *
 * <p>It is thrown, not returned, because Spring AI's tool loop only stops early when its
 * {@code ToolCallingManager} throws; the runner catches it right above that loop.
 */
public final class ApprovalNeeded extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    // Transient: this never leaves the JVM; it only carries the paused turn up to the runner.
    private final transient List<Message> historyBefore;
    private final transient AssistantMessage asked;
    private final transient List<AssistantMessage.ToolCall> waiting;

    ApprovalNeeded(List<Message> historyBefore, AssistantMessage asked, List<AssistantMessage.ToolCall> waiting) {
        super("A tool call needs the user's approval", null, false, false);
        this.historyBefore = List.copyOf(historyBefore);
        this.asked = asked;
        this.waiting = List.copyOf(waiting);
    }

    /** The turn's messages before the model asked for the tools. */
    public List<Message> historyBefore() {
        return historyBefore;
    }

    /** The model's message asking for this round's tool calls, all of them. */
    public AssistantMessage asked() {
        return asked;
    }

    /** The calls of that round that need a decision; the round's free calls are not among them. */
    public List<AssistantMessage.ToolCall> waiting() {
        return waiting;
    }
}
