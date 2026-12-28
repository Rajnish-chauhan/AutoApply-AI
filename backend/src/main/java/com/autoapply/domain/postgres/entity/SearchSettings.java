package com.autoapply.domain.postgres.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "search_settings")
public class SearchSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "search_queries", joinColumns = @JoinColumn(name = "settings_id"))
    @Column(name = "query_text")
    private List<String> queries = new ArrayList<>(List.of("Full Stack Developer", "Java Spring Boot Developer", "Software Engineer"));

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "skip_keywords", joinColumns = @JoinColumn(name = "settings_id"))
    @Column(name = "keyword")
    private List<String> skipKeywords = new ArrayList<>(List.of("c++", "ruby", "COBOL"));

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "preferred_locations", joinColumns = @JoinColumn(name = "settings_id"))
    @Column(name = "location")
    private List<String> preferredLocations = new ArrayList<>(List.of("Mumbai, Maharashtra, India", "Bangalore, Karnataka, India"));

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "target_platforms", joinColumns = @JoinColumn(name = "settings_id"))
    @Column(name = "platform")
    private List<String> targetPlatforms = new ArrayList<>(List.of("Indeed", "Naukri", "LinkedIn"));

    private int minScore = 70;
    private int maxJobsPerQuery = 10;
    private String experienceLevel = "All";
    private String jobType = "All";
    private String locationType = "All";
    private String locationScope = "Entire Country";

    // Dual AI Provider Settings
    private String aiProvider = "local"; // "local" or "cloud"
    private String ollamaBaseUrl = "http://127.0.0.1:11434";
    private String ollamaModel = "qwen2.5:7b";
    private String cloudAiPreset = "OpenAI / ChatGPT";
    private String cloudAiBaseUrl = "https://api.openai.com/v1";
    private String cloudAiModel = "gpt-4o-mini";
    private String cloudAiAuthType = "api_key"; // "api_key" or "user_pass"

    // Account Safety & Anti-Bot Protection
    private boolean safeMode = true;
    private int dailyApplyCap = 25;
    private int minDelaySeconds = 15;
    private int maxDelaySeconds = 45;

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

    public List<String> getQueries() {
        return queries;
    }

    public void setQueries(List<String> queries) {
        this.queries = queries != null ? new ArrayList<>(queries) : new ArrayList<>();
    }

    public List<String> getSkipKeywords() {
        return skipKeywords;
    }

    public void setSkipKeywords(List<String> skipKeywords) {
        this.skipKeywords = skipKeywords != null ? new ArrayList<>(skipKeywords) : new ArrayList<>();
    }

    public List<String> getPreferredLocations() {
        return preferredLocations;
    }

    public void setPreferredLocations(List<String> preferredLocations) {
        this.preferredLocations = preferredLocations != null ? new ArrayList<>(preferredLocations) : new ArrayList<>();
    }

    public List<String> getTargetPlatforms() {
        return targetPlatforms;
    }

    public void setTargetPlatforms(List<String> targetPlatforms) {
        this.targetPlatforms = targetPlatforms != null ? new ArrayList<>(targetPlatforms) : new ArrayList<>();
    }

    public int getMinScore() {
        return minScore;
    }

    public void setMinScore(int minScore) {
        this.minScore = minScore;
    }

    public int getMaxJobsPerQuery() {
        return maxJobsPerQuery;
    }

    public void setMaxJobsPerQuery(int maxJobsPerQuery) {
        this.maxJobsPerQuery = maxJobsPerQuery;
    }

    public String getExperienceLevel() {
        return experienceLevel;
    }

    public void setExperienceLevel(String experienceLevel) {
        this.experienceLevel = experienceLevel;
    }

    public String getJobType() {
        return jobType;
    }

    public void setJobType(String jobType) {
        this.jobType = jobType;
    }

    public String getLocationType() {
        return locationType;
    }

    public void setLocationType(String locationType) {
        this.locationType = locationType;
    }

    public String getLocationScope() {
        return locationScope;
    }

    public void setLocationScope(String locationScope) {
        this.locationScope = locationScope;
    }

    public String getAiProvider() {
        return aiProvider;
    }

    public void setAiProvider(String aiProvider) {
        this.aiProvider = aiProvider;
    }

    public String getOllamaBaseUrl() {
        return ollamaBaseUrl;
    }

    public void setOllamaBaseUrl(String ollamaBaseUrl) {
        this.ollamaBaseUrl = ollamaBaseUrl;
    }

    public String getOllamaModel() {
        return ollamaModel;
    }

    public void setOllamaModel(String ollamaModel) {
        this.ollamaModel = ollamaModel;
    }

    public String getCloudAiPreset() {
        return cloudAiPreset;
    }

    public void setCloudAiPreset(String cloudAiPreset) {
        this.cloudAiPreset = cloudAiPreset;
    }

    public String getCloudAiBaseUrl() {
        return cloudAiBaseUrl;
    }

    public void setCloudAiBaseUrl(String cloudAiBaseUrl) {
        this.cloudAiBaseUrl = cloudAiBaseUrl;
    }

    public String getCloudAiModel() {
        return cloudAiModel;
    }

    public void setCloudAiModel(String cloudAiModel) {
        this.cloudAiModel = cloudAiModel;
    }

    public String getCloudAiAuthType() {
        return cloudAiAuthType;
    }

    public void setCloudAiAuthType(String cloudAiAuthType) {
        this.cloudAiAuthType = cloudAiAuthType;
    }

    public boolean isSafeMode() {
        return safeMode;
    }

    public void setSafeMode(boolean safeMode) {
        this.safeMode = safeMode;
    }

    public int getDailyApplyCap() {
        return dailyApplyCap;
    }

    public void setDailyApplyCap(int dailyApplyCap) {
        this.dailyApplyCap = dailyApplyCap;
    }

    public int getMinDelaySeconds() {
        return minDelaySeconds;
    }

    public void setMinDelaySeconds(int minDelaySeconds) {
        this.minDelaySeconds = minDelaySeconds;
    }

    public int getMaxDelaySeconds() {
        return maxDelaySeconds;
    }

    public void setMaxDelaySeconds(int maxDelaySeconds) {
        this.maxDelaySeconds = maxDelaySeconds;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
