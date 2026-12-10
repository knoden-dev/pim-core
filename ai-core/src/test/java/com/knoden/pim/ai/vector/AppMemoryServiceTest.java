package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AppMemoryServiceTest {

    private final AtomicReference<String> profile = new AtomicReference<>("alice");
    private final VectorStoreService store = mock(VectorStoreService.class);

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-20T12:00:00Z"));

    private AppMemoryService service(VectorStoreService available) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (available != null) {
            beans.addBean("vectorStoreService", available);
        }
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        return new DefaultAppMemoryService(beans.getBeanProvider(VectorStoreService.class), () -> {
            String id = profile.get();
            if (id == null) throw new IllegalStateException("no profile");
            return id;
        }, clock);
    }

    @Test
    void rememberingAgain_replacesTheRecord_andForgetNamesTheSameDocument() {
        AppMemoryService memory = service(store);

        memory.remember("diary", "entry-1", "A walk by the river.");
        memory.remember("diary", "entry-1", "A long walk by the river.");
        memory.forget("diary", List.of("entry-1"));

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(stored.capture());
        MemoryDocument first = stored.getAllValues().getFirst();
        MemoryDocument second = stored.getAllValues().getLast();
        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getType()).isEqualTo(MemoryDocument.MemoryType.APP_RECORD);
        assertThat(second.getSource()).isEqualTo("diary");
        assertThat(second.getText()).isEqualTo("A long walk by the river.");
        verify(store).delete(first.getId());
    }

    // No shared buckets: the same app and key under another profile is another document.
    @Test
    void aRecordAboutDays_carriesThemAsEpochDays_andOneWithoutDaysCarriesNone() {
        AppMemoryService memory = service(store);

        memory.remember("calendar", "1", "Appointment: Dentist, 2026-12-08 10:00 to 11:00",
                java.time.LocalDate.of(2026, 12, 8), java.time.LocalDate.of(2026, 12, 8));
        memory.remember("task", "2", "Task: renew passport (due 2026-12-11)", null, java.time.LocalDate.of(2026, 12, 11));
        memory.remember("notes", "3", "Buy oat milk");

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(3)).store(stored.capture());
        List<MemoryDocument> all = stored.getAllValues();
        long dec8 = java.time.LocalDate.of(2026, 12, 8).toEpochDay();
        long dec11 = java.time.LocalDate.of(2026, 12, 11).toEpochDay();
        assertThat(all.get(0).toDocument().getMetadata())
                .containsEntry(MemoryDocument.FIELD_FIRST_DAY, dec8).containsEntry(MemoryDocument.FIELD_LAST_DAY, dec8);
        assertThat(all.get(1).toDocument().getMetadata())
                .containsEntry(MemoryDocument.FIELD_FIRST_DAY, dec11).containsEntry(MemoryDocument.FIELD_LAST_DAY, dec11);
        assertThat(all.get(2).toDocument().getMetadata())
                .doesNotContainKeys(MemoryDocument.FIELD_FIRST_DAY, MemoryDocument.FIELD_LAST_DAY);
    }

    @Test
    void aCaughtUpRecord_keepsItsDays() {
        AppMemoryService memory = service(store);
        assertThat(memory.claimCatchUp("diary", 3)).isTrue();

        java.util.Map<String, AppMemoryService.Entry> records = new java.util.LinkedHashMap<>();
        records.put("e1", new AppMemoryService.Entry("Diary entry, Friday, December 4, 2026: a walk",
                java.time.LocalDate.of(2026, 12, 4), java.time.LocalDate.of(2026, 12, 4)));
        memory.catchUpDated("diary", 3, records);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MemoryDocument>> batches = ArgumentCaptor.forClass(List.class);
        verify(store, org.mockito.Mockito.atLeastOnce()).storeAll(batches.capture());
        assertThat(batches.getAllValues().getFirst().getFirst().toDocument().getMetadata())
                .containsEntry(MemoryDocument.FIELD_FIRST_DAY, java.time.LocalDate.of(2026, 12, 4).toEpochDay());
    }

    @Test
    void aRecordsPeople_areKeptAsTheWordsTheyAreFoundBy() {
        AppMemoryService memory = service(store);

        memory.remember("mail", "5:abc", "Email I sent to Marta Lindstrom", null, null,
                List.of("Marta Lindstrom <marta@example.org>"));
        memory.remember("notes", "n1", "Buy milk.");

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(stored.capture());
        assertThat(stored.getAllValues().getFirst().toDocument().getMetadata())
                .containsEntry(MemoryDocument.FIELD_PEOPLE, List.of("marta@example.org", "marta", "lindstrom"));
        assertThat(stored.getAllValues().getLast().toDocument().getMetadata()).doesNotContainKey(MemoryDocument.FIELD_PEOPLE);
    }

    @Test
    void anotherProfile_namesAnotherDocument_andNoProfileKeepsNothing() {
        AppMemoryService memory = service(store);
        memory.remember("diary", "entry-1", "Alice's.");
        profile.set("bob");
        memory.remember("diary", "entry-1", "Bob's.");

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(stored.capture());
        assertThat(stored.getAllValues().getFirst().getId()).isNotEqualTo(stored.getAllValues().getLast().getId());

        profile.set(null);
        assertThatThrownBy(() -> memory.remember("diary", "entry-1", "Nobody's.")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutAVectorStore_orText_nothingIsKept() {
        service(null).remember("diary", "entry-1", "Text.");
        service(null).forget("diary", List.of("entry-1"));

        service(store).remember("diary", "entry-1", " ");
        verifyNoInteractions(store);
    }

    @Test
    void catchUp_isClaimedOnce_storesEveryRecordUnderItsRememberId_thenMarksItDone() {
        AppMemoryService memory = service(store);
        when(store.searchByTypeAndMetadata(eq(MemoryDocument.MemoryType.MEMORY_MARKER), anyString(), anyString(),
                anyString(), anyInt())).thenReturn(List.of());

        assertThat(memory.claimCatchUp("notes", 1)).isTrue();
        assertThat(memory.claimCatchUp("notes", 1)).as("already under way").isFalse();
        assertThat(memory.claimCatchUp("notes", 2)).as("another version is another catch-up").isTrue();

        Map<String, String> records = new LinkedHashMap<>();
        for (int i = 0; i < BaseAppMemoryService.CATCH_UP_BATCH + 3; i++) {
            records.put("n" + i, "Note " + i);
        }
        records.put("blank", " ");
        memory.catchUp("notes", 1, records);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MemoryDocument>> batches = ArgumentCaptor.forClass(List.class);
        verify(store, times(2)).storeAll(batches.capture());
        assertThat(batches.getAllValues().getFirst()).hasSize(BaseAppMemoryService.CATCH_UP_BATCH);
        assertThat(batches.getAllValues().getLast()).hasSize(3);
        ArgumentCaptor<MemoryDocument> marker = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store).store(marker.capture());
        assertThat(marker.getValue().getType()).isEqualTo(MemoryDocument.MemoryType.MEMORY_MARKER);
        assertThat(marker.getValue().getExtraMetadata()).containsEntry(BaseAppMemoryService.FIELD_CAUGHT_UP, "notes@1");

        // The same record remembered later replaces the caught-up one.
        memory.remember("notes", "n0", "Note 0, edited");
        ArgumentCaptor<MemoryDocument> remembered = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(remembered.capture());
        assertThat(remembered.getAllValues().getLast().getId()).isEqualTo(batches.getAllValues().getFirst().getFirst().getId());

        // Done: the claim is released, and the marker found answers the next check.
        when(store.searchByTypeAndMetadata(eq(MemoryDocument.MemoryType.MEMORY_MARKER), eq(BaseAppMemoryService.FIELD_CAUGHT_UP),
                eq("notes@1"), anyString(), anyInt())).thenReturn(List.of(marker.getValue()));
        assertThat(memory.claimCatchUp("notes", 1)).isFalse();
    }

    @Test
    void aClaimNeverAnswered_goesStale_andAFailedCatchUpLeavesNoMarker() {
        AppMemoryService memory = service(store);
        when(store.searchByTypeAndMetadata(any(), anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());

        assertThat(memory.claimCatchUp("diary", 1)).isTrue();
        now.set(now.get().plus(BaseAppMemoryService.CLAIM_TIMEOUT).plus(Duration.ofSeconds(1)));
        assertThat(memory.claimCatchUp("diary", 1)).as("the app never sent its records").isTrue();

        doThrow(new IllegalStateException("embedding down")).when(store).storeAll(any());
        assertThatThrownBy(() -> memory.catchUp("diary", 1, Map.of("e1", "Entry."))).isInstanceOf(IllegalStateException.class);
        verify(store, never()).store(any());
        assertThat(memory.claimCatchUp("diary", 1)).as("asked again next time").isTrue();
    }

    // No shared buckets: a claim and a marker are the acting profile's own.
    @Test
    void catchUpClaims_arePerProfile_andNothingIsClaimedWithoutAStore() {
        AppMemoryService memory = service(store);
        when(store.searchByTypeAndMetadata(any(), anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());
        assertThat(memory.claimCatchUp("task", 1)).isTrue();
        profile.set("bob");
        assertThat(memory.claimCatchUp("task", 1)).isTrue();

        assertThat(service(null).claimCatchUp("task", 1)).isFalse();
    }

    // Erasing a person: everything of theirs in the store goes, and a catch-up of theirs under way is dropped.
    @Test
    void forgetEverything_deletesTheProfilesWholeMemory_andDropsItsClaims() {
        AppMemoryService memory = service(store);
        when(store.searchByTypeAndMetadata(any(), anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());
        assertThat(memory.claimCatchUp("notes", 1)).isTrue();
        profile.set("bob");
        assertThat(memory.claimCatchUp("notes", 1)).isTrue();
        profile.set("alice");

        memory.forgetEverything();

        verify(store).deleteAll();
        assertThat(memory.claimCatchUp("notes", 1)).isTrue();
        profile.set("bob");
        assertThat(memory.claimCatchUp("notes", 1)).isFalse();
    }

    @Test
    void forgetEverything_withoutAVectorStore_isANoOp() {
        service(null).forgetEverything();
    }
}
