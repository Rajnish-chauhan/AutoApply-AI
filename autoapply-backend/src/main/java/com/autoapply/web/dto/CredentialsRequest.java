package com.autoapply.web.dto;

public record CredentialsRequest(
        String indeedEmail,
        String indeedPassword,
        String naukriEmail,
        String naukriPassword,
        String linkedinEmail,
        String linkedinPassword,
        String smtpServer,
        Integer smtpPort,
        String smtpEmail,
        String smtpPassword
) {
}
