package com.autoapply.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record SendEmailRequest(
        @NotBlank @Email String toEmail,
        String company,
        String role,
        @NotBlank String subject,
        @NotBlank String body,
        String attachmentPath,
        Long suggestionId,
        Long draftId
) {
}
