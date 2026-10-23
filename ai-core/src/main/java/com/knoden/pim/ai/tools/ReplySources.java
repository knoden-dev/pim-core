package com.knoden.pim.ai.tools;

import org.springframework.ai.chat.model.ToolContext;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The sources a chat turn's tools read from, so the reply can name them whatever the model writes.
 * A local model given passages labeled with their source often drops the labels; a reply built on a
 * user's documents must still say where it came from. The orchestrator creates one per turn and
 * passes it to every tool through Spring AI's {@link ToolContext}; a tool that returns citable
 * material calls {@link #record(ToolContext, String)} with each source it returned, and the
 * orchestrator appends them to the reply ({@link #appendTo(String)}).
 *
 * <p>Only what a tool actually returned to the model is listed - never a guess at what the model
 * used - so the line reads "Sources:" for the material the answer was given. The orchestrator adds
 * the citations of recalled memories the same way (see MemoryDocument.FIELD_CITATION).
 */
public final class ReplySources {

    /** The {@link ToolContext} key under which a turn's collector travels. */
    public static final String TOOL_CONTEXT_KEY = "pim.replySources";

    private final Set<String> sources = new LinkedHashSet<>();

    /**
     * Records a source on the turn's collector, if the tool was called with one (a tool invoked
     * outside a PIM chat turn - a test, another client - simply has none).
     */
    public static void record(ToolContext toolContext, String source) {
        if (toolContext != null && source != null && !source.isBlank()
                && toolContext.getContext().get(TOOL_CONTEXT_KEY) instanceof ReplySources collector) {
            collector.add(source);
        }
    }

    /** Tools may run concurrently within one turn. */
    public synchronized void add(String source) {
        sources.add(source.strip());
    }

    public synchronized List<String> list() {
        return new ArrayList<>(sources);
    }

    /** The reply with a trailing "Sources:" line, or unchanged when no tool recorded any source
     * or the reply is blank (there is no answer to attribute). */
    public String appendTo(String reply) {
        List<String> recorded = list();
        if (recorded.isEmpty() || reply == null || reply.isBlank()) {
            return reply;
        }
        return reply.stripTrailing() + "\n\nSources: " + String.join("; ", recorded);
    }
}
