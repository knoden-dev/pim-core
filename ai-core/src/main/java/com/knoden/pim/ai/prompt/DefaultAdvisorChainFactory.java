package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Default implementation of {@link AdvisorChainFactory}: the named advisor beans, in order.
 * See {@link AdvisorChainFactory} for why no RAG or vector-memory advisor is built here.
 */
@Slf4j
@Component
public class DefaultAdvisorChainFactory implements AdvisorChainFactory {

    private final ApplicationContext applicationContext;

    @Autowired
    public DefaultAdvisorChainFactory(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    // ── AdvisorChainFactory ────────────────────────────────────────────────────

    @Override
    public List<Advisor> build(AdvisorChainConfig config) {
        List<Advisor> chain = new ArrayList<>();

        // 1. Output validation advisor (custom, if needed)
        if (config.includeOutputValidation()) {
            // TODO: Implement custom output validation advisor when needed
            log.warn("Output validation requested but not yet implemented");
        }

        // 2. Additional custom advisors by bean name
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
