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
    private static final Duration AI_READ_TIMEOUT = Duration.ofSeconds(180);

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

        // 1. Google Gemini via Spring AI Google GenAI starter
        if (baseUrl.contains("generativelanguage.googleapis.com") || presetLower.contains("google")) {
            Client genAiClient = Client.builder()
                    .apiKey(apiKey != null ? apiKey.trim() : "")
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

        // 2. Anthropic Claude via Spring AI Anthropic starter
        if (baseUrl.contains("anthropic.com") || presetLower.contains("anthropic")) {
            AnthropicChatOptions options = AnthropicChatOptions.builder()
                    .baseUrl(baseUrl)
                    .apiKey(apiKey != null ? apiKey.trim() : "")
                    .model(modelName)
                    .maxTokens(1024)
                    .timeout(AI_READ_TIMEOUT)
                    .build();
            return AnthropicChatModel.builder()
                    .options(options)
                    .build();
        }

        // 3. DeepSeek native via Spring AI DeepSeek starter (when using API Key)
        boolean useBasicAuth = "user_pass".equalsIgnoreCase(authType)
                || (username != null && !username.isBlank() && password != null && !password.isBlank()
                && (apiKey == null || apiKey.isBlank()));

        if (!useBasicAuth && (baseUrl.contains("api.deepseek.com") || presetLower.contains("deepseek"))) {
            String dsBaseUrl = baseUrl.endsWith("/v1") ? baseUrl.substring(0, baseUrl.length() - 3) : baseUrl;
            DeepSeekApi deepSeekApi = DeepSeekApi.builder()
                    .baseUrl(dsBaseUrl)
                    .apiKey(apiKey != null ? apiKey.trim() : "")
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

        // 4. OpenAI, Groq, and any Custom OpenAI-compatible REST endpoint (Bearer or Basic Auth)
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
            optBuilder.apiKey(apiKey != null ? apiKey.trim() : "");
        }

        return OpenAiChatModel.builder()
                .options(optBuilder.build())
                .build();
    }

    public String callWithRetry(String prompt) {
        return callWithRetry(null, prompt);
    }

    public String callWithRetry(String taskSystemPrompt, String userPrompt) {
        String effectiveSystemPrompt = SystemPrompts.compose(taskSystemPrompt);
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
                if (attempt < MAX_RETRIES) {
                    try {
                        Thread.sleep(2000L * (attempt + 1));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        String err = lastEx != null ? lastEx.getMessage() : "Unknown AI error";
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

    private String normalizeOpenAiBaseUrl(String baseUrl) {
        if (baseUrl.endsWith("/chat/completions")) {
            return baseUrl.substring(0, baseUrl.length() - "/chat/completions".length());
        }
        return baseUrl;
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
