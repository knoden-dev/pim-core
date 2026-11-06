package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A short side call: tight and without thinking on Ollama; with room for a thinking model elsewhere. */
class ShortModelCallTest {

    @Test
    void onOllamaTheCapIsTightAndThinkingOff() {
        Recording model = new Recording(OllamaChatOptions.builder().model("gemma4:latest").build());

        assertThat(ShortModelCall.ask(model, "system", "user", 120)).isEqualTo("TYPE: WORLD");

        OllamaChatOptions sent = (OllamaChatOptions) model.prompts.getLast().getOptions();
        assertThat(sent.getNumPredict()).isEqualTo(120);
        assertThat(sent.getTemperature()).isEqualTo(0.0);
    }

    @Test
    void onARemoteBackendAThinkingModelHasRoomToAnswer() {
        Recording model = new Recording(OpenAiChatOptions.builder().model("remote-model").build());

        ShortModelCall.ask(model, "system", "user", 120);

        ChatOptions sent = model.prompts.getLast().getOptions();
        assertThat(sent.getMaxTokens()).isEqualTo(ShortModelCall.REMOTE_MIN_TOKENS);
        assertThat(sent.getTemperature()).isEqualTo(0.0);
    }

    private static final class Recording implements ChatModel {
        private final ChatOptions defaults;
        private final List<Prompt> prompts = new ArrayList<>();

        Recording(ChatOptions defaults) {
            this.defaults = defaults;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage("TYPE: WORLD"))));
        }

        @Override
        public ChatOptions getOptions() {
            return defaults;
        }
    }
}
