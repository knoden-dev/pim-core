package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class LimitedChatModelTest {

    private int perPerson;
    private int total;
    private final List<String> refused = new ArrayList<>();
    private final AiUsageLimits limits = new AiUsageLimits() {
        @Override public int perPersonPerDay() { return perPerson; }
        @Override public int totalPerDay() { return total; }
        @Override public void refused(String profileId, boolean server) { refused.add((server ? "server:" : "person:") + profileId); }
    };
    private final MovableClock clock = new MovableClock();
    private final AtomicInteger answered = new AtomicInteger();
    private final ChatModel model = new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
            answered.incrementAndGet();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            answered.incrementAndGet();
            return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("o")))),
                    new ChatResponse(List.of(new Generation(new AssistantMessage("k")))));
        }
    };
    private final AiUsageCounter counter = new AiUsageCounter(limits, clock);
    private final LimitedChatModel chat = new LimitedChatModel(model, counter);

    /** What {@code profile} is shown for one request: the answer, or the message that refused it. */
    private String ask(String profile) {
        String[] shown = new String[1];
        Runnable request = () -> {
            try {
                shown[0] = chat.call(new Prompt("hi")).getResult().getOutput().getText();
            } catch (RuntimeException e) {
                shown[0] = DefaultAiEventService.userServiceProblem(e).orElse("unexplained: " + e);
            }
        };
        if (profile == null) {
            request.run();
        } else {
            ProfileContext.runAs(profile, request);
        }
        return shown[0];
    }

    @Test
    void noLimits_everythingIsAnswered() {
        for (int i = 0; i < 100; i++) {
            assertThat(ask("alice")).isEqualTo("ok");
        }
        assertThat(counter.usedToday()).isEqualTo(100);
        assertThat(counter.usedToday("alice")).isEqualTo(100);
    }

    @Test
    void aPersonsLimit_refusesTheirNextRequest_withAMessageForThem_andNobodyElses() {
        perPerson = 2;

        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("alice")).isEqualTo("You've used today's AI requests on this server. They're available again tomorrow.");
        assertThat(ask("alice")).contains("today's AI requests");
        assertThat(ask("bob")).isEqualTo("ok");

        assertThat(answered).hasValue(3);
        assertThat(refused).containsExactly("person:alice");
    }

    @Test
    void theServersLimit_refusesEveryone() {
        total = 3;

        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("bob")).isEqualTo("ok");
        assertThat(ask(null)).isEqualTo("ok");
        assertThat(ask("carol")).isEqualTo("This server has reached today's AI limit. Try again tomorrow.");
        assertThat(ask("alice")).contains("server has reached");

        assertThat(answered).hasValue(3);
        assertThat(refused).containsExactly("server:carol", "server:alice");
    }

    /** Work no one signed in for (a scheduled job) has no person's limit, but counts in the server's. */
    @Test
    void workNoOneSignedInFor_countsInTheTotalOnly() {
        perPerson = 1;

        assertThat(ask(null)).isEqualTo("ok");
        assertThat(ask(null)).isEqualTo("ok");
        assertThat(ask("alice")).isEqualTo("ok");

        assertThat(counter.usedToday()).isEqualTo(3);
    }

    @Test
    void aNewDay_startsTheCountsAgain() {
        perPerson = 1;
        total = 5;
        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("alice")).contains("today's AI requests");

        clock.advance(Duration.ofDays(1));

        assertThat(counter.usedToday()).isZero();
        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("alice")).contains("today's AI requests");
        assertThat(refused).containsExactly("person:alice", "person:alice");
    }

    /** Read for every request: an administrator's change applies with no restart. */
    @Test
    void aChangedLimit_appliesToTheNextRequest() {
        perPerson = 1;
        assertThat(ask("alice")).isEqualTo("ok");
        assertThat(ask("alice")).contains("today's AI requests");

        perPerson = 0;

        assertThat(ask("alice")).isEqualTo("ok");
    }

    @Test
    void aStream_countsOnce_andIsRefusedBeforeItStarts() {
        perPerson = 1;
        List<ChatResponse> first = new ArrayList<>();
        RuntimeException[] second = new RuntimeException[1];

        ProfileContext.runAs("alice", () -> {
            first.addAll(chat.stream(new Prompt("hi")).collectList().block());
            try {
                chat.stream(new Prompt("hi"));
            } catch (RuntimeException e) {
                second[0] = e;
            }
        });

        assertThat(first).hasSize(2);
        assertThat(DefaultAiEventService.userServiceProblem(second[0])).hasValueSatisfying(m -> assertThat(m).contains("today's AI requests"));
        assertThat(answered).hasValue(1);
    }

    // A restart takes the day up where it was: the edition kept the counts it was handed.
    @Test
    void theCountsTheEditionKept_surviveARestart_untilTheDayChanges() {
        java.util.Map<java.time.LocalDate, java.util.Map<String, Integer>> kept = new java.util.HashMap<>();
        AiUsageLimits keeping = new AiUsageLimits() {
            @Override public int perPersonPerDay() { return 2; }
            @Override public int totalPerDay() { return 0; }
            @Override public java.util.Map<String, Integer> keptCounts(java.time.LocalDate day) {
                return kept.getOrDefault(day, java.util.Map.of());
            }
            @Override public void countsChanged(java.time.LocalDate day, java.util.Map<String, Integer> counts) {
                kept.put(day, counts);
            }
        };
        LimitedChatModel first = new LimitedChatModel(model, new AiUsageCounter(keeping, clock));
        ProfileContext.runAs("alice", () -> first.call(new Prompt("hi")));
        ProfileContext.runAs("alice", () -> first.call(new Prompt("hi")));

        AiUsageCounter afterRestart = new AiUsageCounter(keeping, clock);
        assertThat(afterRestart.usedToday("alice")).isEqualTo(2);
        assertThat(afterRestart.usedToday()).isEqualTo(2);
        LimitedChatModel again = new LimitedChatModel(model, afterRestart);
        String[] shown = new String[1];
        ProfileContext.runAs("alice", () -> {
            try {
                again.call(new Prompt("hi"));
            } catch (RuntimeException e) {
                shown[0] = DefaultAiEventService.userServiceProblem(e).orElse("unexplained");
            }
        });
        assertThat(shown[0]).contains("today's AI requests");

        clock.advance(Duration.ofDays(1));
        assertThat(afterRestart.usedToday("alice")).isZero();
    }

    // A store that fails never stops anyone: the day just counts from zero.
    @Test
    void aBrokenStore_neverRefusesARequest() {
        AiUsageLimits broken = new AiUsageLimits() {
            @Override public int perPersonPerDay() { return 0; }
            @Override public int totalPerDay() { return 0; }
            @Override public java.util.Map<String, Integer> keptCounts(java.time.LocalDate day) { throw new IllegalStateException("disk"); }
            @Override public void countsChanged(java.time.LocalDate day, java.util.Map<String, Integer> counts) { throw new IllegalStateException("disk"); }
        };
        LimitedChatModel limited = new LimitedChatModel(model, new AiUsageCounter(broken, clock));

        assertThat(limited.call(new Prompt("hi")).getResult().getOutput().getText()).isEqualTo("ok");
    }

    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-11-18T10:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
