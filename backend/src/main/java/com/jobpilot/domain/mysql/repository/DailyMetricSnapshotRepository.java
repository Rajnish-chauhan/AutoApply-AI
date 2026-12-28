package com.jobpilot.domain.mysql.repository;

import com.jobpilot.domain.mysql.entity.DailyMetricSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DailyMetricSnapshotRepository extends JpaRepository<DailyMetricSnapshot, Long> {

    Optional<DailyMetricSnapshot> findByMetricDate(LocalDate metricDate);

    List<DailyMetricSnapshot> findTop14ByOrderByMetricDateDesc();
}
