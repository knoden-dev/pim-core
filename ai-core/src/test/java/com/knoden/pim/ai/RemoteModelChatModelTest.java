package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A remote backend answers every request on its own model, keeping what the request asked for otherwise. */
class RemoteModelChatModelTest {

    private final RecordingChatModel delegate = new RecordingChatModel();
    private final RemoteModelChatModel chatModel = new RemoteModelChatModel(delegate);

    @Test
    void anAppsOllamaModelAndThinkingSwitchBecomeTheRemoteModel() {
        // What an AISL skill sends: its own Ollama model, thinking off, a temperature.
        chatModel.call(new Prompt("hi", OllamaChatOptions.builder().model("gemma4:latest").disableThinking()
                .temperature(0.3).numPredict(512).build()));

        OpenAiChatOptions sent = (OpenAiChatOptions) delegate.last().getOptions();
        assertThat(sent.getModel()).isEqualTo("remote-model");
        assertThat(sent.getBaseUrl()).isEqualTo("https://ai.example");
        assertThat(sent.getApiKey()).isEqualTo("key");
        assertThat(sent.getTemperature()).isEqualTo(0.3);
        assertThat(sent.getMaxTokens()).isEqualTo(512);
    }

    @Test
    void toolsAndTheirContextAreKept() {
        ToolCallback tool = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name("lookup").description("Looks it up").inputSchema("{}").build();
            }

            @Override
            public String call(String toolInput) {
                return "found";
            }
        };
        chatModel.call(new Prompt("hi", ToolCallingChatOptions.builder().model("gemma4:latest")
                .toolCallbacks(tool).toolContext(Map.of("profile", "local")).build()));

        OpenAiChatOptions sent = (OpenAiChatOptions) delegate.last().getOptions();
        assertThat(sent.getModel()).isEqualTo("remote-model");
        assertThat(sent.getToolCallbacks()).containsExactly(tool);
        assertThat(sent.getToolContext()).containsEntry("profile", "local");
    }

    @Test
    void aRequestWithoutOptionsGoesAsItIs() {
        chatModel.call(new Prompt("hi"));

        assertThat(delegate.last().getOptions()).isNull();
        assertThat(chatModel.getOptions().getModel()).isEqualTo("remote-model");
    }

    private static class RecordingChatModel implements ChatModel {

        private final List<Prompt> prompts = new ArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }

        @Override
        public ChatOptions getOptions() {
            return OpenAiChatOptions.builder().baseUrl("https://ai.example").apiKey("key").model("remote-model").build();
        }

        Prompt last() {
            return prompts.getLast();
        }
    }
}
