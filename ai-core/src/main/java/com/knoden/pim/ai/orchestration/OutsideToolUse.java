package com.knoden.pim.ai.orchestration;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Whether one chat turn's model called a tool that reaches outside PIM (a web search, an MCP
 * server). A question the lookups couldn't answer is marked unanswered before the model runs, so
 * the edition can offer another source; when such a tool then found the answer, that offer sat
 * above a correct reply ("PIM couldn't find this", over an MCP server's right answer, 2026-11-11).
 */
final class OutsideToolUse {

    /** A reply that says it couldn't find the answer, as the unanswered note asks it to begin. */
    private static final Pattern NOT_FOUND = Pattern.compile(
            "\\b(couldn't|could not|can't|cannot|wasn't able to|was not able to|unable to|didn't|did not|failed to)"
                    + "\\b[^.!?\\n]{0,40}?\\b(find|locate)\\b|\\bno (results|information)\\b",
            Pattern.CASE_INSENSITIVE);

    /** How far into the reply that is looked for: the note asks for it first. */
    private static final int OPENING = 300;

    private final AtomicBoolean used = new AtomicBoolean();

    /** {@code provider}'s tools, each noting here when it's called. */
    ToolCallbackProvider watching(ToolCallbackProvider provider) {
        return () -> Arrays.stream(provider.getToolCallbacks())
                .map(callback -> (ToolCallback) new Watched(callback))
                .toArray(ToolCallback[]::new);
    }

    boolean used() {
        return used.get();
    }

    /** Whether {@code reply} found the answer with such a tool: one was called and the reply doesn't say it failed. */
    boolean answered(String reply) {
        return used() && reply != null && !reply.isBlank()
                && !NOT_FOUND.matcher(reply.substring(0, Math.min(reply.length(), OPENING))).find();
    }

    private final class Watched implements ToolCallback {
        private final ToolCallback delegate;

        Watched(ToolCallback delegate) {
            this.delegate = delegate;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String toolInput) {
            used.set(true);
            return delegate.call(toolInput);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            used.set(true);
            return delegate.call(toolInput, toolContext);
        }
    }
}
