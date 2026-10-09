package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Default implementation of {@link AdvisorChainFactory}.
 *
 * <p>Constructs ordered advisor chains following the standard pattern:
 * <pre>
 *   1. System prompt advisor (optional, typically set via ChatClient.defaultSystem)
 *   2. RAG advisor (QuestionAnswerAdvisor) — retrieves relevant context from vector store
 *   3. Memory advisor (MessageChatMemoryAdvisor) — injects conversation history
 *   4. Output validation advisor (custom, if needed)
 *   5. Additional custom advisors by bean name
 * </pre>
 *
 * <p><b>Ordering:</b> Advisors are applied in the order added. Request advisors
 * run before the LLM call (adding context), response advisors run after (validating output).
 *
 * <p><b>Dependencies:</b>
 * <ul>
 *   <li>{@link VectorStore} — Required for RAG and memory. Auto-wired if available.</li>
 *   <li>Separate vector stores can be configured for RAG vs conversation memory.</li>
 * </ul>
 *
 * <p><b>Usage:</b>
 * <pre>{@code
 * AdvisorChainConfig config = new AdvisorChainConfig(
 *     true,  // system prompt
 *     true,  // RAG
 *     true,  // memory
 *     false, // output validation
 *     List.of("myCustomAdvisor")
 * );
 * List<Advisor> chain = advisorChainFactory.build(config);
 * }</pre>
 */
@Slf4j
@Component
public class DefaultAdvisorChainFactory implements AdvisorChainFactory {

    private final ApplicationContext applicationContext;

    @Nullable private VectorStore ragVectorStore;
    @Nullable private VectorStore memoryVectorStore;

    @Autowired
    public DefaultAdvisorChainFactory(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    // ── Optional dependency injection ──────────────────────────────────────────

    /**
     * Inject the primary vector store for RAG (document retrieval).
     * Bean name convention: "pimVectorStore" or similar.
     */
    @Autowired(required = false)
    public void setRagVectorStore(@Qualifier("pimVectorStore") VectorStore vectorStore) {
        this.ragVectorStore = vectorStore;
        log.debug("RAG VectorStore injected");
    }

    /**
     * Inject a separate vector store for conversation memory.
     * Bean name convention: "pimConversationMemoryStore" or similar.
     * Falls back to ragVectorStore if not provided.
     */
    @Autowired(required = false)
    public void setMemoryVectorStore(@Qualifier("pimConversationMemoryStore") VectorStore vectorStore) {
        this.memoryVectorStore = vectorStore;
        log.debug("Memory VectorStore injected");
    }

    // ── AdvisorChainFactory ────────────────────────────────────────────────────

    @Override
    public List<Advisor> build(AdvisorChainConfig config) {
        List<Advisor> chain = new ArrayList<>();

        // 1. RAG advisor (retrieves context before LLM call)
        if (config.includeRag()) {
            if (ragVectorStore != null) {
                QuestionAnswerAdvisor ragAdvisor = QuestionAnswerAdvisor.builder(ragVectorStore).build();
                chain.add(ragAdvisor);
                log.debug("Added QuestionAnswerAdvisor (RAG)");
            } else {
                log.warn("RAG requested but no VectorStore available — skipping");
            }
        }

        // 2. Memory advisor (injects conversation history)
        if (config.includeMemory()) {
            VectorStore memStore = memoryVectorStore != null ? memoryVectorStore : ragVectorStore;
            if (memStore != null) {
                VectorStoreChatMemoryAdvisor memoryAdvisor = VectorStoreChatMemoryAdvisor
                        .builder(memStore)
                        .build();
                chain.add(memoryAdvisor);
                log.debug("Added VectorStoreChatMemoryAdvisor");
            } else {
                log.warn("Memory requested but no VectorStore available — skipping");
            }
        }

        // 3. Output validation advisor (custom, if needed)
        if (config.includeOutputValidation()) {
            try {
                Advisor validator = applicationContext.getBean("pimOutputValidationAdvisor", Advisor.class);
                chain.add(validator);
                log.debug("Added OutputValidationAdvisor");
            } catch (Exception e) {
                log.warn("Output validation requested but 'pimOutputValidationAdvisor' bean not found");
            }
        }

        // 4. Additional custom advisors by bean name
        for (String beanName : config.additionalAdvisorBeanNames()) {
            try {
                Advisor advisor = applicationContext.getBean(beanName, Advisor.class);
                chain.add(advisor);
                log.debug("Added custom advisor bean: {}", beanName);
            } catch (Exception e) {
                log.error("Failed to load advisor bean '{}': {}", beanName, e.getMessage());
            }
        }

        log.info("Built advisor chain with {} advisor(s)", chain.size());
        return chain;
    }

    @Override
    public List<Advisor> buildForDomain(String domain) {
        // Use convention-over-configuration defaults for now
        // In the future, could load domain-specific configs from properties/DB
        AdvisorChainConfig config = AdvisorChainConfig.defaults();
        log.debug("Building default advisor chain for domain: {}", domain);
        return build(config);
    }
}
