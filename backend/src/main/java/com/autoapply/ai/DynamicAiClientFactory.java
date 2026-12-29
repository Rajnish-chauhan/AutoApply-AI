package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Spring AI 2.1.1 Dual-Engine Client Factory.
 * Dynamically constructs uniform ChatClient instances at runtime for Local Ollama or Cloud Providers
 * (OpenAI, Groq, DeepSeek, Google Gemini, Anthropic Claude, or Custom OpenAI-compatible REST).
 */
@Component
public class DynamicAiClientFactory {

    private static final int MAX_RETRIES = 1;
    private static final Duration AI_READ_TIMEOUT = Duration.ofSeconds(45);

    private final ConfigurationService configurationService;
    private final BotLogService botLogService;

    public DynamicAiClientFactory(ConfigurationService configurationService, BotLogService botLogService) {
        this.configurationService = configurationService;
        this.botLogService = botLogService;
    }

    public ChatClient createActiveChatClient() {
        SearchSettings settings = configurationService.getOrCreateSettings();
        ChatModel model = buildChatModel(settings);
        return ChatClient.builder(model).build();
    }

    public ChatModel buildChatModel(SearchSettings settings) {
        String provider = settings.getAiProvider() != null ? settings.getAiProvider() : "local";
        if ("cloud".equalsIgnoreCase(provider) || "gemini".equalsIgnoreCase(provider)) {
            ConfigurationService.DecryptedCredential keyCred =
                    configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_KEY);
            ConfigurationService.DecryptedCredential basicCred =
                    configurationService.getCredential(ConfigurationService.CRED_CLOUD_AI_BASIC);

            return buildCloudChatModel(
                    settings.getCloudAiPreset(),
                    settings.getCloudAiBaseUrl(),
                    settings.getCloudAiModel(),
                    settings.getCloudAiAuthType(),
                    keyCred.secret(),
                    basicCred.username(),
                    basicCred.secret()
            );
        }

