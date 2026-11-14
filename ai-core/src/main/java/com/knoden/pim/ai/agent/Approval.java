package com.knoden.pim.ai.agent;

/**
 * The user's answer to a run waiting for approval. It covers exactly the calls the run waits for
 * ({@link AgentRun#pending()}); a later call, even of the same tool, asks again.
 */
public record Approval(boolean approved) {

    public static Approval yes() {
        return new Approval(true);
    }

    public static Approval no() {
        return new Approval(false);
    }
}
