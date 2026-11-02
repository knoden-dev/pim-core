package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.knoden.pim.workspaces.catalog.CatalogKeys.catalog;
import static com.knoden.pim.workspaces.catalog.CatalogKeys.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiCatalogStoreTest {

    @TempDir
    Path dir;

    private final CatalogKeys publisher = CatalogKeys.p256();
    private final PimiCatalogVerifier verifier = new PimiCatalogVerifier(List.of(publisher.publicKey()));

    @Test
    void anAcceptedCatalog_isReadBackVerified() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] bytes = catalog(3, entry("diary", "ab".repeat(32)));

        store.accept(bytes, publisher.sign(bytes));

        assertThat(new PimiCatalogStore(dir, verifier).current()).hasValueSatisfying(catalog -> {
            assertThat(catalog.sequence()).isEqualTo(3);
            assertThat(catalog.pimi("diary")).isPresent();
        });
    }

    @Test
    void anOlderCatalog_cantReplaceANewerOne() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] newer = catalog(5, entry("diary", "ab".repeat(32)));
        byte[] older = catalog(4, entry("diary", "cd".repeat(32)));
        store.accept(newer, publisher.sign(newer));

        assertThatThrownBy(() -> store.accept(older, publisher.sign(older)))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("older");
        assertThat(store.current().orElseThrow().pimi("diary").orElseThrow().sha256()).isEqualTo("ab".repeat(32));
    }

    @Test
    void theSameSequence_isAcceptedOnlyForTheSameBytes() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] first = catalog(5, entry("diary", "ab".repeat(32)));
        byte[] other = catalog(5, entry("diary", "cd".repeat(32)));
        store.accept(first, publisher.sign(first));

        store.accept(first, publisher.sign(first));
        assertThatThrownBy(() -> store.accept(other, publisher.sign(other)))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("same sequence");
    }

    @Test
    void aNewerCatalog_replacesTheKeptOne() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] first = catalog(5, entry("diary", "ab".repeat(32)));
        byte[] next = catalog(6, entry("diary", "cd".repeat(32)));
        store.accept(first, publisher.sign(first));

        store.accept(next, publisher.sign(next));

        assertThat(store.current().orElseThrow().sequence()).isEqualTo(6);
    }

    @Test
    void aBadlySignedCatalog_isNotKept() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] bytes = catalog(1, entry("diary", "ab".repeat(32)));

        assertThatThrownBy(() -> store.accept(bytes, CatalogKeys.p256().sign(bytes))).isInstanceOf(PimiCatalogException.class);
        assertThat(store.current()).isEmpty();
        assertThat(Files.exists(dir.resolve(PimiCatalogStore.FILE))).isFalse();
    }

    @Test
    void aCatalogEditedOnDisk_countsAsNone() throws IOException {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] bytes = catalog(1, entry("diary", "ab".repeat(32)));
        store.accept(bytes, publisher.sign(bytes));
        Path file = dir.resolve(PimiCatalogStore.FILE);

        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8).replace("ab", "cd"), StandardCharsets.UTF_8);

        assertThat(store.current()).isEmpty();
    }

    @Test
    void thePublishedOneFileForm_isAccepted_andAFileWithoutASignatureLineIsNot() {
        PimiCatalogStore store = new PimiCatalogStore(dir, verifier);
        byte[] bytes = catalog(9, entry("diary", "ab".repeat(32)));

        assertThat(store.acceptSigned(PimiCatalogStore.signedForm(bytes, publisher.sign(bytes))).sequence()).isEqualTo(9);
        assertThat(store.current().orElseThrow().sequence()).isEqualTo(9);
        assertThatThrownBy(() -> store.acceptSigned("no newline here".getBytes(StandardCharsets.US_ASCII)))
                .isInstanceOf(PimiCatalogException.class);
    }
}
