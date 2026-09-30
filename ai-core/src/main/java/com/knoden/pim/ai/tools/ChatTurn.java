package com.knoden.pim.ai.tools;

import org.springframework.ai.chat.model.ToolContext;

import java.util.Optional;

/**
 * What a tool can know about the chat turn that called it, passed through Spring AI's
 * {@link ToolContext}. A local model often calls a search tool with its own rewording of the
 * question - shaped by earlier turns rather than the one being asked - so a tool that searches can
 * also use the user's own words for this turn.
 */
public final class ChatTurn {

    /** The {@link ToolContext} key under which the user's input for the turn travels. */
    public static final String USER_INPUT_KEY = "pim.userInput";

    private ChatTurn() {
    }

    /** The user's own words for the turn that called the tool; empty outside a PIM chat turn. */
    public static Optional<String> userInput(ToolContext toolContext) {
        if (toolContext != null && toolContext.getContext().get(USER_INPUT_KEY) instanceof String input
                && !input.isBlank()) {
            return Optional.of(input);
        }
        return Optional.empty();
    }
}
