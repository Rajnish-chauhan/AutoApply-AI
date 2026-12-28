package com.autoapply.domain.postgres.repository;

import com.autoapply.domain.postgres.entity.PlatformCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PlatformCredentialRepository extends JpaRepository<PlatformCredential, Long> {

    Optional<PlatformCredential> findByCredentialKey(String credentialKey);
}
