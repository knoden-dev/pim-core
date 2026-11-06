package com.knoden.pim.ai;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;

/**
 * The remote backend's chat model (pim.ai.backend.type=REMOTE): every request runs on the one
 * remote model configured, whatever model the request names. App skills name local Ollama models
 * (AISL's per-skill {@code aisl.skill-models.*}, sent as Ollama options with a thinking switch);
 * passed on, a remote provider would refuse every one ("model not found") and only general chat
 * would work. Each request's options are rebuilt from the remote model's own defaults (its address
 * and key included) with the request's temperature, token limit, stop words, penalties, tools,
 * tool context and output schema; Ollama-only options (thinking, context size) are dropped.
 */
public class RemoteModelChatModel implements ChatModel {

    private final ChatModel delegate;

    public RemoteModelChatModel(ChatModel delegate) {
        this.delegate = delegate;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return delegate.call(onRemoteModel(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return delegate.stream(onRemoteModel(prompt));
    }

    @Override
    public ChatOptions getOptions() {
        return delegate.getOptions();
    }

    Prompt onRemoteModel(Prompt prompt) {
        ChatOptions requested = prompt.getOptions();
        ChatOptions defaults = delegate.getOptions();
        if (requested == null || !(defaults instanceof ToolCallingChatOptions remoteDefaults)) {
            return prompt;
        }
        ToolCallingChatOptions.Builder<?> options = remoteDefaults.mutate();
        options.model(remoteDefaults.getModel());
        if (requested.getTemperature() != null) options.temperature(requested.getTemperature());
        if (requested.getMaxTokens() != null) options.maxTokens(requested.getMaxTokens());
        if (requested.getTopP() != null) options.topP(requested.getTopP());
        if (requested.getStopSequences() != null) options.stopSequences(requested.getStopSequences());
        if (requested.getFrequencyPenalty() != null) options.frequencyPenalty(requested.getFrequencyPenalty());
        if (requested.getPresencePenalty() != null) options.presencePenalty(requested.getPresencePenalty());
        if (requested instanceof ToolCallingChatOptions tools) {
            if (tools.getToolCallbacks() != null && !tools.getToolCallbacks().isEmpty()) options.toolCallbacks(tools.getToolCallbacks());
            if (tools.getToolContext() != null && !tools.getToolContext().isEmpty()) options.toolContext(tools.getToolContext());
        }
        if (requested instanceof StructuredOutputChatOptions structured && structured.getOutputSchema() != null
                && options instanceof StructuredOutputChatOptions.Builder<?> schema) {
            schema.outputSchema(structured.getOutputSchema());
        }
        return new Prompt(prompt.getInstructions(), options.build());
    }
}
