package com.autoapply.domain.mysql.repository;

import com.autoapply.domain.mysql.entity.DailyMetricSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DailyMetricSnapshotRepository extends JpaRepository<DailyMetricSnapshot, Long> {

    Optional<DailyMetricSnapshot> findByMetricDate(LocalDate metricDate);

    List<DailyMetricSnapshot> findTop14ByOrderByMetricDateDesc();
}
