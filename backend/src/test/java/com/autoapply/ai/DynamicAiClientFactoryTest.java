package com.autoapply.ai;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class DynamicAiClientFactoryTest {

    @Test
    void anthropicAndGoogleAndDeepSeekAndOpenAiHeadersAndPaths() throws Exception {
        AtomicReference<String> seenPath = new AtomicReference<>();
        Map<String, List<String>> seenHeaders = new LinkedHashMap<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seenPath.set(exchange.getRequestURI().getPath() + (exchange.getRequestURI().getQuery() != null ? "?" + exchange.getRequestURI().getQuery() : ""));
            seenHeaders.clear();
            exchange.getRequestHeaders().forEach(seenHeaders::put);
            exchange.getRequestBody().readAllBytes();

            String path = exchange.getRequestURI().getPath();
            String json;
            if (path.contains("/messages")) {
                json = """
                        {
                          "id": "msg_test",
                          "type": "message",
                          "role": "assistant",
                          "model": "claude-sonnet-4-20250514",
                          "content": [{"type": "text", "text": "Anthropic Ready"}],
                          "stop_reason": "end_turn",
                          "usage": {"input_tokens": 5, "output_tokens": 3}
                        }
                        """;
            } else if (path.contains("generateContent")) {
                json = """
                        {
                          "candidates": [{
                            "content": {"role": "model", "parts": [{"text": "Gemini Ready"}]},
                            "finishReason": "STOP"
                          }]
                        }
                        """;
            } else {
                json = """
                        {
                          "id": "chatcmpl-test",
                          "object": "chat.completion",
                          "created": 1700000000,
                          "model": "gpt-4o-mini",
                          "choices": [{
                            "index": 0,
                            "message": {"role": "assistant", "content": "OpenAI Ready"},
                            "finish_reason": "stop"
                          }],
                          "usage": {"prompt_tokens": 5, "completion_tokens": 3, "total_tokens": 8}
                        }
                        """;
            }
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            DynamicAiClientFactory factory = new DynamicAiClientFactory(
                    mock(ConfigurationService.class),
                    mock(BotLogService.class));

            // 1. OpenAI (/v1) with pasted quotes + Bearer prefix stripped cleanly
            ChatModel openai = factory.buildCloudChatModel(
                    "OpenAI / ChatGPT", "http://127.0.0.1:" + port + "/v1", "gpt-4o-mini", "api_key", "\"Bearer sk-test\"", "", "");
            assertEquals("OpenAI Ready", ChatClient.builder(openai).build().prompt().user("hi").call().content());
            assertEquals("/v1/chat/completions", seenPath.get());
            assertEquals(List.of("Bearer sk-test"), seenHeaders.get("Authorization"));

            // 2. Anthropic sends x-api-key header
            ChatModel anthropic = factory.buildCloudChatModel(
                    "Anthropic Claude", "http://127.0.0.1:" + port, "claude-sonnet-4-20250514", "api_key", "sk-ant-test", "", "");
            assertEquals("Anthropic Ready", ChatClient.builder(anthropic).build().prompt().user("hi").call().content());
            assertEquals("/v1/messages", seenPath.get());
            assertTrue(seenHeaders.entrySet().stream()
                    .anyMatch(e -> e.getKey().equalsIgnoreCase("x-api-key") && e.getValue().contains("sk-ant-test")));

            // 3. DeepSeek
            ChatModel ds = factory.buildCloudChatModel(
                    "DeepSeek", "http://127.0.0.1:" + port + "/v1", "deepseek-chat", "api_key", "sk-ds-test", "", "");
            assertEquals("OpenAI Ready", ChatClient.builder(ds).build().prompt().user("hi").call().content());
            assertEquals("/chat/completions", seenPath.get());

            // 4. Empty key throws actionable message
            assertThrows(IllegalArgumentException.class, () -> factory.buildCloudChatModel(
                    "OpenAI / ChatGPT", "https://api.openai.com/v1", "gpt-4o-mini", "api_key", "  ", "", ""));

            // 5. Google GenAI SDK with baseUrl pointing to mock server
            Client genAiClient = Client.builder()
                    .apiKey("AIza-test")
                    .vertexAI(false)
                    .httpOptions(HttpOptions.builder().baseUrl("http://127.0.0.1:" + port).timeout(180000).build())
                    .build();
            ChatModel gemini = GoogleGenAiChatModel.builder()
                    .genAiClient(genAiClient)
                    .options(GoogleGenAiChatOptions.builder().model("gemini-2.5-flash").temperature(0.3).build())
                    .build();
            assertEquals("Gemini Ready", ChatClient.builder(gemini).build().prompt().user("hi").call().content());
        } finally {
            server.stop(0);
        }
    }
}
