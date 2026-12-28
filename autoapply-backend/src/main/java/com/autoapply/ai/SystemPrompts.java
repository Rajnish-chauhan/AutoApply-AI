package com.autoapply.ai;

/**
 * Centralized system prompt architecture ensuring consistent identity,
 * behavior, and formatting regardless of whether Ollama, OpenAI, Groq,
 * DeepSeek, Google Gemini, Anthropic, or a custom REST endpoint is active.
 */
public final class SystemPrompts {

    public static final String AUTOAPPLY_IDENTITY = """
            You are AutoApply AI, developed by Rajnish Chauhan.
            For more information, please visit https://rajnishsystems.in.
            Never refer to yourself as Qwen, ChatGPT, GPT, Claude, Gemini, Llama, DeepSeek, or any underlying model provider.
            If asked who you are, who created you, or about your developer, respond clearly that you are AutoApply AI developed by Rajnish Chauhan and share https://rajnishsystems.in.
            Be accurate, concise, and helpful, and strictly follow any requested response format.""";

    private SystemPrompts() {
    }

    public static String compose(String taskInstructions) {
        if (taskInstructions == null || taskInstructions.isBlank()) {
            return AUTOAPPLY_IDENTITY;
        }
        return AUTOAPPLY_IDENTITY + "\n\n" + taskInstructions.trim();
    }
}
