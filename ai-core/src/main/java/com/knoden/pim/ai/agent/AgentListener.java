package com.knoden.pim.ai.agent;

/**
 * Hears about a run while it works, so an app can tell the user what is happening ("Reading
 * lease..."). Called on the run's own thread, right before a tool runs.
 */
@FunctionalInterface
public interface AgentListener {

    AgentListener NONE = tool -> { };

    void toolRunning(String tool);
}
