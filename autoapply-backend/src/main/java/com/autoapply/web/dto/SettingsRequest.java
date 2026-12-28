package com.autoapply.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

public record SettingsRequest(
        List<String> queries,
        List<String> skipKeywords,
        List<String> preferredLocations,
        List<String> targetPlatforms,
        @Min(0) @Max(100) int minScore,
        @Min(1) @Max(10000) int maxJobsPerQuery,
        String experienceLevel,
        String jobType,
        String locationType,
        String locationScope,
        String aiProvider,
        String ollamaBaseUrl,
        String ollamaModel,
        String cloudAiPreset,
        String cloudAiBaseUrl,
        String cloudAiModel,
        String cloudAiAuthType,
        String cloudAiApiKey,
        String cloudAiUsername,
        String cloudAiPassword,
        boolean safeMode,
        @Min(1) @Max(500) int dailyApplyCap,
        @Min(1) @Max(300) int minDelaySeconds,
        @Min(1) @Max(600) int maxDelaySeconds
) {
}
