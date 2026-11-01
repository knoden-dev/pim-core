package com.knoden.pim.ai.tools;

import org.springframework.ai.tool.ToolCallbackProvider;

/**
 * Tools an edition offers the assistant in general chat (no app context) - web search, a user's own
 * MCP servers - each with the guidance the model needs to use them well. Every bean of this type is
 * wired into general chat (those that {@linkplain #reachesOutside() reach outside PIM} only for
 * questions about the world); pim-core itself declares none, since tools that reach the network stay
 * out of core (an edition's opt-in module provides them).
 *
 * <p>Distinct from an app's own {@code <context>ToolCallbackProvider}, which is only offered inside
 * that app's context.
 */
public interface GeneralChatTools {

    /** The tools themselves. Built once at startup, not per call. */
    ToolCallbackProvider provider();

    /**
     * Instructions added to the general chat's system prompt while these tools are offered: when to
     * use them, when not to, and what to tell the user if they fail. Blank for none. Keep it short:
     * system prompt and tool definitions together past roughly 3,000 tokens make local models drop
     * tool calls.
     */
    String guidance();

    /**
     * Whether these tools are also offered inside an app's context, next to that app's own tools.
     * Only for read-only tools that are safe anywhere (web search); false by default.
     */
    default boolean offeredInAppContexts() {
        return false;
    }

    /**
     * Whether these tools leave PIM (a web search, an MCP server). Those are offered only for
     * questions about the world; tools that stay inside, such as a search of the user's own
     * documents, are offered for the questions kept inside PIM too, which they exist for.
     */
    default boolean reachesOutside() {
        return true;
    }

    /**
     * Whether these tools can be used right now - their backend is running. Asked on every chat
     * turn, so cache anything slow. While false, neither the tools nor their guidance reach the
     * model: a tool it can't use made it tell the user the search had failed, every time.
     */
    default boolean available() {
        return true;
    }
}
