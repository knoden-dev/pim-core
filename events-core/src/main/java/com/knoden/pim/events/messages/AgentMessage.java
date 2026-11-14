package com.knoden.pim.events.messages;

import java.util.List;

/**
 * What agents did, for editions that audit it. An app's Messenger publishes {@link RunFinished}
 * when an agent run of its ends after asking the user to approve a tool, so that an edition with an
 * audit log can record who allowed or refused what. Never carries content: no task, answer, tool
 * arguments or tool results. Nothing answers it.
 * <p>
 * Server-side only: not client-sendable.
 */
public sealed interface AgentMessage extends EventMessage permits AgentMessage.RunFinished {

    /**
     * A run ended.
     *
     * @param agentId      the agent's stable name, such as {@code documents.compare}
     * @param profileId    whose run it was
     * @param stop         how it ended: {@code ANSWERED}, {@code STEP_LIMIT}, ...
     * @param toolsRun     the tools that ran, one entry per call, in order
     * @param toolsDeclined the tools the user refused, one entry per call, in order
     */
    record RunFinished(String agentId, String profileId, String stop, List<String> toolsRun,
                       List<String> toolsDeclined) implements AgentMessage {
        public RunFinished {
            toolsRun = List.copyOf(toolsRun);
            toolsDeclined = List.copyOf(toolsDeclined);
        }
    }
}
