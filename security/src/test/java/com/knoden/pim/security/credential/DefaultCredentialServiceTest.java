package com.knoden.pim.security.credential;

import com.knoden.pim.events.data.CredentialEventData;
import com.knoden.pim.security.password.PasswordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultCredentialServiceTest {

    @Mock private PasswordService passwordService;
    @Mock private CredentialRepository credentialRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private DefaultCredentialService service;

    @BeforeEach
    void setUp() {
        service = new DefaultCredentialService(passwordService, credentialRepository, passwordEncoder);
    }

    private CredentialRecord record(Long id, String username, String passwordHash, int failedAttempts,
                                     LocalDateTime lastFailedAttempt, LocalDateTime lastPasswordChange) {
        return CredentialRecord.builder()
                .id(id)
                .username(username)
                .passwordHash(passwordHash)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .lastPasswordChange(lastPasswordChange != null ? lastPasswordChange : LocalDateTime.now())
                .failedAttempts(failedAttempts)
                .lastFailedAttempt(lastFailedAttempt)
                .version(0L)
                .build();
    }

    @Test
    void createCredential_persistsViaRepository_ratherThanInMemoryOnly() throws Exception {
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("s3cret!!!")).thenReturn("encoded-hash");
        when(credentialRepository.save(any(CredentialRecord.class)))
                .thenAnswer(inv -> {
                    CredentialRecord r = inv.getArgument(0);
                    r.setId(1L);
                    return r;
                });

        CredentialEventData created = service.createCredential("alice", "s3cret!!!");

        ArgumentCaptor<CredentialRecord> captor = ArgumentCaptor.forClass(CredentialRecord.class);
        verify(credentialRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("alice");
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("encoded-hash");
        assertThat(created.getId()).isEqualTo(1L);
    }

    @Test
    void createCredential_usernameAlreadyExists_throwsAndNeverSaves() {
        when(credentialRepository.findByUsernameIgnoreCase("alice"))
                .thenReturn(Optional.of(record(1L, "alice", "hash", 0, null, null)));

        assertThatThrownBy(() -> service.createCredential("alice", "s3cret!!!"))
                .isInstanceOf(IllegalStateException.class);
        verify(credentialRepository, never()).save(any());
    }

    @Test
    void createCredential_mixedCaseUsername_normalizedToLowercaseBeforePersisting() throws Exception {
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("s3cret!!!")).thenReturn("encoded-hash");
        when(credentialRepository.save(any(CredentialRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        service.createCredential("Alice", "s3cret!!!");

        ArgumentCaptor<CredentialRecord> captor = ArgumentCaptor.forClass(CredentialRecord.class);
        verify(credentialRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("alice");
    }

    @Test
    void createCredential_concurrentDuplicateRace_dbConstraintBackstopThrowsIllegalState() {
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("s3cret!!!")).thenReturn("encoded-hash");
        when(credentialRepository.save(any(CredentialRecord.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service.createCredential("alice", "s3cret!!!"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void verifyCredential_correctPassword_resetsFailedAttemptsAndReturnsTrue() {
        CredentialRecord existing = record(1L, "alice", "encoded-hash", 2,
                LocalDateTime.now().minusMinutes(5), LocalDateTime.now().minusDays(1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("s3cret!!!", "encoded-hash")).thenReturn(true);

        boolean verified = service.verifyCredential("alice", "s3cret!!!");

        assertThat(verified).isTrue();
        verify(credentialRepository).clearFailedAttempts(1L);
        verify(credentialRepository, never()).save(any(CredentialRecord.class));
    }

    // Found live (PIM Gov, 2026-10-24): two sign-ins of one user at the same moment both saved the
    // record, and the second failed on its version - one device's connection was refused.
    @Test
    void verifyCredential_correctPasswordWithNothingToClear_writesNothing() {
        CredentialRecord existing = record(1L, "alice", "encoded-hash", 0, null, LocalDateTime.now().minusDays(1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("s3cret!!!", "encoded-hash")).thenReturn(true);

        assertThat(service.verifyCredential("alice", "s3cret!!!")).isTrue();

        verify(credentialRepository, never()).save(any(CredentialRecord.class));
        verify(credentialRepository, never()).clearFailedAttempts(any());
        verify(credentialRepository, never()).upgradePasswordHash(any(), any(), any(), any());
    }

    @Test
    void verifyCredential_olderHash_isUpgradedOnlyIfStillTheSame() {
        CredentialRecord existing = record(1L, "alice", "old-hash", 0, null, LocalDateTime.now().minusDays(1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("s3cret!!!", "old-hash")).thenReturn(true);
        when(passwordEncoder.upgradeEncoding("old-hash")).thenReturn(true);
        when(passwordEncoder.encode("s3cret!!!")).thenReturn("new-hash");

        assertThat(service.verifyCredential("alice", "s3cret!!!")).isTrue();

        verify(credentialRepository).upgradePasswordHash(eq(1L), eq("old-hash"), eq("new-hash"), any(LocalDateTime.class));
        verify(credentialRepository, never()).save(any(CredentialRecord.class));
    }

    @Test
    void verifyCredential_wrongPassword_recordsFailedAttempt() {
        CredentialRecord existing = record(1L, "alice", "encoded-hash", 0, null, LocalDateTime.now().minusDays(1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("wrong", "encoded-hash")).thenReturn(false);

        boolean verified = service.verifyCredential("alice", "wrong");

        assertThat(verified).isFalse();
        // One atomic increment, so parallel wrong guesses are all counted toward the lockout.
        verify(credentialRepository).recordFailedAttempt(eq(1L), any(LocalDateTime.class));
        verify(credentialRepository, never()).save(any(CredentialRecord.class));
    }

    @Test
    void verifyCredential_accountLocked_refusesEvenTheRightPasswordAfterTheSameWork() {
        CredentialRecord locked = record(1L, "alice", "encoded-hash", 5,
                LocalDateTime.now().minusMinutes(1), LocalDateTime.now().minusDays(1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(locked));
        when(passwordService.verifyPassword("s3cret!!!", "encoded-hash")).thenReturn(true);

        boolean verified = service.verifyCredential("alice", "s3cret!!!");

        assertThat(verified).isFalse();
        // The check still runs, so a locked account answers as slowly as any other.
        verify(passwordService).verifyPassword("s3cret!!!", "encoded-hash");
        verify(credentialRepository, never()).clearFailedAttempts(any());
        verify(credentialRepository, never()).recordFailedAttempt(any(), any());
    }

    @Test
    void verifyCredential_passwordExpired_returnsFalse() {
        CredentialRecord expired = record(1L, "alice", "encoded-hash", 0, null,
                LocalDateTime.now().minusDays(BaseCredentialService.PASSWORD_EXPIRATION_DAYS + 1));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(expired));
        when(passwordService.verifyPassword("s3cret!!!", "encoded-hash")).thenReturn(true);

        boolean verified = service.verifyCredential("alice", "s3cret!!!");

        assertThat(verified).isFalse();
        verify(passwordService).verifyPassword("s3cret!!!", "encoded-hash");
    }

    @Test
    void verifyCredential_unknownUsername_checksAgainstARealHashMadeOnce() {
        when(credentialRepository.findByUsernameIgnoreCase("ghost")).thenReturn(Optional.empty());
        when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");

        assertThat(service.verifyCredential("ghost", "whatever")).isFalse();
        assertThat(service.verifyCredential("ghost", "again")).isFalse();

        // A real hash in the configured algorithm, so the check costs what a real one does;
        // checking the password against itself returned at once (it is not a hash).
        verify(passwordService).verifyPassword("whatever", "dummy-hash");
        verify(passwordService).verifyPassword("again", "dummy-hash");
        verify(passwordEncoder, times(1)).encode(anyString());
    }

    @Test
    void verifyCredential_databaseFault_failsClosed() {
        when(credentialRepository.findByUsernameIgnoreCase("alice"))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));

        assertThat(service.verifyCredential("alice", "s3cret!!!")).isFalse();
    }

    @Test
    void updatePassword_correctCurrentPassword_updatesHashAndClearsLockout() {
        CredentialRecord existing = record(1L, "alice", "old-hash", 3,
                LocalDateTime.now().minusMinutes(1), LocalDateTime.now().minusDays(1));
        when(credentialRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("old-pw", "old-hash")).thenReturn(true);
        when(passwordEncoder.encode("new-pw")).thenReturn("new-hash");
        when(credentialRepository.save(any(CredentialRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updatePassword(1L, "old-pw", "new-pw");

        ArgumentCaptor<CredentialRecord> captor = ArgumentCaptor.forClass(CredentialRecord.class);
        verify(credentialRepository).save(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("new-hash");
        assertThat(captor.getValue().getFailedAttempts()).isZero();
    }

    @Test
    void updatePassword_wrongCurrentPassword_throwsAndNeverSaves() {
        CredentialRecord existing = record(1L, "alice", "old-hash", 0, null, LocalDateTime.now());
        when(credentialRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(passwordService.verifyPassword("wrong", "old-hash")).thenReturn(false);

        assertThatThrownBy(() -> service.updatePassword(1L, "wrong", "new-pw"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(credentialRepository, never()).save(any());
    }

    @Test
    void deleteCredential_removesRecord() {
        CredentialRecord existing = record(1L, "alice", "hash", 0, null, LocalDateTime.now());
        when(credentialRepository.findById(1L)).thenReturn(Optional.of(existing));

        service.deleteCredential(1L);

        verify(credentialRepository).deleteById(1L);
    }

    @Test
    void resetPassword_setsNewHashAndClearsLockoutWithoutTheCurrentPassword() {
        CredentialRecord locked = record(1L, "alice", "old-hash", 5, LocalDateTime.now(), LocalDateTime.now().minusDays(200));
        when(credentialRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(locked));
        when(passwordEncoder.encode("a-brand-new-passphrase")).thenReturn("new-hash");
        when(credentialRepository.save(any(CredentialRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        service.resetPassword("alice", "a-brand-new-passphrase");

        ArgumentCaptor<CredentialRecord> captor = ArgumentCaptor.forClass(CredentialRecord.class);
        verify(credentialRepository).save(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("new-hash");
        assertThat(captor.getValue().getFailedAttempts()).isZero();
        assertThat(captor.getValue().getLastPasswordChange()).isAfter(LocalDateTime.now().minusMinutes(1));
    }

    @Test
    void getCredentialById_notFound_throws() {
        when(credentialRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getCredentialById(99L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
