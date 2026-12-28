package com.autoapply.domain.mysql.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "daily_metric_snapshots", indexes = {
        @Index(name = "idx_metric_date", columnList = "metricDate", unique = true)
})
public class DailyMetricSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private LocalDate metricDate;

    private long evaluatedCount;
    private long matchesCount;
    private long appliedCount;
    private long skippedCount;
    private long suggestedCount;
    private long indeedCount;
    private long naukriCount;
    private long linkedinCount;
    private long webCount;

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public void setMetricDate(LocalDate metricDate) {
        this.metricDate = metricDate;
    }

    public long getEvaluatedCount() {
        return evaluatedCount;
    }

    public void setEvaluatedCount(long evaluatedCount) {
        this.evaluatedCount = evaluatedCount;
    }

    public long getMatchesCount() {
        return matchesCount;
    }

    public void setMatchesCount(long matchesCount) {
        this.matchesCount = matchesCount;
    }

    public long getAppliedCount() {
        return appliedCount;
    }

    public void setAppliedCount(long appliedCount) {
        this.appliedCount = appliedCount;
    }

    public long getSkippedCount() {
        return skippedCount;
    }

    public void setSkippedCount(long skippedCount) {
        this.skippedCount = skippedCount;
    }

    public long getSuggestedCount() {
        return suggestedCount;
    }

    public void setSuggestedCount(long suggestedCount) {
        this.suggestedCount = suggestedCount;
    }

    public long getIndeedCount() {
        return indeedCount;
    }

    public void setIndeedCount(long indeedCount) {
        this.indeedCount = indeedCount;
    }

    public long getNaukriCount() {
        return naukriCount;
    }

    public void setNaukriCount(long naukriCount) {
        this.naukriCount = naukriCount;
    }

    public long getLinkedinCount() {
        return linkedinCount;
    }

    public void setLinkedinCount(long linkedinCount) {
        this.linkedinCount = linkedinCount;
    }

    public long getWebCount() {
        return webCount;
    }

    public void setWebCount(long webCount) {
        this.webCount = webCount;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
