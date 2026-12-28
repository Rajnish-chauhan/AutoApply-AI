package com.autoapply.web.dto;

import jakarta.validation.constraints.NotBlank;

public record TailorResumeRequest(
        @NotBlank String jobTitle,
        @NotBlank String companyName,
        String jobDescription
) {
}
