package com.knoden.pim.ai;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Which Ollama model PIM answers with, changeable while it runs: {@link ChosenModelChatModel} asks
 * on every request. It starts as {@code spring.ai.ollama.chat.options.model}; an edition that lets
 * someone pick another (a setup or models page) calls {@link #choose}, and keeps the choice itself
 * if it should outlast a restart. Choosing a model doesn't download it: the edition makes sure
 * Ollama has it first.
 */
@Slf4j
public class ChatModelChoice {

    private final String startupDefault;
    private final AtomicReference<String> current;

    public ChatModelChoice(String startupDefault) {
        this.startupDefault = startupDefault;
        this.current = new AtomicReference<>(startupDefault);
    }

    /** The model configured at startup: what requests that name no other model were set up for. */
    public String startupDefault() {
        return startupDefault;
    }

    public String current() {
        return current.get();
    }

    public void choose(String model) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("A model name is required");
        }
        String previous = current.getAndSet(model.strip());
        if (!previous.equals(model.strip())) {
            log.info("Chat model changed from {} to {}", previous, model.strip());
        }
    }
}
