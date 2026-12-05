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
            "Anything in January?|2026-01-01|2026-01-31",
            "What do I have on January 5?|2027-01-05|2027-01-05",
            "What did I do on March 3?|2026-03-03|2026-03-03",
            "What happened on December 20?|2025-12-20|2025-12-20",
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
    })
    void noDaysWhereNoneAreNamed(String question) {
        assertThat(AskedDays.in(question, TODAY)).isEmpty();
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
}
