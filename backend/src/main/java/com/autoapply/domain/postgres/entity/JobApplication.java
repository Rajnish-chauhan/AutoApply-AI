package com.autoapply.domain.postgres.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "job_applications", indexes = {
        @Index(name = "idx_job_app_url", columnList = "url", unique = true),
        @Index(name = "idx_job_app_status", columnList = "status"),
        @Index(name = "idx_job_app_platform", columnList = "platform")
})
public class JobApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 1024, unique = true)
    private String url;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, length = 250)
    private String company;

    @Column(nullable = false, length = 60)
    private String platform;

    @Column(nullable = false, length = 60)
    private String status;

    @Column(columnDefinition = "TEXT")
    private String detail;

    private Integer matchScore;

    @Column(columnDefinition = "TEXT")
    private String aiReason;

    @Column(length = 40)
    private String doubtType; // "job_match" or "form_question"

    @Column(length = 512)
    private String screenshotPath;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getPlatform() {
        return platform;
    }

    public void setPlatform(String platform) {
        this.platform = platform;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public Integer getMatchScore() {
        return matchScore;
    }

    public void setMatchScore(Integer matchScore) {
        this.matchScore = matchScore;
    }

    public String getAiReason() {
        return aiReason;
    }

    public void setAiReason(String aiReason) {
        this.aiReason = aiReason;
    }

    public String getDoubtType() {
        return doubtType;
    }

    public void setDoubtType(String doubtType) {
        this.doubtType = doubtType;
    }

    public String getScreenshotPath() {
        return screenshotPath;
    }

    public void setScreenshotPath(String screenshotPath) {
        this.screenshotPath = screenshotPath;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
