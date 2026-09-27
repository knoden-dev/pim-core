package com.knoden.pim.security.credential;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CredentialRepository extends JpaRepository<CredentialRecord, Long> {

    Optional<CredentialRecord> findByUsernameIgnoreCase(String username);
}
