package com.knoden.pim.storage.database;

import com.knoden.pim.storage.database.entity.StorageData;
import com.knoden.pim.storage.database.repository.StorageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessException;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit tests for BaseDatabaseStorageService.
 * Tests update, delete operations, validation, and error handling.
 */
@ExtendWith(MockitoExtension.class)
class BaseDatabaseStorageServiceTest {

    @Mock
    private StorageRepository repository;

    private TestBaseDatabaseStorageService service;

    @BeforeEach
    void setUp() {
        service = new TestBaseDatabaseStorageService(repository);
    }

    /**
     * Concrete implementation for testing the abstract class.
     */
    private static class TestBaseDatabaseStorageService extends BaseDatabaseStorageService {
        public TestBaseDatabaseStorageService(StorageRepository repository) {
            super(repository);
        }
    }

    @Test
    void update_WithValidKeyAndData_ShouldUpdateExistingRecord() {
        // Given
        String key = "test-key";
        byte[] data = "updated-data".getBytes();
        Map<String, String> metadata = Map.of("version", "2.0");

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("old-data".getBytes())
                .metadata(Map.of("version", "1.0"))
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(key, data, metadata);

        // Then
        assertThat(result).isEqualTo(1);
        verify(repository).findByKey(key);
        verify(repository).save(existingData);
        assertThat(existingData.getData()).isEqualTo(data);
        assertThat(existingData.getMetadata()).isEqualTo(metadata);
    }

    @Test
    void update_WithNullMetadata_ShouldUpdateDataOnly() {
        // Given
        String key = "test-key";
        byte[] data = "updated-data".getBytes();

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("old-data".getBytes())
                .metadata(Map.of("version", "1.0"))
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(key, data, null);

        // Then
        assertThat(result).isEqualTo(1);
        verify(repository).save(existingData);
        assertThat(existingData.getData()).isEqualTo(data);
        assertThat(existingData.getMetadata()).isNull();
    }

    @Test
    void update_WithoutMetadataParameter_ShouldCallUpdateWithNullMetadata() {
        // Given
        String key = "test-key";
        byte[] data = "updated-data".getBytes();

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("old-data".getBytes())
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(key, data);

        // Then
        assertThat(result).isEqualTo(1);
        verify(repository).findByKey(key);
        verify(repository).save(existingData);
    }

    @Test
    void update_WhenRecordNotFound_ShouldReturnZero() {
        // Given
        String key = "non-existent-key";
        byte[] data = "data".getBytes();

        when(repository.findByKey(key)).thenReturn(Optional.empty());

        // When
        int result = service.update(key, data, null);

        // Then
        assertThat(result).isZero();
        verify(repository).findByKey(key);
        verify(repository, never()).save(any());
    }

    @Test
    void update_WhenDataAccessExceptionOccurs_ShouldReturnZero() {
        // Given
        String key = "test-key";
        byte[] data = "data".getBytes();

        when(repository.findByKey(key)).thenThrow(new DataAccessException("Database error") {});

        // When
        int result = service.update(key, data, null);

        // Then
        assertThat(result).isZero();
        verify(repository).findByKey(key);
        verify(repository, never()).save(any());
    }