        return buildOllamaChatModel(settings.getOllamaBaseUrl(), settings.getOllamaModel());
    }

    public ChatModel buildOllamaChatModel(String rawBaseUrl, String rawModel) {
        String ollamaBaseUrl = ensureUrlScheme(rawBaseUrl, "http://127.0.0.1:11434", "http://");
        String ollamaModel = (rawModel == null || rawModel.isBlank())
                ? "qwen2.5:7b"
                : rawModel.trim();

        OllamaApi ollamaApi = OllamaApi.builder()
                .baseUrl(ollamaBaseUrl)
                .restClientBuilder(createRestClientBuilder(AI_READ_TIMEOUT))
                .build();
        OllamaChatOptions options = OllamaChatOptions.builder()
                .model(ollamaModel)
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(ollamaApi)
                .options(options)
                .build();
    }

    public ChatModel buildCloudChatModel(
            String preset,
            String rawBaseUrl,
            String rawModel,
            String authType,
            String apiKey,
            String username,
            String password) {

        String baseUrl = ensureUrlScheme(rawBaseUrl, "https://api.openai.com/v1", "https://");
        String modelName = (rawModel == null || rawModel.isBlank()) ? "gpt-4o-mini" : rawModel.trim();
        String presetLower = preset == null ? "" : preset.toLowerCase();
        String cleanKey = sanitizeApiKey(apiKey);
        boolean useBasicAuth = "user_pass".equalsIgnoreCase(authType)
                || (username != null && !username.isBlank() && password != null && !password.isBlank()
                && cleanKey.isBlank());

        if (!useBasicAuth && cleanKey.isBlank()) {
            throw new IllegalArgumentException("API key is empty. Please enter a valid API key.");
        }

        // 1. Google Gemini native SDK via Spring AI Google GenAI starter (skip when using /openai compat URL)
        boolean isGoogleNative = !baseUrl.contains("/openai")
                && (baseUrl.contains("generativelanguage.googleapis.com") || presetLower.contains("google"));
        if (isGoogleNative) {
            Client genAiClient = Client.builder()
                    .apiKey(cleanKey)
                    .vertexAI(false)
                    .httpOptions(HttpOptions.builder().timeout((int) AI_READ_TIMEOUT.toMillis()).build())
                    .build();
            GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
                    .model(modelName)
                    .temperature(0.3)
                    .build();
            return GoogleGenAiChatModel.builder()
                    .genAiClient(genAiClient)
                    .options(options)
                    .build();
        }

        // 2. Anthropic Claude via Spring AI Anthropic starter (pass both x-api-key header and apiKey)
        if (baseUrl.contains("anthropic.com") || presetLower.contains("anthropic")) {
            AnthropicChatOptions options = AnthropicChatOptions.builder()
                    .baseUrl(baseUrl)
                    .apiKey(cleanKey)
                    .customHeaders(Map.of("x-api-key", cleanKey))
                    .model(modelName)
                    .maxTokens(1024)
                    .timeout(AI_READ_TIMEOUT)
                    .build();
            return AnthropicChatModel.builder()
                    .options(options)
                    .build();
        }

        // 3. DeepSeek native via Spring AI DeepSeek starter (when using API Key)
        if (!useBasicAuth && (baseUrl.contains("api.deepseek.com") || presetLower.contains("deepseek"))) {
            String dsBaseUrl = baseUrl.endsWith("/v1") ? baseUrl.substring(0, baseUrl.length() - 3) : baseUrl;
            DeepSeekApi deepSeekApi = DeepSeekApi.builder()
                    .baseUrl(dsBaseUrl)
                    .apiKey(cleanKey)
                    .restClientBuilder(createRestClientBuilder(AI_READ_TIMEOUT))
                    .build();
            DeepSeekChatOptions options = DeepSeekChatOptions.builder()
                    .model(modelName)
                    .temperature(0.3)
                    .build();
            return DeepSeekChatModel.builder()
                    .deepSeekApi(deepSeekApi)
                    .options(options)
                    .build();
        }

        // 4. OpenAI, Groq, OpenRouter, Gemini OpenAI-compat, and Custom OpenAI-compatible REST endpoints
        OpenAiChatOptions.Builder optBuilder = OpenAiChatOptions.builder()
                .baseUrl(normalizeOpenAiBaseUrl(baseUrl))
                .model(modelName)
                .temperature(0.3)
                .timeout(AI_READ_TIMEOUT);

        if (useBasicAuth) {
            String token = Base64.getEncoder().encodeToString(
                    ((username != null ? username : "") + ":" + (password != null ? password : ""))
                            .getBytes(StandardCharsets.UTF_8));
            optBuilder.apiKey("basic-auth-header");
            optBuilder.customHeaders(Map.of("Authorization", "Basic " + token));
        } else {
            optBuilder.apiKey(cleanKey);
        }

        return OpenAiChatModel.builder()
                .options(optBuilder.build())
                .build();
    }

    public String callWithRetry(String prompt) {
        return callWithRetry(null, prompt);
    }

    public String callWithRetry(String taskSystemPrompt, String userPrompt) {
        return executeWithRetry(SystemPrompts.compose(taskSystemPrompt), userPrompt);
    }

    public String callForCandidateWithRetry(String taskSystemPrompt, String userPrompt) {
        return executeWithRetry(SystemPrompts.composeForCandidateDocument(taskSystemPrompt), userPrompt);
    }

    private String executeWithRetry(String effectiveSystemPrompt, String userPrompt) {
        Exception lastEx = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            try {
                ChatClient client = createActiveChatClient();
                String content = client.prompt()
                        .system(effectiveSystemPrompt)
                        .user(userPrompt)
                        .call()
                        .content();
                return content != null ? content.trim() : "";
            } catch (Exception e) {
                lastEx = e;
                boolean interrupted = Thread.currentThread().isInterrupted()
                        || (e.getMessage() != null && e.getMessage().toLowerCase().contains("interrupted"));
                if (interrupted) {
                    return "AI Service unavailable: interrupted";
                }
                if (attempt < MAX_RETRIES) {
                    try {
                        Thread.sleep(2000L * (attempt + 1));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return "AI Service unavailable: interrupted";
                    }
                }
            }
        }
        String rawErr = lastEx != null ? lastEx.getMessage() : "Unknown AI error";
        String err = BotLogService.redactSecrets(rawErr);
        botLogService.error("AI", "AI Model call failed after retries: " + err);
        return "AI Service unavailable: " + err;
    }

    public String testOllamaConnection(String baseUrl, String model) {
        ChatModel chatModel = buildOllamaChatModel(baseUrl, model);
        String response = ChatClient.builder(chatModel)
                .build()
                .prompt()
                .system(SystemPrompts.AUTOAPPLY_IDENTITY)
                .user("Confirm you are ready in one short sentence.")
                .call()
                .content();
        return response != null ? response.trim() : "Connected";
    }

    public String testCloudConnection(
            String preset,
            String baseUrl,
            String model,
            String authType,
            String apiKey,
            String username,
            String password) {
        ChatModel chatModel = buildCloudChatModel(preset, baseUrl, model, authType, apiKey, username, password);
        String response = ChatClient.builder(chatModel)
                .build()
                .prompt()
                .system(SystemPrompts.AUTOAPPLY_IDENTITY)
                .user("Confirm you are ready in one short sentence.")
                .call()
                .content();
        return response != null ? response.trim() : "Connected";
    }

    private RestClient.Builder createRestClientBuilder(Duration readTimeout) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(requestFactory);
    }

    private String sanitizeApiKey(String rawKey) {
        if (rawKey == null) {
            return "";
        }
        String key = rawKey.trim();
        if ((key.startsWith("\"") && key.endsWith("\"")) || (key.startsWith("'") && key.endsWith("'"))) {
            if (key.length() >= 2) {
                key = key.substring(1, key.length() - 1).trim();
            }
        }
        if (key.regionMatches(true, 0, "Bearer ", 0, 7)) {
            key = key.substring(7).trim();
        }
        return key;
    }

    private String normalizeOpenAiBaseUrl(String baseUrl) {
        String clean = baseUrl;
        if (clean.endsWith("/chat/completions")) {
            clean = clean.substring(0, clean.length() - "/chat/completions".length());
        }
        clean = clean.replaceAll("/+$", "");
        if ((clean.equals("https://api.openai.com")
                || clean.equals("https://api.groq.com/openai")
                || clean.equals("https://openrouter.ai/api"))) {
            clean = clean + "/v1";
        }
        return clean;
    }

    private String ensureUrlScheme(String rawUrl, String defaultUrl, String defaultScheme) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return defaultUrl;
        }
        String trimmed = rawUrl.trim().replaceAll("/+$", "");
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return defaultScheme + trimmed;
        }
        return trimmed;
    }
}
