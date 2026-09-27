package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.PromptTemplate;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Abstract base implementation of {@link PromptRegistry}.
 *
 * <p>Owns all store mechanics so subclasses can focus entirely on
 * <em>how</em> they load prompt text, not on how it is stored or retrieved.
 *
 * <h2>What this class provides</h2>
 * <ul>
 *   <li>Thread-safe {@link ConcurrentHashMap} store keyed by {@code name:version}</li>
 *   <li>{@value #LATEST} sentinel — always tracks the most recently registered text
 *       for a given name, so callers can resolve without knowing versions</li>
 *   <li>Full implementations of {@link #getPrompt}, {@link #registerPrompt},
 *       {@link #deregisterPrompt}, and {@link #contains}</li>
 *   <li>Protected {@link #seed} helper for use in {@link #loadPrompts}</li>
 * </ul>
 *
 * <h2>What subclasses provide</h2>
 * A single method:
 * <pre>{@code
 * protected Map<String, String> loadPrompts() { ... }
 * }</pre>
 * Return a map of {@code promptName → templateText}. The base constructor calls
 * this method and seeds the store with the result. That is the only contract.
 *
 * <h2>Typical implementations</h2>
 * <ul>
 *   <li>{@code DefaultPromptRegistry} — loads {@code .st} files from
 *       {@code classpath:prompts/ai/}</li>
 *   <li>A DB-backed registry that reads from a {@code prompt_template} table</li>
 *   <li>A remote-config registry that fetches from a config service at startup</li>
 *   <li>A test registry that supplies inline strings without touching the filesystem</li>
 * </ul>
 *
 * <h2>Module boundary</h2>
 * Lives in the {@code ai} module. Cross-module prompt updates go through events
 * which call {@link #registerPrompt} on the active registry bean.
 */
@Slf4j
public abstract class BasePromptRegistry implements PromptRegistry {

    public static final String LATEST = "latest";

    /** Compound key ({@code name:version}) → raw template text. */
    private final ConcurrentHashMap<String, String> store = new ConcurrentHashMap<>();

    // ── Construction ───────────────────────────────────────────────────────────

    // Calling the overridable loadPrompts() here is deliberate and documented on loadPrompts():
    // implementations may only read static data (their prompt manifest), never subclass state.
    @SuppressWarnings("this-escape")
    protected BasePromptRegistry() {
        Map<String, String> prompts = loadPrompts();
        prompts.forEach((name, text) -> seed(name, LATEST, text));
        log.info("{} initialised with {} prompts", getClass().getSimpleName(), prompts.size());
    }

    // ── Subclass contract ──────────────────────────────────────────────────────

    /**
     * Supply the initial set of prompts for this registry.
     *
     * <p>Return a map of {@code promptName → raw template text}. All entries are
     * seeded into the store under the {@value #LATEST} version. The method is
     * called exactly once from the constructor.
     *
     * <p>Implementations should not call any instance methods of this class from
     * within {@code loadPrompts()} — the store is not yet populated at that point.
     *
     * @return non-null map of name → text; may be empty but never {@code null}
     */
    protected abstract Map<String, String> loadPrompts();

    // ── PromptRegistry ─────────────────────────────────────────────────────────

    @Override
    public PromptTemplate getPrompt(String name, String version) {
        String key  = key(name, version);
        String text = store.get(key);
        if (text == null) {
            throw new NoSuchElementException("No prompt registered for key: " + key);
        }
        return new PromptTemplate(text);
    }

    @Override
    public void registerPrompt(String name, String version, String templateText) {
        store.put(key(name, version), templateText);
        store.put(key(name, LATEST),  templateText);   // keep latest in sync
        log.info("Registered prompt '{}' version '{}'", name, version);
    }

    @Override
    public void deregisterPrompt(String name, String version) {
        store.remove(key(name, version));
        log.info("Deregistered prompt '{}' version '{}'", name, version);
    }

    @Override
    public boolean contains(String name) {
        return store.containsKey(key(name, LATEST));
    }

    // ── Protected helpers ──────────────────────────────────────────────────────

    /**
     * Seed a single prompt entry directly into the store.
     * Available to subclasses that need fine-grained control beyond {@link #loadPrompts}
     * (e.g. registering a specific version as well as latest).
     */
    protected final void seed(String name, String version, String text) {
        store.put(key(name, version), text);
        log.debug("Seeded prompt '{}' version '{}'", name, version);
    }

    // ── Private ────────────────────────────────────────────────────────────────

    private static String key(String name, String version) {
        return name + ":" + (version == null ? LATEST : version);
    }
}