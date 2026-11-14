package com.knoden.pim.ai.agent;

/**
 * Runs agents for the signed-in profile. A Worker: it never touches the event bus; the app's
 * Messenger calls it and publishes what comes back (including {@link AgentRun#auditRecord()}).
 * Both methods block until the run answers, stops, or waits for the user.
 */
public interface AgentRunner {

    /** Starts {@code agent} on {@code task}. Fails when no profile is signed in. */
    AgentRun run(Agent agent, String task, AgentListener listener);

    /**
     * Goes on with a run that waits for approval, with the user's answer on its pending calls.
     * Only the profile that started the run may resume it.
     */
    AgentRun resume(AgentRun paused, Approval approval, AgentListener listener);
}
