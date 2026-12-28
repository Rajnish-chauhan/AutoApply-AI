package com.autoapply.web.dto;

public record CloudTestRequest(
        String preset,
        String baseUrl,
        String model,
        String authType,
        String apiKey,
        String username,
        String password
) {
}
