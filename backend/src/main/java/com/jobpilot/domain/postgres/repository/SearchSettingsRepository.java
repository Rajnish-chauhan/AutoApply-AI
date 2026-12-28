package com.jobpilot.domain.postgres.repository;

import com.jobpilot.domain.postgres.entity.SearchSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SearchSettingsRepository extends JpaRepository<SearchSettings, Long> {
}
