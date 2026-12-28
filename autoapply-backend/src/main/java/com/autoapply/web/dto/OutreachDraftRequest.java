package com.autoapply.web.dto;

public record OutreachDraftRequest(
        Long id,
        String toEmail,
        String company,
        String role,
        String subject,
        String body,
        String attachmentPath,
        Long suggestionId,
        Long contactId
) {
}
