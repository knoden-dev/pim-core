package com.knoden.pim.ai;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * The application's chat model, answering with the model {@link ChatModelChoice} names now rather
 * than the one configured at startup. A request that names no model, or the startup default (as
 * ChatClient's defaults and AISL skills without a model of their own do), gets the current choice;
 * one that names another model on purpose keeps it.
 */
public class ChosenModelChatModel implements ChatModel {

    private final ChatModel delegate;
    private final ChatModelChoice choice;

    public ChosenModelChatModel(ChatModel delegate, ChatModelChoice choice) {
        this.delegate = delegate;
        this.choice = choice;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return delegate.call(withChosenModel(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return delegate.stream(withChosenModel(prompt));
    }

    @Override
    public ChatOptions getOptions() {
        return withChosenModel(delegate.getOptions());
    }

    private Prompt withChosenModel(Prompt prompt) {
        ChatOptions options = prompt.getOptions();
        ChatOptions chosen = options == null ? withChosenModel(delegate.getOptions()) : withChosenModel(options);
        return chosen == options ? prompt : new Prompt(prompt.getInstructions(), chosen);
    }

    private ChatOptions withChosenModel(ChatOptions options) {
        if (options == null) {
            return null;
        }
        String model = options.getModel();
        String current = choice.current();
        if (current.equals(model) || model != null && !model.equals(choice.startupDefault())) {
            return options;
        }
        return options.mutate().model(current).build();
    }
}
