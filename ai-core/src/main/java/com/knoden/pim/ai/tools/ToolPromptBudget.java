package com.knoden.pim.ai.tools;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Keeps what a chat turn offers the model under the size at which local models stop calling tools.
 * <p>
 * Found live 2026-09-25 in PIM (mistral-nemo, measured across every app context): past roughly
 * 3,000-3,200 prompt tokens of system prompt and tool definitions together, the model writes its
 * tool call without the marker Ollama looks for, and Ollama silently drops it: an empty answer, no
 * tool run, no warning. Measured in characters (about 5 per token for these prompts), the largest
 * context passed 30 of 30 at 14,969 characters and failed 2-3 in 5 at about 16,500, hence the
 * default budget of {@value #DEFAULT_MAX_CHARS} characters.
 * <p>
 * What counts is the system prompt without the conversation's history (as measured then) plus every
 * offered tool's name, description and input schema, plus the guidance each general tool adds.
 * Required tools (an app's own) always stay; optional ones (general tools such as web search or a
 * user's MCP servers) are added cheapest first while they fit, and the rest are left out of that
 * turn, logged by the caller. So one large MCP server can't silence the assistant, and an app with
 * many tools is caught by its own tests rather than in front of a person.
 */
public final class ToolPromptBudget {

    /** The measured ceiling for the default local model, with a small margin; see the class comment. */
    public static final int DEFAULT_MAX_CHARS = 15_200;

    private final int maxChars;

    public ToolPromptBudget(int maxChars) {
        if (maxChars <= 0) {
            throw new IllegalArgumentException("The tool prompt budget must be positive: " + maxChars);
        }
        this.maxChars = maxChars;
    }

    public int maxChars() {
        return maxChars;
    }

    /**
     * The optional items that fit beside {@code requiredChars}, in their original order.
     *
     * @param requiredChars what is offered regardless: the system prompt and any required tools
     * @param optional      candidates, in the order they should be offered in
     * @param cost          each candidate's characters (its tool definitions and guidance)
     */
    public <T> List<T> fit(int requiredChars, List<T> optional, ToIntFunction<T> cost) {
        List<T> cheapestFirst = new ArrayList<>(optional);
        cheapestFirst.sort(Comparator.comparingInt(cost));
        List<T> kept = new ArrayList<>();
        int used = requiredChars;
        for (T candidate : cheapestFirst) {
            int chars = cost.applyAsInt(candidate);
            if (used + chars <= maxChars) {
                kept.add(candidate);
                used += chars;
            }
        }
        return optional.stream().filter(kept::contains).toList();
    }

    /** The characters a provider's tool definitions add to the prompt: names, descriptions, schemas. */
    public static int definitionChars(ToolCallbackProvider provider) {
        ToolCallback[] callbacks = provider.getToolCallbacks();
        if (callbacks == null) {
            return 0;
        }
        return Arrays.stream(callbacks)
                .map(ToolCallback::getToolDefinition)
                .mapToInt(ToolPromptBudget::characters)
                .sum();
    }

    private static int characters(ToolDefinition definition) {
        return length(definition.name()) + length(definition.description()) + length(definition.inputSchema());
    }

    private static int length(String text) {
        return text == null ? 0 : text.length();
    }
}
