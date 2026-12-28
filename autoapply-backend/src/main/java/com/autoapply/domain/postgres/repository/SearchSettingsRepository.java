package com.autoapply.domain.postgres.repository;

import com.autoapply.domain.postgres.entity.SearchSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SearchSettingsRepository extends JpaRepository<SearchSettings, Long> {
}
