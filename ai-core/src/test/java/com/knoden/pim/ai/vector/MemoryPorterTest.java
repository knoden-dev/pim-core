package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemoryPorterTest {

    private static final UUID CONVERSATION = UUID.fromString("7f0c0a1e-0000-4000-8000-000000000001");
    private static final Instant WHEN = Instant.parse("2025-05-06T07:08:09Z");

    private final AtomicReference<String> profile = new AtomicReference<>("alice");
    private final VectorStoreService store = mock(VectorStoreService.class);

    @TempDir Path folder;

    private MemoryPorter porter(VectorStoreService available) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (available != null) {
            beans.addBean("vectorStoreService", available);
        }
        return new MemoryPorter(beans.getBeanProvider(VectorStoreService.class), profile::get, 100, 1000);
    }

    private static MemoryDocument doc(String id, MemoryDocument.MemoryType type, String owner, String text) {
        return MemoryDocument.builder().id(id).type(type).userId(owner).text(text).timestamp(WHEN).source("chat").build();
    }

    private List<MemoryDocument> alicesMemory() {
        return List.of(
                MemoryDocument.builder().id("f1").type(MemoryDocument.MemoryType.FACT).userId("alice")
                        .text("Alice likes tea.").timestamp(WHEN).source("chat").metadata("citation", "Notebook, page 2")
                        .metadata("distance", 0.4).build(),
                MemoryDocument.builder().id("s1").type(MemoryDocument.MemoryType.CONVERSATION_SUMMARY).userId("alice")
                        .text("We planned the trip.").conversationId(CONVERSATION).timestamp(WHEN).build(),
                doc("r1", MemoryDocument.MemoryType.APP_RECORD, "alice", "A note."),
                doc("m1", MemoryDocument.MemoryType.MEMORY_MARKER, "alice", "PIM memory has the notes records."),
                doc("d1", MemoryDocument.MemoryType.DOCUMENT_FILE, "alice", "Lease, clause 4."));
    }

    private Path exported() {
        when(store.allOfProfile(anyInt())).thenReturn(alicesMemory());
        porter(store).exportTo(folder);
        return folder;
    }

    @Test
    void export_writesWhatMoves_withoutItsOwner_andLeavesWhatIsRebuilt() throws IOException {
        int written = porter(store).exportTo(exported());

        assertThat(written).isEqualTo(2);
        String lines = Files.readString(folder.resolve(MemoryPorter.FILE));
        assertThat(lines).contains("Alice likes tea.", "We planned the trip.", "Notebook, page 2")
                .doesNotContain("alice\"", "userId", "A note.", "Lease", "distance");
    }

    @Test
    void export_refusesAMemoryThatIsntTheProfiles() {
        when(store.allOfProfile(anyInt())).thenReturn(List.of(doc("x", MemoryDocument.MemoryType.FACT, "carol", "Carol's.")));

        assertThatThrownBy(() -> porter(store).exportTo(folder)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void import_storesEachMemoryAnew_underIdsOfTheNewOwner() {
        exported();
        profile.set("bob");
        VectorStoreService bobs = mock(VectorStoreService.class);
        when(bobs.allOfProfile(anyInt())).thenReturn(List.of());

        MemoryPorter.Imported imported = porter(bobs).importFrom(folder);

        assertThat(imported.documents()).isEqualTo(2);
        assertThat(imported.leftOut()).isEmpty();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MemoryDocument>> stored = ArgumentCaptor.forClass(List.class);
        verify(bobs, org.mockito.Mockito.atLeastOnce()).storeAll(stored.capture());
        List<MemoryDocument> facts = stored.getAllValues().stream().flatMap(List::stream).toList();
        assertThat(facts).singleElement().satisfies(fact -> {
            assertThat(fact.getText()).isEqualTo("Alice likes tea.");
            assertThat(fact.getType()).isEqualTo(MemoryDocument.MemoryType.FACT);
            assertThat(fact.getId()).isNotEqualTo("f1");
            assertThat(fact.getTimestamp()).isEqualTo(WHEN);
            assertThat(fact.getSource()).isEqualTo("chat");
            assertThat(fact.getExtraMetadata()).containsEntry("citation", "Notebook, page 2").doesNotContainKey("distance");
        });
        verify(bobs).storeConversation(CONVERSATION, "We planned the trip.");
    }

    @Test
    void import_intoAMemoryThatHasSomethingThatMoves_isRefused() {
        exported();
        profile.set("bob");
        VectorStoreService bobs = mock(VectorStoreService.class);
        when(bobs.allOfProfile(anyInt())).thenReturn(List.of(doc("b", MemoryDocument.MemoryType.FACT, "bob", "Bob's own.")));

        assertThatThrownBy(() -> porter(bobs).importFrom(folder)).isInstanceOf(MemoryImportRefused.class);
        verify(bobs, never()).storeAll(any());
    }

    // An app's records caught up before the import aren't what moves, so they don't block it.
    @Test
    void import_intoAMemoryWithOnlyRebuiltRecords_goesAhead() {
        exported();
        profile.set("bob");
        VectorStoreService bobs = mock(VectorStoreService.class);
        when(bobs.allOfProfile(anyInt())).thenReturn(List.of(doc("r", MemoryDocument.MemoryType.APP_RECORD, "bob", "A record.")));

        assertThat(porter(bobs).importFrom(folder).documents()).isEqualTo(2);
    }

    @Test
    void import_leavesOutKindsThisPimDoesntKeep_andSkipsRebuiltOnesAFileShouldntHave() throws IOException {
        Files.writeString(folder.resolve(MemoryPorter.SUMMARY), "{\"format\":1,\"documents\":3}");
        Files.writeString(folder.resolve(MemoryPorter.FILE), String.join("\n",
                "{\"id\":\"a\",\"type\":\"FACT\",\"text\":\"Kept.\"}",
                "{\"id\":\"b\",\"type\":\"HOLOGRAM\",\"text\":\"From the future.\"}",
                "{\"id\":\"c\",\"type\":\"APP_RECORD\",\"text\":\"Smuggled record.\"}") + "\n");
        when(store.allOfProfile(anyInt())).thenReturn(List.of());

        MemoryPorter.Imported imported = porter(store).importFrom(folder);

        assertThat(imported.leftOut()).containsExactly("Memories of a kind this PIM doesn't keep (HOLOGRAM)");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MemoryDocument>> stored = ArgumentCaptor.forClass(List.class);
        verify(store, org.mockito.Mockito.atLeastOnce()).storeAll(stored.capture());
        assertThat(stored.getAllValues().stream().flatMap(List::stream).map(MemoryDocument::getText)).containsExactly("Kept.");
    }

    @Test
    void import_ofAFileThatDoesntAddUp_orIsTooBig_orTooNew_isRefused() throws IOException {
        when(store.allOfProfile(anyInt())).thenReturn(List.of());
        List<String[]> cases = new ArrayList<>();
        cases.add(new String[]{"{\"format\":1,\"documents\":2}", "{\"id\":\"a\",\"type\":\"FACT\",\"text\":\"One.\"}"});
        cases.add(new String[]{"{\"format\":1,\"documents\":1}", "{\"id\":\"a\",\"type\":\"FACT\",\"text\":\"" + "x".repeat(1001) + "\"}"});
        cases.add(new String[]{"{\"format\":1,\"documents\":101}", "{\"id\":\"a\",\"type\":\"FACT\",\"text\":\"One.\"}"});
        cases.add(new String[]{"{\"format\":2,\"documents\":1}", "{\"id\":\"a\",\"type\":\"FACT\",\"text\":\"One.\"}"});
        cases.add(new String[]{"{\"format\":1,\"documents\":1}", "[1,2,3]"});
        for (String[] bad : cases) {
            Files.writeString(folder.resolve(MemoryPorter.SUMMARY), bad[0]);
            Files.writeString(folder.resolve(MemoryPorter.FILE), bad[1] + "\n");
            assertThatThrownBy(() -> porter(store).importFrom(folder)).as(bad[0]).isInstanceOf(MemoryImportRefused.class);
        }
    }

    @Test
    void anExportWithoutMemory_importsNothing() {
        assertThat(porter(store).importFrom(folder)).isEqualTo(new MemoryPorter.Imported(0, List.of()));
    }

    @Test
    void aPimWithoutMemory_exportsNone_andSaysItLeftMemoryOut() {
        exported();

        assertThat(porter(null).exportTo(folder.resolve("other"))).isZero();
        assertThat(porter(null).importFrom(folder).leftOut()).containsExactly("The AI's memory, which this PIM doesn't keep");
    }
}