    @Test
    void update_WithEmptyKey_ShouldThrowIllegalArgumentException() {
        // Given
        String emptyKey = "";
        byte[] data = "data".getBytes();

        // When/Then
        assertThatThrownBy(() -> service.update(emptyKey, data, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");

        verify(repository, never()).findByKey(any());
    }

    @Test
    void update_WithNullKey_ShouldThrowIllegalArgumentException() {
        // Given
        byte[] data = "data".getBytes();

        // When/Then
        assertThatThrownBy(() -> service.update(null, data, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");

        verify(repository, never()).findByKey(any());
    }

    @Test
    void update_WithNullData_ShouldThrowIllegalArgumentException() {
        // Given
        String key = "test-key";

        // When/Then
        assertThatThrownBy(() -> service.update(key, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Data must not be null");

        verify(repository, never()).findByKey(any());
    }

    @Test
    void update_WithBlankKey_ShouldThrowIllegalArgumentException() {
        // Given
        String blankKey = "   ";
        byte[] data = "data".getBytes();

        // When/Then
        assertThatThrownBy(() -> service.update(blankKey, data, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");
    }

    @Test
    void delete_WithValidKey_ShouldDeleteRecord() {
        // Given
        String key = "test-key";

        StorageData existing = StorageData.builder().key(key).data("x".getBytes()).build();
        when(repository.findByKey(key)).thenReturn(Optional.of(existing));

        // When
        boolean result = service.delete(key);

        // Then
        assertThat(result).isTrue();
        verify(repository).delete(existing);
    }

    @Test
    void delete_WhenDataAccessExceptionOccurs_ShouldReturnFalse() {
        // Given
        String key = "test-key";

        StorageData existing = StorageData.builder().key(key).data("x".getBytes()).build();
        when(repository.findByKey(key)).thenReturn(Optional.of(existing));
        doThrow(new DataAccessException("Database error") {}).when(repository).delete(existing);

        // When
        boolean result = service.delete(key);

        // Then
        assertThat(result).isFalse();
        verify(repository).delete(existing);
    }

    @Test
    void delete_WithNonExistentKey_ShouldReturnFalseWithoutDeleting() {
        // Regression: delete() used to call deleteById unconditionally (a silent no-op for a
        // missing id) and return true, misreporting success for a key that was never deleted.
        String key = "does-not-exist";
        when(repository.findByKey(key)).thenReturn(Optional.empty());

        boolean result = service.delete(key);

        assertThat(result).isFalse();
        verify(repository, never()).delete(any(StorageData.class));
    }

    @Test
    void delete_WithEmptyKey_ShouldThrowIllegalArgumentException() {
        // Given
        String emptyKey = "";

        // When/Then
        assertThatThrownBy(() -> service.delete(emptyKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");

        verify(repository, never()).delete(any(StorageData.class));
    }

    @Test
    void delete_WithNullKey_ShouldThrowIllegalArgumentException() {
        // When/Then
        assertThatThrownBy(() -> service.delete(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");

        verify(repository, never()).delete(any(StorageData.class));
    }

    @Test
    void delete_WithBlankKey_ShouldThrowIllegalArgumentException() {
        // Given
        String blankKey = "   ";

        // When/Then
        assertThatThrownBy(() -> service.delete(blankKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Key must not be empty");
    }

    @Test
    void update_WithEmptyMetadata_ShouldUpdateSuccessfully() {
        // Given
        String key = "test-key";
        byte[] data = "data".getBytes();
        Map<String, String> emptyMetadata = new HashMap<>();

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("old-data".getBytes())
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(key, data, emptyMetadata);

        // Then
        assertThat(result).isEqualTo(1);
        assertThat(existingData.getMetadata()).isEqualTo(emptyMetadata);
    }

    @Test
    void update_WithLargeData_ShouldUpdateSuccessfully() {
        // Given
        String key = "test-key";
        byte[] largeData = new byte[10_000];
        for (int i = 0; i < largeData.length; i++) {
            largeData[i] = (byte) (i % 256);
        }

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("small".getBytes())
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(key, largeData, null);

        // Then
        assertThat(result).isEqualTo(1);
        assertThat(existingData.getData()).isEqualTo(largeData);
    }

    @Test
    void update_WithSpecialCharactersInKey_ShouldUpdateSuccessfully() {
        // Given
        String specialKey = "key-with-special_chars.123@#";
        byte[] data = "data".getBytes();

        StorageData existingData = StorageData.builder()
                .key(specialKey)
                .data("old".getBytes())
                .build();

        when(repository.findByKey(specialKey)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class))).thenReturn(existingData);

        // When
        int result = service.update(specialKey, data, null);

        // Then
        assertThat(result).isEqualTo(1);
    }

    @Test
    void update_WhenSaveThrowsException_ShouldReturnZero() {
        // Given
        String key = "test-key";
        byte[] data = "data".getBytes();

        StorageData existingData = StorageData.builder()
                .key(key)
                .data("old".getBytes())
                .build();

        when(repository.findByKey(key)).thenReturn(Optional.of(existingData));
        when(repository.save(any(StorageData.class)))
                .thenThrow(new DataAccessException("Save failed") {});

        // When
        int result = service.update(key, data, null);

        // Then
        assertThat(result).isZero();
    }
}
