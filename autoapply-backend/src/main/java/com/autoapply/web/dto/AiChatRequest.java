package com.autoapply.web.dto;

import jakarta.validation.constraints.NotBlank;

public record AiChatRequest(
        String sessionId,
        @NotBlank(message = "Message is required") String message
) {
}
