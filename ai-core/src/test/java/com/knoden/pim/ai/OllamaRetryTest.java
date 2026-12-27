package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A stopped Ollama is said within seconds; everything else is retried as Spring AI does. */
class OllamaRetryTest {

    private final OllamaRetry retry = new OllamaRetry(Duration.ofMillis(5));

    @Test
    void noConnection_isTriedAFewTimes_thenFailsWithItsCause() {
        AtomicInteger tries = new AtomicInteger();
        ResourceAccessException refused = new ResourceAccessException("I/O error", new ConnectException("Connection refused"));

        assertThatThrownBy(() -> retry.execute(() -> {
            tries.incrementAndGet();
            throw refused;
        })).isInstanceOf(RetryException.class).cause().isSameAs(refused);

        assertThat(tries).hasValue(4);
    }

    @Test
    void anOllamaThatIsJustRestarting_answers() throws Exception {
        AtomicInteger tries = new AtomicInteger();

        String answer = retry.execute(() -> {
            if (tries.incrementAndGet() < 3) {
                throw new ResourceAccessException("I/O error", new ConnectException("Connection refused"));
            }
            return "Hello";
        });

        assertThat(answer).isEqualTo("Hello");
    }

    @Test
    void otherFailures_areRetriedExactlyAsSpringAiDoes() {
        RetryPolicy ours = retry.getRetryPolicy();
        RetryPolicy usual = RetryUtils.DEFAULT_RETRY_TEMPLATE.getRetryPolicy();
        ResourceAccessException slow = new ResourceAccessException("I/O error", new SocketTimeoutException("Read timed out"));

        assertThat(ours.shouldRetry(slow)).isTrue();
        assertThat(ours.shouldRetry(new TransientAiException("503"))).isTrue();
        assertThat(ours.shouldRetry(new IllegalStateException("a bug"))).isFalse();
        assertThat(ours.shouldRetry(new ResourceAccessException("I/O error", new UnknownHostException("ollama")))).isFalse();
        assertThat(ours.getTimeout()).isEqualTo(usual.getTimeout());
        assertThat(ours.getBackOff()).hasToString(usual.getBackOff().toString());
        assertThat(retry.getRetryListener()).isSameAs(RetryUtils.DEFAULT_RETRY_TEMPLATE.getRetryListener());
    }

    /** PIM's own chat and embedding models, against a port nothing listens on. */
    @Test
    @Timeout(30)
    void pimsOwnModels_failWithinSeconds_whenOllamaIsNotRunning() throws IOException {
        int port;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = free.getLocalPort();
        }
        OllamaApi stopped = OllamaApi.builder().baseUrl("http://127.0.0.1:" + port).build();
        AiConfiguration configuration = new AiConfiguration();
        ChatModel chat = configuration.chatModel(stopped, new ChatModelChoice("gemma4:latest"),
                new DefaultListableBeanFactory().getBeanProvider(UserAiKeys.class),
                new AiUsageCounter(new AiUsageLimits() {
                    @Override public int perPersonPerDay() { return 0; }
                    @Override public int totalPerDay() { return 0; }
                }, Clock.systemDefaultZone()));
        EmbeddingModel embedding = configuration.embeddingModel(stopped);

        assertThatThrownBy(() -> chat.call(new Prompt("Hello")))
                .satisfies(failure -> assertThat(DefaultAiEventService.isUnreachable(failure)).isTrue());
        assertThatThrownBy(() -> embedding.embed("Hello"))
                .satisfies(failure -> assertThat(DefaultAiEventService.isUnreachable(failure)).isTrue());
    }
}
