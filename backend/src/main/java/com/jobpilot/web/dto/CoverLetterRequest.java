package com.jobpilot.web.dto;

import jakarta.validation.constraints.NotBlank;

public record CoverLetterRequest(
        @NotBlank String role,
        @NotBlank String company
) {
}
