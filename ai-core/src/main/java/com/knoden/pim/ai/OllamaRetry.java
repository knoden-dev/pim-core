package com.knoden.pim.ai;

import org.springframework.ai.retry.RetryUtils;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.retry.Retryable;
import org.springframework.util.backoff.BackOff;

import java.time.Duration;

/**
 * How a request to Ollama is tried again. When no connection can be made (Ollama isn't running, or
 * its address is wrong) it is tried for a few seconds, enough for a restart, and then fails, so the
 * person is told. Spring AI's own default would keep them waiting for many minutes. Every other
 * failure, a slow answer included, is retried exactly as Spring AI does by default.
 */
final class OllamaRetry extends RetryTemplate {

    private static final int CONNECTION_RETRIES = 3;

    private final RetryTemplate connecting;

    OllamaRetry() {
        this(Duration.ofSeconds(1));
    }

    OllamaRetry(Duration betweenConnections) {
        super(exceptUnreachable(RetryUtils.DEFAULT_RETRY_TEMPLATE.getRetryPolicy()));
        setRetryListener(RetryUtils.DEFAULT_RETRY_TEMPLATE.getRetryListener());
        connecting = new RetryTemplate(RetryPolicy.builder()
                .maxRetries(CONNECTION_RETRIES)
                .delay(betweenConnections)
                .predicate(DefaultAiEventService::isUnreachable)
                .build());
    }

    @Override
    public <R> R execute(Retryable<R> request) throws RetryException {
        return super.execute(new Retryable<R>() {
            @Override
            public R execute() throws Throwable {
                try {
                    return connecting.execute(request);
                } catch (RetryException e) {
                    // The failure itself, so the outer policy judges it and not the wrapper.
                    throw e.getCause();
                }
            }

            @Override
            public String getName() {
                return request.getName();
            }
        });
    }

    private static RetryPolicy exceptUnreachable(RetryPolicy usual) {
        return new RetryPolicy() {
            @Override
            public boolean shouldRetry(Throwable failure) {
                return !DefaultAiEventService.isUnreachable(failure) && usual.shouldRetry(failure);
            }

            @Override
            public Duration getTimeout() {
                return usual.getTimeout();
            }

            @Override
            public BackOff getBackOff() {
                return usual.getBackOff();
            }
        };
    }
}
