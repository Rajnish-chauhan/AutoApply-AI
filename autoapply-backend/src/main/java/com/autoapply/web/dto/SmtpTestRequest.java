package com.autoapply.web.dto;

public record SmtpTestRequest(
        String smtpServer,
        Integer smtpPort,
        String smtpEmail,
        String smtpPassword
) {
}
