package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.tools.KindedToolCallbackProvider;
import com.knoden.pim.ai.tools.ToolKind;
import com.knoden.pim.ai.tools.ToolPromptBudget;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A task a model works through in steps, calling tools until it has an answer. Built once, at
 * startup; run with an {@link AgentRunner}. For PIM's own apps only: pimis can't declare agents
 * (yet), so this API can follow Spring AI's own agent support when that ships.
 *
 * <p>Only tools listed in {@code freeToUse} run without asking; any other tool pauses the run
 * until the user approves or declines that call. Tools with a {@link ToolKind} follow its rules on
 * top: a {@link ToolKind#SEND} tool is never free to use, and once a {@link ToolKind#READ_OTHERS}
 * tool has run, {@link ToolKind#CHANGE} tools ask too, for the rest of the run. The instructions and tool definitions together
 * must fit {@link ToolPromptBudget}, since none of it is ever trimmed.
 *
 * @param id           stable name for logs and run records: {@code <app>.<task>}
 * @param instructions the agent's system prompt
 * @param tools        the tools it is offered, every run
 * @param freeToUse    names of the tools it may run without asking
 * @param maxToolCalls tool calls allowed in one run, approvals included
 * @param timeout      the longest one stretch of a run may take (a pause for approval ends it)
 */
public record Agent(String id, String instructions, List<ToolCallbackProvider> tools, Set<String> freeToUse,
                    int maxToolCalls, Duration timeout) {

    public static final int DEFAULT_MAX_TOOL_CALLS = 6;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(3);

    public Agent {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("An agent needs an id");
        if (instructions == null || instructions.isBlank())
            throw new IllegalArgumentException("Agent " + id + " needs instructions");
        if (maxToolCalls < 1) throw new IllegalArgumentException("Agent " + id + " must allow at least one tool call");
        if (timeout == null || timeout.isZero() || timeout.isNegative())
            throw new IllegalArgumentException("Agent " + id + " needs a positive timeout");
        tools = List.copyOf(tools);
        freeToUse = Set.copyOf(freeToUse);

        Set<String> offered = tools.stream()
                .flatMap(provider -> Arrays.stream(provider.getToolCallbacks()))
                .map(callback -> callback.getToolDefinition().name())
                .collect(Collectors.toSet());
        Set<String> unknown = new HashSet<>(freeToUse);
        unknown.removeAll(offered);
        if (!unknown.isEmpty())
            throw new IllegalArgumentException("Agent " + id + " lists tools it isn't offered as free to use: " + unknown);
        List<ToolCallbackProvider> offeredTools = tools;
        List<String> neverFree = freeToUse.stream()
                .filter(name -> kindOf(offeredTools, name).map(kind -> !kind.mayBeFree()).orElse(false))
                .sorted().toList();
        if (!neverFree.isEmpty())
            throw new IllegalArgumentException("Agent " + id + " lists tools as free to use that always ask: " + neverFree);

        int chars = instructions.length() + tools.stream().mapToInt(ToolPromptBudget::definitionChars).sum();
        if (chars > ToolPromptBudget.DEFAULT_MAX_CHARS)
            throw new IllegalArgumentException("Agent " + id + " needs " + chars + " characters of instructions and tools; "
                    + "local models stop calling tools past " + ToolPromptBudget.DEFAULT_MAX_CHARS);
    }

    public static Builder named(String id) {
        return new Builder(id);
    }

    /**
     * The kind of the agent's tool {@code toolName}, as its {@link KindedToolCallbackProvider} says;
     * empty for a tool without one.
     */
    public Optional<ToolKind> kindOf(String toolName) {
        return kindOf(tools, toolName);
    }

    private static Optional<ToolKind> kindOf(List<ToolCallbackProvider> tools, String toolName) {
        return tools.stream()
                .filter(KindedToolCallbackProvider.class::isInstance)
                .map(provider -> ((KindedToolCallbackProvider) provider).kindOf(toolName))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /** All tool callbacks of the agent's providers. */
    ToolCallback[] toolCallbacks() {
        return tools.stream().flatMap(provider -> Arrays.stream(provider.getToolCallbacks())).toArray(ToolCallback[]::new);
    }

    public static final class Builder {
        private final String id;
        private String instructions;
        private List<ToolCallbackProvider> tools = List.of();
        private Set<String> freeToUse = Set.of();
        private int maxToolCalls = DEFAULT_MAX_TOOL_CALLS;
        private Duration timeout = DEFAULT_TIMEOUT;

        private Builder(String id) {
            this.id = id;
        }

        public Builder instructions(String instructions) {
            this.instructions = instructions;
            return this;
        }

        public Builder tools(ToolCallbackProvider... providers) {
            this.tools = List.of(providers);
            return this;
        }

        public Builder freeToUse(String... toolNames) {
            this.freeToUse = Set.of(toolNames);
            return this;
        }

        public Builder maxToolCalls(int maxToolCalls) {
            this.maxToolCalls = maxToolCalls;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public Agent build() {
            return new Agent(id, instructions, tools, freeToUse, maxToolCalls, timeout);
        }
    }
}
