package com.knoden.pim.ai.orchestration;

import static org.assertj.core.api.Assertions.assertThat;

import com.knoden.pim.ai.routing.AskedDays;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

/** A question about days gets the records dated in them (see AskedDays), all of them, and says so. */
class DatedRecallTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final AskedDays.Range NEXT_WEEK = new AskedDays.Range(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13));

    private static Document doc(String id, String text) {
        return Document.builder().id(id).text(text).metadata(Map.of()).build();
    }

    @Test
    void theDatedRecordsComeFirst_andARecalledOneIsNotRepeated() {
        Document dentist = doc("a", "Appointment: Dentist appointment, 2026-12-08 10:00 to 11:00");
        Document dog = doc("b", "My dog is called Max");

        assertThat(DefaultAiOrchestrationService.withDated(List.of(dentist), List.of(dog, dentist)))
                .extracting(Document::getId).containsExactly("a", "b");
        assertThat(DefaultAiOrchestrationService.withDated(List.of(), List.of(dog))).containsExactly(dog);
    }

    @Test
    void theRecordsDatedThen_areGivenAsTheWholeList() {
        String prompt = DefaultAiOrchestrationService.withDays("What is on my calendar next week?", NEXT_WEEK,
                List.of(Document.builder().id("a").text("Appointment: Dentist appointment, 2026-12-08 10:00 to 11:00")
                        .metadata(Map.of("firstDay", LocalDate.of(2026, 12, 8).toEpochDay(),
                                "lastDay", LocalDate.of(2026, 12, 8).toEpochDay())).build()), TODAY);

        assertThat(prompt)
                .contains("Everything in the user's calendar, tasks, diary and worklog dated 2026-12-07 (Monday) to 2026-12-13 (Sunday)")
                .contains("today is 2026-12-05; 1 record)")
                .contains("[2026-12-08 (Tuesday)] Appointment: Dentist appointment, 2026-12-08 10:00 to 11:00")
                .contains("What isn't here isn't saved for then.");
    }

    @Test
    void aTimeWithNothingDated_isSaidToBeFree_notUnknown() {
        String prompt = DefaultAiOrchestrationService.withDays("What do I have on Tuesday?",
                new AskedDays.Range(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 8)), List.of(), TODAY);

        assertThat(prompt)
                .contains("Nothing in them is dated then")
                .contains("2026-12-08 (Tuesday)")
                .contains("don't say you lack the information");
    }
}
