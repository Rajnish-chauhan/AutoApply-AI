package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.ConfigurationService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Service
public class AiStatusService {

    private final ConfigurationService configurationService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AiStatusService(ConfigurationService configurationService, ObjectMapper objectMapper) {
        this.configurationService = configurationService;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    public AiStatusResult checkLiveAiStatus() {
        SearchSettings settings = configurationService.getOrCreateSettings();
        String provider = settings.getAiProvider() != null ? settings.getAiProvider() : "local";

        if ("cloud".equalsIgnoreCase(provider) || "gemini".equalsIgnoreCase(provider)) {
            String modelName = (settings.getCloudAiModel() != null && !settings.getCloudAiModel().isBlank())
                    ? settings.getCloudAiModel()
                    : settings.getCloudAiPreset();

            boolean isBasic = "user_pass".equalsIgnoreCase(settings.getCloudAiAuthType());
            String secret = isBasic
                    ? configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_BASIC).secret()
                    : configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_KEY).secret();

            if (secret == null || secret.isBlank()) {
                return new AiStatusResult("Cloud (" + modelName + "): Key Missing", false, "cloud", modelName);
            }
            return new AiStatusResult("Cloud (" + modelName + "): Ready", true, "cloud", modelName);
        }

        String localModel = (settings.getOllamaModel() != null && !settings.getOllamaModel().isBlank())
                ? settings.getOllamaModel()
                : "qwen2.5:7b";
        List<String> installed = getInstalledOllamaModels();
        if (installed.isEmpty()) {
            return new AiStatusResult("Local (" + localModel + "): Ollama Offline", false, "local", localModel);
        }

        String baseModel = localModel.contains(":") ? localModel.substring(0, localModel.indexOf(':')) : localModel;
        boolean found = installed.stream().anyMatch(m -> m.contains(baseModel));
        if (found) {
            return new AiStatusResult("Local (" + localModel + "): Ready", true, "local", localModel);
        }
        return new AiStatusResult("Local (" + localModel + "): Model Not Pulled", false, "local", localModel);
    }

    public List<String> getInstalledOllamaModels() {
        return getInstalledOllamaModels(null);
    }

    public List<String> getInstalledOllamaModels(String customBaseUrl) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        String rawUrl = (customBaseUrl != null && !customBaseUrl.isBlank())
                ? customBaseUrl
                : settings.getOllamaBaseUrl();
        String baseUrl = (rawUrl == null || rawUrl.isBlank())
                ? "http://127.0.0.1:11434"
                : rawUrl.trim().replaceAll("/+$", "");
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            baseUrl = "http://" + baseUrl;
        }

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/tags"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200 && response.body() != null) {
                JsonNode root = objectMapper.readTree(response.body());
                JsonNode models = root.path("models");
                List<String> names = new ArrayList<>();
                if (models.isArray()) {
                    for (JsonNode m : models) {
                        String name = m.path("name").asString("");
                        if (!name.isBlank()) {
                            names.add(name);
                        }
                    }
                }
                return names;
            }
        } catch (Exception ignored) {
        }
        return List.of();
    }

    public record AiStatusResult(String statusText, boolean online, String provider, String model) {
    }
}
