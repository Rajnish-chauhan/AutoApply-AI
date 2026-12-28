package com.autoapply.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record CredentialsRequest(
        String indeedEmail,
        String indeedPassword,
        String naukriEmail,
        String naukriPassword,
        String linkedinEmail,
        String linkedinPassword,
        String smtpServer,
        @Min(value = 1, message = "SMTP port must be between 1 and 65535")
        @Max(value = 65535, message = "SMTP port must be between 1 and 65535")
        Integer smtpPort,
        @Email(message = "Sender email must be a valid email address")
        String smtpEmail,
        String smtpPassword
) {
}
