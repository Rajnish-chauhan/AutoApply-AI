package com.autoapply.domain.postgres.repository;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CandidateProfileRepository extends JpaRepository<CandidateProfile, Long> {
}
