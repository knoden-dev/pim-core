package com.knoden.pim.storage;

import com.knoden.pim.events.ConversationSaveObserver;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import com.knoden.pim.storage.file.FileRefused;
import com.knoden.pim.storage.file.FileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The storage Messenger answers every file command with its typed follow-up. */
@ExtendWith(MockitoExtension.class)
class FileMessagesTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private ConversationRepository conversationRepository;
    @Mock private ConversationMarkdownGenerator markdownGenerator;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private ObjectProvider<ConversationSaveObserver> observers;
    @Mock private FileStorage files;
    @Mock private com.knoden.pim.storage.usage.UsageCounts usageCounts;

    private DefaultStorageEventService storage;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        storage = new DefaultStorageEventService(publisher, null, conversationRepository, markdownGenerator,
                transactionManager, observers, files, usageCounts, null);
    }

    private Object sent() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        return captor.getValue();
    }

    @Test
    void storeAnswersFileStored() {
        when(files.store("notes", "a.txt", new byte[]{1, 2})).thenReturn(2L);
        when(files.locate("notes", "a.txt")).thenReturn(java.nio.file.Path.of("/srv/pim/files/profile-alice/notes/a.txt"));

        storage.onStoreFile(new StorageMessage.StoreFile(id, "notes", "a.txt", new byte[]{1, 2}));

        assertThat(sent()).isEqualTo(new StorageMessage.FileStored(id, "notes", "a.txt", 2,
                "/srv/pim/files/profile-alice/notes/a.txt"));
    }

    @Test
    void aRefusalIsSentWithItsReason() {
        when(files.store("notes", "../a", new byte[]{1})).thenThrow(new FileRefused("That file name isn't allowed."));

        storage.onStoreFile(new StorageMessage.StoreFile(id, "notes", "../a", new byte[]{1}));

        assertThat(sent()).isEqualTo(new StorageMessage.FileStoreFailed(id, "notes", "../a", "That file name isn't allowed."));
    }

    @Test
    void aFileSystemFaultIsSentWithoutItsDetails() {
        when(files.read("notes", "a.txt")).thenThrow(new UncheckedIOException(new IOException("/srv/pim/files: disk full")));

        storage.onReadFile(new StorageMessage.ReadFile(id, "notes", "a.txt"));

        assertThat(sent()).isEqualTo(new StorageMessage.FileReadFailed(id, "notes", "a.txt", "I couldn't open that file."));
    }

    @Test
    void readAnswersFileReadWithTheBytes() {
        when(files.read("notes", "a.txt")).thenReturn(new byte[]{7});

        storage.onReadFile(new StorageMessage.ReadFile(id, "notes", "a.txt"));

        assertThat(sent()).isInstanceOfSatisfying(StorageMessage.FileRead.class,
                read -> assertThat(read.content()).containsExactly(7));
    }

    @Test
    void deleteAnswersFileDeleted() {
        storage.onDeleteFile(new StorageMessage.DeleteFile(id, "notes", "a.txt"));

        verify(files).delete("notes", "a.txt");
        assertThat(sent()).isEqualTo(new StorageMessage.FileDeleted(id, "notes", "a.txt"));
    }

    @Test
    void aFailedDeleteAnswersFileDeleteFailed() {
        doThrow(new FileRefused("That's a folder, not a file.")).when(files).delete("notes", "exports");

        storage.onDeleteFile(new StorageMessage.DeleteFile(id, "notes", "exports"));

        assertThat(sent()).isEqualTo(new StorageMessage.FileDeleteFailed(id, "notes", "exports", "That's a folder, not a file."));
    }

    @Test
    void listAnswersFilesListed() {
        when(files.list("notes", "")).thenReturn(List.of("a.txt", "b/c.txt"));

        storage.onListFiles(new StorageMessage.ListFiles(id, "notes", ""));

        assertThat(sent()).isEqualTo(new StorageMessage.FilesListed(id, "notes", "", List.of("a.txt", "b/c.txt")));
    }

    @Test
    void describeAndFindAnswerWithTheirFollowUps() {
        when(files.describe("documents", List.of("/a", "/b")))
                .thenReturn(List.of(new FileStorage.KeptFileInfo("/a", "uploads/x.pdf", "Lease.pdf")));

        storage.onDescribeFiles(new StorageMessage.DescribeFiles(id, "documents", List.of("/a", "/b")));

        assertThat(sent()).isEqualTo(new StorageMessage.FilesDescribed(id, "documents",
                List.of(new StorageMessage.DescribedFile("/a", "uploads/x.pdf", "Lease.pdf"))));
    }

    @Test
    void findAnswersWithTheLocationOrNone() {
        when(files.findByShownName("documents", "uploads", "Gone.pdf")).thenReturn(java.util.Optional.empty());

        storage.onFindFile(new StorageMessage.FindFile(id, "documents", "uploads", "Gone.pdf"));

        assertThat(sent()).isEqualTo(new StorageMessage.FileFound(id, "documents", null));
    }

    @Test
    void contentIsCopiedInAndOutAndNeverPrinted() {
        byte[] content = {1, 2, 3};
        StorageMessage.StoreFile command = new StorageMessage.StoreFile(id, "notes", "a.txt", content);
        content[0] = 9;
        command.content()[1] = 9;

        assertThat(command.content()).containsExactly(1, 2, 3);
        assertThat(command.toString()).contains("bytes=3").doesNotContain("[B@");
    }
}
