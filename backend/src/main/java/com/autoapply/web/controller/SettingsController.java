package com.autoapply.web.controller;

import com.autoapply.ai.AiStatusService;
import com.autoapply.ai.DynamicAiClientFactory;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.LocationHierarchyService;
import com.autoapply.web.dto.CloudTestRequest;
import com.autoapply.web.dto.SettingsRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final ConfigurationService configurationService;
    private final AiStatusService aiStatusService;
    private final DynamicAiClientFactory aiClientFactory;
    private final LocationHierarchyService locationHierarchyService;
    private final BotLogService botLogService;

    public SettingsController(
            ConfigurationService configurationService,
            AiStatusService aiStatusService,
            DynamicAiClientFactory aiClientFactory,
            LocationHierarchyService locationHierarchyService,
            BotLogService botLogService) {
        this.configurationService = configurationService;
        this.aiStatusService = aiStatusService;
        this.aiClientFactory = aiClientFactory;
        this.locationHierarchyService = locationHierarchyService;
        this.botLogService = botLogService;
    }

    @GetMapping
    public SettingsResponse getSettings() {
        SearchSettings s = configurationService.getOrCreateSettings();
        ConfigurationService.DecryptedCredential keyCred =
                configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_KEY);
        ConfigurationService.DecryptedCredential basicCred =
                configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_BASIC);

        return new SettingsResponse(
                s.getQueries(),
                s.getSkipKeywords(),
                s.getPreferredLocations(),
                s.getTargetPlatforms(),
                s.getMinScore(),
                s.getMaxJobsPerQuery(),
                s.getExperienceLevel(),
                s.getJobType(),
                s.getLocationType(),
                s.getLocationScope(),
                s.getAiProvider(),
                s.getOllamaBaseUrl(),
                s.getOllamaModel(),
                s.getCloudAiPreset(),
                s.getCloudAiBaseUrl(),
                s.getCloudAiModel(),
                s.getCloudAiAuthType(),
                !keyCred.secret().isBlank(),
                basicCred.username(),
                !basicCred.secret().isBlank(),
                s.isSafeMode(),
                s.getDailyApplyCap(),
                s.getMinDelaySeconds(),
                s.getMaxDelaySeconds()
        );
    }

    @PutMapping
    public SettingsResponse updateSettings(@Valid @RequestBody SettingsRequest req) {
        if (req.minDelaySeconds() > req.maxDelaySeconds()) {
            throw new IllegalArgumentException("Minimum delay seconds cannot exceed maximum delay seconds.");
        }
        SearchSettings updated = new SearchSettings();
        updated.setQueries(req.queries());
        updated.setSkipKeywords(req.skipKeywords());
        updated.setPreferredLocations(req.preferredLocations());
        updated.setTargetPlatforms(req.targetPlatforms());
        updated.setMinScore(req.minScore());
        updated.setMaxJobsPerQuery(req.maxJobsPerQuery());
        updated.setExperienceLevel(trimOrDefault(req.experienceLevel(), "All"));
        updated.setJobType(trimOrDefault(req.jobType(), "All"));
        updated.setLocationType(trimOrDefault(req.locationType(), "All"));
        updated.setLocationScope(trimOrDefault(req.locationScope(), "Entire Country"));
        updated.setAiProvider(trimOrDefault(req.aiProvider(), "local"));
        updated.setOllamaBaseUrl(trimOrDefault(req.ollamaBaseUrl(), "http://127.0.0.1:11434"));
        updated.setOllamaModel(trimOrDefault(req.ollamaModel(), "qwen2.5-coder:7b"));
        updated.setCloudAiPreset(trimOrDefault(req.cloudAiPreset(), "OpenAI / ChatGPT"));
        updated.setCloudAiBaseUrl(trimOrDefault(req.cloudAiBaseUrl(), "https://api.openai.com/v1"));
        updated.setCloudAiModel(trimOrDefault(req.cloudAiModel(), "gpt-4o-mini"));
        updated.setCloudAiAuthType(trimOrDefault(req.cloudAiAuthType(), "api_key"));
        updated.setSafeMode(req.safeMode());
        updated.setDailyApplyCap(req.dailyApplyCap());
        updated.setMinDelaySeconds(req.minDelaySeconds());
        updated.setMaxDelaySeconds(req.maxDelaySeconds());

        configurationService.saveSettings(updated);
        if (req.cloudAiApiKey() != null && !req.cloudAiApiKey().isBlank()) {
            configurationService.saveCredential(ConfigurationService.CRED_CLOUD_AI_KEY, "", req.cloudAiApiKey(), null, null);
        }
        if ((req.cloudAiUsername() != null && !req.cloudAiUsername().isBlank())
                || (req.cloudAiPassword() != null && !req.cloudAiPassword().isBlank())) {
            configurationService.saveCredential(
                    ConfigurationService.CRED_CLOUD_AI_BASIC, req.cloudAiUsername(), req.cloudAiPassword(), null, null);
        }
        botLogService.info("SETTINGS", "AI & Search settings saved.");
        return getSettings();
    }

    @GetMapping("/ollama/models")
    public List<String> getOllamaModels(@RequestParam(required = false) String baseUrl) {
        return aiStatusService.getInstalledOllamaModels(baseUrl);
    }

    @PostMapping("/ollama/test")
    public Map<String, Object> testOllamaConnection(@RequestBody(required = false) Map<String, String> body) {
        SearchSettings current = configurationService.getOrCreateSettings();
        String baseUrl = body != null && body.get("baseUrl") != null && !body.get("baseUrl").isBlank()
                ? body.get("baseUrl") : current.getOllamaBaseUrl();
        String model = body != null && body.get("model") != null && !body.get("model").isBlank()
                ? body.get("model") : current.getOllamaModel();
        try {
            String reply = aiClientFactory.testOllamaConnection(baseUrl, model);
            return Map.of("success", true, "message", "Ollama (" + model + ") is connected and responding.", "reply", reply);
        } catch (Exception e) {
            String detail = extractRootCauseMessage(e);
            botLogService.warn("AI", "Ollama test failed (" + model + "): " + detail);
            return Map.of("success", false, "message", "Ollama test failed: " + detail);
        }
    }

    @PostMapping("/cloud/test")
    public Map<String, Object> testCloudConnection(@RequestBody CloudTestRequest req) {
        String apiKey = (req.apiKey() != null && !req.apiKey().isBlank())
                ? req.apiKey()
                : configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_KEY).secret();
        String username = (req.username() != null && !req.username().isBlank())
                ? req.username()
                : configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_BASIC).username();
        String password = (req.password() != null && !req.password().isBlank())
                ? req.password()
                : configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_BASIC).secret();

        try {
            String reply = aiClientFactory.testCloudConnection(
                    req.preset(), req.baseUrl(), req.model(), req.authType(), apiKey, username, password);
            return Map.of("success", true, "message", "Cloud AI (" + req.model() + ") connected and active.", "reply", reply);
        } catch (Exception e) {
            String detail = extractRootCauseMessage(e);
            botLogService.warn("AI", "Cloud AI test failed (" + req.preset() + " / " + req.model() + "): " + detail);
            return Map.of("success", false, "message", "Cloud AI test failed: " + detail);
        }
    }

    @GetMapping("/locations")
    public Map<String, Map<String, List<String>>> getLocations() {
        return locationHierarchyService.getLocationHierarchy();
    }

    private String trimOrDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private String extractRootCauseMessage(Throwable t) {
        Throwable cur = t;
        String best = t != null && t.getMessage() != null ? t.getMessage() : "Connection failed";
        while (cur != null && cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
            if (cur.getMessage() != null && !cur.getMessage().isBlank()) {
                best = cur.getMessage();
            }
        }
        String raw = best;
        return BotLogService.redactSecrets(raw);
    }

    public record SettingsResponse(
            List<String> queries,
            List<String> skipKeywords,
            List<String> preferredLocations,
            List<String> targetPlatforms,
            int minScore,
            int maxJobsPerQuery,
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
            boolean hasCloudApiKey,
            String cloudAiUsername,
            boolean hasCloudPassword,
            boolean safeMode,
            int dailyApplyCap,
            int minDelaySeconds,
            int maxDelaySeconds) {
    }
}
