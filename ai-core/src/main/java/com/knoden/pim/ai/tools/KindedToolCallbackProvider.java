package com.knoden.pim.ai.tools;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tools that say what each of them can do: the {@link ToolKind}s an agent's approvals follow. An
 * app makes its {@code <context>ToolCallbackProvider} bean one of these to let its tools be granted
 * to skills users write; a tool it gives no kind can't be.
 */
public interface KindedToolCallbackProvider extends ToolCallbackProvider {

    /** The kind of this provider's tool {@code toolName}; empty for a tool it doesn't kind or hold. */
    Optional<ToolKind> kindOf(String toolName);

    /**
     * {@code tools} with the given kinds, by tool name. Every kind must name one of the tools;
     * a tool left out has no kind.
     */
    static KindedToolCallbackProvider of(ToolCallbackProvider tools, Map<String, ToolKind> kinds) {
        ToolCallback[] callbacks = tools.getToolCallbacks();
        Set<String> names = Arrays.stream(callbacks).map(callback -> callback.getToolDefinition().name())
                .collect(Collectors.toSet());
        if (!names.containsAll(kinds.keySet())) {
            throw new IllegalArgumentException("Kinds given for tools that aren't offered: "
                    + kinds.keySet().stream().filter(name -> !names.contains(name)).sorted().toList());
        }
        Map<String, ToolKind> copied = Map.copyOf(kinds);
        return new KindedToolCallbackProvider() {
            @Override
            public ToolCallback[] getToolCallbacks() {
                return callbacks.clone();
            }

            @Override
            public Optional<ToolKind> kindOf(String toolName) {
                return Optional.ofNullable(copied.get(toolName));
            }
        };
    }
}
