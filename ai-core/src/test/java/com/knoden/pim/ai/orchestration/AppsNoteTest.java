package com.knoden.pim.ai.orchestration;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppsNoteTest {

    @Test
    void namesTheAppsTheGeneralChatIsTold() {
        String note = DefaultAiOrchestrationService.appsNote(List.of("Calendar", "Notes", "RSS"));

        assertTrue(note.contains("Calendar, Notes, RSS"), note);
        assertTrue(note.contains("Don't name apps they don't have"), note);
    }

    @Test
    void anEditionWithoutAppsAddsNothing() {
        assertEquals("", DefaultAiOrchestrationService.appsNote(List.of()));
    }
}
