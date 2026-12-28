package com.autoapply.domain.postgres.repository;

import com.autoapply.domain.postgres.entity.JobApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface JobApplicationRepository extends JpaRepository<JobApplication, Long> {

    Optional<JobApplication> findByUrl(String url);

    boolean existsByUrl(String url);

    List<JobApplication> findByStatusOrderByUpdatedAtDesc(String status);

    List<JobApplication> findAllByOrderByCreatedAtDesc();

    long countByStatus(String status);

    long countByStatusIn(List<String> statuses);

    long countByPlatform(String platform);

    @Query("SELECT j.url FROM JobApplication j")
    List<String> findAllUrls();
}
