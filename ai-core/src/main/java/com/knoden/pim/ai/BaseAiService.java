package com.knoden.pim.ai;

import com.knoden.pim.ai.prompt.*;
import com.knoden.pim.ai.vector.VectorStoreService;
import lombok.Getter;
import lombok.Setter;
import jakarta.annotation.Nullable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

/**
 * Abstract base for all PIM AI services.
 *
 * <p>Wires the core Spring infrastructure ({@link Environment}) and provides optional
 * access to the prompt-engineering interfaces ({@link PromptRegistry},
 * {@link ChatClientBuilder}, {@link AdvisorChainFactory}, {@link LocalePromptStrategy}).
 *
 * <p>The prompt interfaces are declared {@code @Nullable} / {@code @Autowired(required=false)}
 * so that lightweight services (e.g. health checks, stubs) can extend this base
 * without requiring the full prompt infrastructure on the classpath.
 *
 * <p><b>Module boundary:</b> All cross-module communication must go through Spring
 * events via the EventService (DefaultAiEventService), which is the only class in the
 * ai module allowed to hold an ApplicationEventPublisher or use @EventListener. Worker
 * services (like this base and its subclasses) do not implement EventService.
 *
 * <p><b>Note:</b> This is an abstract base class and should NOT be annotated with {@code @Service}.
 * Concrete implementations should be annotated with {@code @Service}.
 */
@Getter
@Setter
public abstract class BaseAiService implements AiService {

    // ── Spring infrastructure ──────────────────────────────────────────────────

    protected Environment environment;

    // ── Service identity ───────────────────────────────────────────────────────

    protected ApplicationContext applicationContext;
    protected final ChatModel chatModel;

    // ── Prompt-engineering interfaces (optional injection) ─────────────────────

    @Nullable
    protected PromptRegistry promptRegistry;

    @Nullable
    protected ChatClientBuilder chatClientBuilder;

    @Nullable
    protected AdvisorChainFactory advisorChainFactory;

    @Nullable
    protected LocalePromptStrategy localePromptStrategy;

    @Nullable
    protected VectorStoreService vectorStoreService;

    // ── Constructor ────────────────────────────────────────────────────────────

    protected BaseAiService(final ChatModel chatModel,
                            final Environment environment, final ApplicationContext applicationContext) {
        this.chatModel = chatModel;
        this.environment = environment;
        this.applicationContext = applicationContext;
        this.chatClientBuilder = new DefaultChatClientBuilder(chatModel, applicationContext);
    }
}