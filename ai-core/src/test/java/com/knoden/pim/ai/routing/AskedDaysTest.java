package com.knoden.pim.ai.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AskedDaysTest {

    /** A Saturday, as on the demo when it was found (2026-12-05). */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "What is on my calendar next week?|2026-12-07|2026-12-13",
            "What's on my calendar this week?|2026-11-30|2026-12-06",
            "What did I do last week?|2026-11-23|2026-11-29",
            "What is on my calendar on Tuesday, December 8?|2026-12-08|2026-12-08",
            "Anything on December 8th?|2026-12-08|2026-12-08",
            "What do I have on 8 December 2026?|2026-12-08|2026-12-08",
            "What's on 2026-12-08?|2026-12-08|2026-12-08",
            "What do I have on Tuesday?|2026-12-08|2026-12-08",
            "What do I have next Tuesday?|2026-12-08|2026-12-08",
            "What did I do last Tuesday?|2026-12-01|2026-12-01",
            "What's on today?|2026-12-05|2026-12-05",
            "Do I have anything tomorrow?|2026-12-06|2026-12-06",
            "What about today and tomorrow?|2026-12-05|2026-12-06",
            "What did I write yesterday?|2026-12-04|2026-12-04",
            "Plans for this weekend?|2026-12-05|2026-12-06",
            "What's due next month?|2027-01-01|2027-01-31",
            "What did I log this month?|2026-12-01|2026-12-31",
            "What is coming up?|2026-12-05|2026-12-18",
            "What's on in the next 3 days?|2026-12-05|2026-12-07",
            "What did I do in the past 7 days?|2026-11-29|2026-12-05",
            "Anything in January?|2027-01-01|2027-01-31",
            "Can I afford a trip in January?|2027-01-01|2027-01-31",
            "What did I spend in January?|2026-01-01|2026-01-31",
            "Notes of last January|2026-01-01|2026-01-31",
            "Plans for next March?|2027-03-01|2027-03-31",
            "Plans for next December?|2027-12-01|2027-12-31",
            "What happened last December?|2025-12-01|2025-12-31",
            "Expenses for September?|2026-09-01|2026-09-30",
            "Anything in January 2026?|2026-01-01|2026-01-31",
            "What do I have on January 5?|2027-01-05|2027-01-05",
            "What did I do on March 3?|2026-03-03|2026-03-03",
            "What happened on December 20?|2025-12-20|2025-12-20",
            "What does my week look like, and what should I do first?|2026-11-30|2026-12-06",
            "How is my week?|2026-11-30|2026-12-06",
            "What does my next week look like?|2026-12-07|2026-12-13",
            "What's my weekend looking like?|2026-12-05|2026-12-06",
            "How does my day look?|2026-12-05|2026-12-05",
            "Show me my month|2026-12-01|2026-12-31",
    })
    void worksOutTheDaysAsked(String question, LocalDate first, LocalDate last) {
        assertThat(AskedDays.in(question, TODAY)).contains(new AskedDays.Range(first, last));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "When is my dentist appointment?",
            "What is my dog's name?",
            "May I ask something?",
            "How many days are in a week?",
            "What happened this year?",
            "Summarize my notes",
            "When is my week off?",
            "What is my day rate?",
    })
    void noDaysWhereNoneAreNamed(String question) {
        assertThat(AskedDays.in(question, TODAY)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "What's on this week?", "What’s on today?", "whats on tomorrow", "What is on next week?",
            "What's on this week, and what should I do first?", "What's on Friday?", "What's on on Friday?",
            "Hey PIM, what's on tonight?", "What's on today and tomorrow?", "What's due this week?",
            "What's planned for the weekend?", "What's on in the next 3 days?", "What's on December 22?",
            "What's on tomorrow and when do I need to leave?",
    })
    void whatsOn_isAboutTheUser(String question) {
        assertThat(AskedDays.asksWhatsOn(question)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "What's on TV tonight?", "What's on tonight on BBC One?", "What's on Netflix this week?",
            "What's on this weekend in Lisbon?", "What's on today, in London?", "What's happening in the news today?",
            "What's the weather this weekend?", "What's on Friday Night Lights?", "What's on?",
            "What's on this week at the Grand Opera House?", "Tell me what's on at the cinema tomorrow",
    })
    void whatsOn_aboutSomethingElse_isLeftToTheSorter(String question) {
        assertThat(AskedDays.asksWhatsOn(question)).isFalse();
    }

    @Test
    void tooLongAStretchIsNoRange() {
        assertThat(AskedDays.in("What did I do between January 2 and December 1?", TODAY)).isEmpty();
    }

    @Test
    void describesTheRange() {
        assertThat(new AskedDays.Range(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 8)).described())
                .isEqualTo("2026-12-08 (Tuesday)");
        assertThat(AskedDays.in("next week", TODAY).orElseThrow().described())
                .isEqualTo("2026-12-07 (Monday) to 2026-12-13 (Sunday)");
    }

    @Test
    void aMonthAskedEarlyInTheYear() {
        LocalDate january = LocalDate.of(2027, 1, 10);
        assertThat(AskedDays.in("What did I spend in December?", january))
                .contains(new AskedDays.Range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        assertThat(AskedDays.in("Anything in March?", january))
                .contains(new AskedDays.Range(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31)));
    }
}
