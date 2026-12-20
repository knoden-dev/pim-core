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
     * Only for read-only tools that stay inside PIM (a search of the user's documents); false by
     * default. Tools that {@linkplain #reachesOutside() reach outside PIM} are never offered in an app,
     * whatever this says: the app's records are in that prompt, and text planted in them could have
     * such a tool carry them out.
     */
    default boolean offeredInAppContexts() {
        return false;
    }

    /**
     * Whether these tools leave PIM (a web search, an MCP server). Those are offered only for
     * questions about the world; tools that stay inside, such as a search of the user's own
     * documents, are offered for the questions kept inside PIM too, which they exist for. The two
     * kinds are never offered together in general chat: beside a tool that leaves PIM, the prompt
     * holds none of the user's own material, which text planted in it could have the tool carry out.
     */
    default boolean reachesOutside() {
        return true;
    }

    /**
     * Whether these tools are also offered on a turn that follows instructions an app added
     * ({@link com.knoden.pim.ai.orchestration.TurnInstructions}: a skill the user wrote, or copied from
     * someone else). The prompt holds the conversation, so such instructions could have a tool carry
     * what it says out of PIM, or change something, and asking the model not to enforces nothing.
     * By default only tools that stay inside PIM are; return false for any that can send, change or
     * delete, whatever {@link #reachesOutside()} says.
     */
    default boolean offeredWithTurnInstructions() {
        return !reachesOutside();
    }

    /**
     * Whether PIM already searches what these tools reach itself, through a
     * {@link com.knoden.pim.ai.routing.SavedSource} over the same material, for every question kept
     * inside PIM. Such tools are left out of those turns, their passages being in the prompt already:
     * offered the user's document search beside an MCP files server marked for questions about the
     * user, gemma4 searched the documents, got those passages again and stopped, never reaching the
     * server that held the answer (0 of 8, 2026-11-13). False by default.
     */
    default boolean searchedByPim() {
        return false;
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
