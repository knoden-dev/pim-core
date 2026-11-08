package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The real OpenAI client against a local stand-in for the service, because what matters is the
 * header that actually goes out: the client ignores a per-request key option, and drops a
 * per-request header under an empty default key.
 */
class UserKeyChatModelTest {

    private record Request(List<String> authorization, String body) {}

    private static final String ANSWER = """
            {"id":"x","object":"chat.completion","created":1,"model":"m","choices":[{"index":0,"finish_reason":"stop",
            "logprobs":null,"message":{"role":"assistant","content":"from the service","refusal":null}}],
            "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}""";
    private static final String TOOL_CALL = """
            {"id":"x","object":"chat.completion","created":1,"model":"m","choices":[{"index":0,"finish_reason":"tool_calls",
            "logprobs":null,"message":{"role":"assistant","content":null,"refusal":null,"tool_calls":[{"id":"c1","type":"function",
            "function":{"name":"lookup","arguments":"{}"}}]}}],"usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}""";
    private static final String STREAM = """
            data: {"id":"x","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"role":"assistant","content":"from the service"},"finish_reason":null,"logprobs":null}]}

            data: {"id":"x","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{},"finish_reason":"stop","logprobs":null}]}

            data: [DONE]

            """;

    private static final ToolCallback TOOL = new ToolCallback() {
        @Override
        public ToolDefinition getToolDefinition() {
            return ToolDefinition.builder().name("lookup").description("Looks it up")
                    .inputSchema("{\"type\":\"object\",\"properties\":{}}").build();
        }

        @Override
        public String call(String toolInput) {
            return "found";
        }
    };

    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger localCalls = new AtomicInteger();
    private final OllamaChatOptions localOptions = OllamaChatOptions.builder().model("local-model").build();
    private final ChatModel local = new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
            localCalls.incrementAndGet();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("from the local model"))));
        }

        @Override
        public ChatOptions getOptions() {
            return localOptions;
        }
    };

    private volatile int refuseWith = 0;
    private HttpServer service;
    private ExecutorService serviceThreads;
    private UserKeyChatModel chat;

    @BeforeEach
    void startService() throws IOException {
        service = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        service.createContext("/", this::answer);
        serviceThreads = Executors.newFixedThreadPool(16);
        service.setExecutor(serviceThreads);
        service.start();
        chat = withKeys(Map.of("alice", "ALICE-KEY", "bob", "BOB-KEY", "blank", "  "));
    }

    @AfterEach
    void stopService() {
        service.stop(0);
        serviceThreads.shutdownNow();
    }

    private UserKeyChatModel withKeys(Map<String, String> keys) {
        return UserKeyChatModel.forService(local, "http://127.0.0.1:" + service.getAddress().getPort() + "/v1",
                "cloud-model", profile -> Optional.ofNullable(keys.get(profile)));
    }

    private void answer(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(exchange.getRequestHeaders().get("Authorization"), body));
        if (refuseWith != 0) {
            byte[] refusal = "{\"error\":{\"message\":\"the service's own words\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(refuseWith, refusal.length);
            exchange.getResponseBody().write(refusal);
            exchange.close();
            return;
        }
        boolean stream = body.contains("\"stream\":true");
        boolean toolsNotYetCalled = body.contains("\"tools\"") && !body.contains("\"tool\"");
        byte[] out = (stream ? STREAM : toolsNotYetCalled ? TOOL_CALL : ANSWER).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", stream ? "text/event-stream" : "application/json");
        exchange.sendResponseHeaders(200, out.length);
        exchange.getResponseBody().write(out);
        exchange.close();
    }

    private String askAs(String profile) {
        String[] reply = new String[1];
        ProfileContext.runAs(profile, () -> reply[0] = ask());
        return reply[0];
    }

    private String ask() {
        return ChatClient.create(chat).prompt().user("hi").tools((ToolCallbackProvider) () -> new ToolCallback[] {TOOL})
                .call().content();
    }

    private List<List<String>> sentKeys() {
        return new ArrayList<>(requests).stream().map(Request::authorization).toList();
    }

    @Test
    void everyStepOfAToolLoopCarriesTheSignedInPersonsKey() {
        assertThat(askAs("alice")).isEqualTo("from the service");
        assertThat(sentKeys()).containsExactly(List.of("Bearer ALICE-KEY"), List.of("Bearer ALICE-KEY"));
    }

    @Test
    void manyPeopleAtOnceNeverSendEachOthersKeys() throws Exception {
        Map<String, String> keys = new java.util.HashMap<>();
        for (int i = 0; i < 12; i++) {
            keys.put("user" + i, "KEY" + i);
        }
        UserKeyChatModel shared = withKeys(keys);
        List<Callable<Boolean>> jobs = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            int person = i % 12;
            jobs.add(() -> {
                ProfileContext.runAs("user" + person, () -> shared.call(new Prompt("question-of-" + person + "-end",
                        OllamaChatOptions.builder().build())));
                return true;
            });
        }
        ExecutorService pool = Executors.newFixedThreadPool(12);
        for (Future<Boolean> job : pool.invokeAll(jobs)) {
            job.get();
        }
        pool.shutdownNow();

        assertThat(requests).hasSize(300).allSatisfy(request -> {
            assertThat(request.authorization()).hasSize(1);
            String number = request.authorization().getFirst().substring("Bearer KEY".length());
            assertThat(request.body()).contains("question-of-" + number + "-end");
        });
    }

    @Test
    void aStreamCarriesTheKeyOfWhoeverStartedIt() {
        List<ChatResponse>[] chunks = newChunks();
        ProfileContext.runAs("bob", () -> chunks[0] = chat.stream(new Prompt("hi", OllamaChatOptions.builder().build()))
                .collectList().block());

        assertThat(chunks[0]).isNotEmpty();
        assertThat(sentKeys()).containsExactly(List.of("Bearer BOB-KEY"));
    }

    @SuppressWarnings("unchecked") // Java has no generic array creation; this array never leaves the test.
    private static List<ChatResponse>[] newChunks() {
        return (List<ChatResponse>[]) new List<?>[1];
    }

    @Test
    void anAppsLocalModelNameRunsOnTheServicesModel() {
        ProfileContext.runAs("alice", () -> chat.call(new Prompt("hi", OllamaChatOptions.builder().model("gemma4:latest").build())));

        assertThat(requests.getFirst().body()).contains("\"model\":\"cloud-model\"").doesNotContain("gemma4");
    }

    @Test
    void aRequestWithNoOptionsStillCarriesTheKey() {
        ProfileContext.runAs("alice", () -> chat.call(new Prompt(List.of(new UserMessage("hi")))));

        assertThat(sentKeys()).containsExactly(List.of("Bearer ALICE-KEY"));
    }

    @Test
    void someoneWithoutAKey_isAnsweredLocallyAndNothingLeaves() {
        assertThat(askAs("carol")).isEqualTo("from the local model");
        assertThat(askAs("blank")).isEqualTo("from the local model");

        assertThat(localCalls).hasValue(2);
        assertThat(requests).isEmpty();
    }

    @Test
    void workWithNoSignedInPerson_neverUsesAnybodysKey() {
        assertThat(ask()).isEqualTo("from the local model");

        assertThat(requests).isEmpty();
    }

    @Test
    void optionsFollowThePerson_soShortCallsAreShapedForWhereTheyGo() {
        ChatOptions[] theirs = new ChatOptions[1];
        ProfileContext.runAs("alice", () -> theirs[0] = chat.getOptions());
        assertThat(theirs[0]).isInstanceOf(OpenAiChatOptions.class);

        ProfileContext.runAs("carol", () -> theirs[0] = chat.getOptions());
        assertThat(theirs[0]).isSameAs(localOptions);
    }

    @Test
    void aKeyStoreThatFails_isAFailureNotASilentMoveToTheLocalModel() {
        UserKeyChatModel broken = UserKeyChatModel.forService(local, "http://127.0.0.1:1/v1", "cloud-model", profile -> {
            throw new IllegalStateException("key store unavailable");
        });

        assertThatThrownBy(() -> ProfileContext.runAs("alice", () -> broken.call(new Prompt("hi"))))
                .hasMessageContaining("key store unavailable");
        assertThat(localCalls).hasValue(0);
    }

    private String shownFor(int status, boolean streaming) {
        refuseWith = status;
        Throwable[] failure = new Throwable[1];
        ProfileContext.runAs("alice", () -> {
            try {
                if (streaming) {
                    chat.stream(new Prompt("hi", OllamaChatOptions.builder().build())).collectList().block();
                } else {
                    chat.call(new Prompt("hi", OllamaChatOptions.builder().build()));
                }
            } catch (RuntimeException e) {
                failure[0] = e;
            }
        });
        return DefaultAiEventService.userServiceProblem(failure[0]).orElse("nothing to show");
    }

    @Test
    void aRefusedKey_tellsThePersonToCheckTheirKey() {
        assertThat(shownFor(401, false)).contains("refused your key").doesNotContain("own words").doesNotContain("ALICE-KEY");
    }

    @Test
    void anAccountWithoutCredit_saysSo() {
        assertThat(shownFor(402, false)).contains("credits").doesNotContain("own words");
    }

    @Test
    void beingRateLimited_saysSo() {
        assertThat(shownFor(429, false)).contains("limiting");
    }

    @Test
    void aRefusalDuringAStreamIsExplainedToo() {
        assertThat(shownFor(402, true)).contains("credits");
    }

    @Test
    void anOutageIsNotBlamedOnThePersonsKey() {
        assertThat(shownFor(500, false)).isEqualTo("nothing to show");
    }

    @Test
    void turningItOnWithoutAnAddressOrModelIsRefused() {
        UserAiKeys none = profile -> Optional.empty();

        assertThatThrownBy(() -> UserKeyChatModel.forService(local, " ", "cloud-model", none)).hasMessageContaining("base-url");
        assertThatThrownBy(() -> UserKeyChatModel.forService(local, "http://x/v1", "", none)).hasMessageContaining("model");
    }
}
