package com.knoden.pim.storage.database;

import com.knoden.pim.storage.database.entity.StorageData;
import com.knoden.pim.storage.database.repository.StorageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression coverage for store()'s re-store-an-existing-key path: it used to always build a
 * fresh, version-less StorageData, which Spring Data's @Version handling treats as always "new"
 * regardless of whether the @Id already exists - repository.save() called persist() instead of
 * merge() every time, so re-storing an already-existing key threw a primary-key constraint
 * violation instead of overwriting it.
 */
@ExtendWith(MockitoExtension.class)
class DefaultDatabaseStorageServiceTest {

    @Mock
    private StorageRepository repository;

    private DefaultDatabaseStorageService service;

    @Test
    void store_keyDoesNotExistYet_buildsAFreshRecord() {
        service = new DefaultDatabaseStorageService(repository);
        when(repository.findByKey("new-key")).thenReturn(Optional.empty());

        service.store("new-key", "hello".getBytes());

        ArgumentCaptor<StorageData> captor = ArgumentCaptor.forClass(StorageData.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getKey()).isEqualTo("new-key");
        assertThat(captor.getValue().getVersion()).isNull();
        assertThat(captor.getValue().getData()).isEqualTo("hello".getBytes());
    }

    @Test
    void store_keyAlreadyExists_reusesTheExistingRecordSoItsVersionSurvives() {
        service = new DefaultDatabaseStorageService(repository);
        StorageData existing = StorageData.builder().key("existing-key").data("old".getBytes()).version(3L).build();
        when(repository.findByKey("existing-key")).thenReturn(Optional.of(existing));

        service.store("existing-key", "new data".getBytes());

        ArgumentCaptor<StorageData> captor = ArgumentCaptor.forClass(StorageData.class);
        verify(repository).save(captor.capture());
        // Same instance/version as the loaded row - repository.save() will merge(), not persist(),
        // so this doesn't throw a primary-key constraint violation the way the old
        // always-fresh-builder version did.
        assertThat(captor.getValue().getVersion()).isEqualTo(3L);
        assertThat(captor.getValue().getData()).isEqualTo("new data".getBytes());
    }
}
