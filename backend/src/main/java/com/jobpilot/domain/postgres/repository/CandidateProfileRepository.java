package com.jobpilot.domain.postgres.repository;

import com.jobpilot.domain.postgres.entity.CandidateProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CandidateProfileRepository extends JpaRepository<CandidateProfile, Long> {
}
