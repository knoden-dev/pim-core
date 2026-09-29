package com.knoden.pim.ai;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Makes AISL skills use the application's configured chat model. A skill that names no model runs
 * on {@code aisl.model}, whose own default ({@code gemma4:latest}) is rarely installed: PIM Desktop
 * and PIM Gov configure {@code mistral-nemo}, and first-run setup downloads only that. So unless
 * the application sets {@code aisl.model} itself, it defaults here to
 * {@code spring.ai.ollama.chat.options.model}. Skills therefore don't name a model (pim-core's
 * and the pimis' alike); a skill that truly needs a particular model still can.
 * <p>
 * Added as the lowest-precedence property source, so any explicit {@code aisl.model} (file,
 * environment, argument) wins. Registered in this module's {@code META-INF/spring.factories}.
 */
public class AislModelDefaultEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String AISL_MODEL = "aisl.model";
    static final String CHAT_MODEL = "spring.ai.ollama.chat.options.model";
    static final String SOURCE = "aislModelDefault";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.containsProperty(AISL_MODEL)) {
            return;
        }
        String chatModel = environment.getProperty(CHAT_MODEL);
        if (chatModel == null || chatModel.isBlank()) {
            return;
        }
        environment.getPropertySources().addLast(new MapPropertySource(SOURCE, Map.of(AISL_MODEL, chatModel)));
    }
}
