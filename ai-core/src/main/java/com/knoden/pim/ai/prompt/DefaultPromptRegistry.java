package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Classpath-backed implementation of {@link PromptRegistry}.
 *
 * <p>Loads each prompt from a {@code .st} file under
 * {@code classpath:prompts/ai/}. The filename convention is:
 * <pre>
 *   prompt name          → file
 *   ──────────────────────────────────────────────
 *   ai.counselor.system  → prompts/ai/counselor.system.st
 *   ai.title.user        → prompts/ai/title.user.st
 * </pre>
 * The {@code ai.} prefix is stripped and dots become path segments up to
 * the last dot, which becomes the file extension separator. In practice this
 * means the part after {@code ai.} maps directly to the filename.
 *
 * <p>If a file cannot be read at startup an {@link IllegalStateException} is
 * thrown — a missing prompt file is a configuration error, not a runtime one.
 *
 * <h2>Adding a new prompt</h2>
 * <ol>
 *   <li>Create {@code src/main/resources/prompts/ai/your-name.qualifier.st}</li>
 *   <li>Add the entry to {@link #promptFiles()} below</li>
 *   <li>Add the corresponding constant in the consumer class
 *       (e.g. {@code DefaultAiEventService})</li>
 * </ol>
 *
 * <h2>Overriding at runtime</h2>
 * Any registered prompt can be replaced without redeployment by calling
 * {@link #registerPrompt(String, String, String)} — for example from a DB-backed
 * admin UI that publishes an event consumed by this service.
 */
@Slf4j
@Service
public class DefaultPromptRegistry extends BasePromptRegistry {

    private static final String AI_PROMPT_DIR = "prompts/ai/";

    // ── BasePromptRegistry ─────────────────────────────────────────────────────

    /**
     * Declares every built-in prompt name and its corresponding classpath file.
     * The map is processed in insertion order; all files must exist on the classpath.
     */
    @Override
    protected Map<String, String> loadPrompts() {
        Map<String, String> entries = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : promptFiles().entrySet()) {
            entries.put(e.getKey(), readResource(e.getValue()));
        }
        return entries;
    }

    // ── Prompt file manifest ───────────────────────────────────────────────────

    /**
     * Maps each logical prompt name to its classpath resource path.
     * <p>Add a row here whenever a new {@code .st} file is introduced.
     */
    private static Map<String, String> promptFiles() {
        // LinkedHashMap preserves declaration order in logs
        Map<String, String> map = new LinkedHashMap<>();
        map.put("ai.counselor.system",             AI_PROMPT_DIR + "counselor.system.st");
        map.put("ai.counselor.user-reinforcement", AI_PROMPT_DIR + "counselor.user-reinforcement.st");
        map.put("ai.journal-context.system",       AI_PROMPT_DIR + "journal-context.system.st");
        map.put("ai.journal-edit.system",          AI_PROMPT_DIR + "journal-edit.system.st");
        map.put("ai.title.system",                 AI_PROMPT_DIR + "title.system.st");
        map.put("ai.title.user",                   AI_PROMPT_DIR + "title.user.st");
        return map;
    }

    // ── Resource loading ───────────────────────────────────────────────────────

    private static String readResource(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException(
                    "Required prompt file not found on classpath: " + path
                            + " — add it to src/main/resources/" + path);
        }
        try (InputStream in = resource.getInputStream()) {
            return StreamUtils.copyToString(in, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read prompt file: " + path, e);
        }
    }
}