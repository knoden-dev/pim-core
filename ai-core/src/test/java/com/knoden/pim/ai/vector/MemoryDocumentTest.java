package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class MemoryDocumentTest {

    @Test
    void build_withNullMetadataValue_dropsItInsteadOfThrowing() {
        assertThatCode(() -> {
            MemoryDocument doc = MemoryDocument.builder()
                    .text("Worked on PIM")
                    .type(MemoryDocument.MemoryType.WORKLOG_ENTRY)
                    .metadata("projectId", null)          // no project on this entry
                    .metadata("durationMinutes", 480L)
                    .build();

            assertThat(doc.getExtraMetadata()).containsEntry("durationMinutes", 480L)
                    .doesNotContainKey("projectId");
        }).doesNotThrowAnyException();
    }
}
