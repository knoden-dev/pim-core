package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.prompt.PromptTemplate;

import java.util.Map;

/**
 * Central contract for named, versioned prompt templates.
 *
 * <p>All methods that deal with the in-memory store mechanics — key construction,
 * latest-sentinel maintenance, thread safety — are implemented in
 * {@link BasePromptRegistry}. This interface defines only what callers need.
 *
 * <p>Spring AI hooks: {@code PromptTemplate}, {@code SystemPromptTemplate}
 */
public interface PromptRegistry {

    /**
     * Retrieve a named prompt template pinned to a specific version.
     * Pass {@code null} for {@code version} to get the latest active version.
     *
     * @throws java.util.NoSuchElementException if no template is registered for the key
     */
    PromptTemplate getPrompt(String name, String version);

    /**
     * Convenience overload — returns the latest active version of the named prompt.
     *
     * @throws java.util.NoSuchElementException if no template is registered for the name
     */
    default PromptTemplate getPrompt(String name) {
        return getPrompt(name, (String) null);
    }

    /**
     * Retrieve and render a template in one step, substituting the provided variables.
     *
     * @param name logical prompt name
     * @param vars template variable bindings (e.g. {@code {userMessage}})
     * @return rendered {@link PromptTemplate} ready for use with {@code ChatClient}
     */
    default PromptTemplate getPrompt(String name, Map<String, Object> vars) {
        PromptTemplate template = getPrompt(name, (String) null);
        template.render(vars);
        return template;
    }

    /**
     * Register or update a prompt template at runtime.
     * The {@code latest} sentinel is updated automatically.
     *
     * @param name         logical prompt name
     * @param version      version label (e.g. {@code "v2"}, {@code "2024-06"})
     * @param templateText raw template text; may contain {@code {variable}} placeholders
     */
    void registerPrompt(String name, String version, String templateText);

    /**
     * Remove a specific version of a prompt from the registry.
     * The {@code latest} sentinel is unaffected unless it was the only version.
     */
    void deregisterPrompt(String name, String version);

    /**
     * Returns {@code true} if any version of the named prompt exists.
     * Use this to guard optional lookups without try/catch.
     */
    boolean contains(String name);
}