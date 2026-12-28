package com.autoapply.web.controller;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.SmtpOutreachService;
import com.autoapply.web.dto.CredentialsRequest;
import com.autoapply.web.dto.SmtpTestRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/credentials")
public class CredentialsController {

    private final ConfigurationService configurationService;
    private final SmtpOutreachService smtpOutreachService;
    private final BotLogService botLogService;

    public CredentialsController(
            ConfigurationService configurationService,
            SmtpOutreachService smtpOutreachService,
            BotLogService botLogService) {
        this.configurationService = configurationService;
        this.smtpOutreachService = smtpOutreachService;
        this.botLogService = botLogService;
    }

    @GetMapping
    public CredentialsResponse getCredentials() {
        var indeed = configurationService.getCredential(ConfigurationService.CRED_INDEED);
        var naukri = configurationService.getCredential(ConfigurationService.CRED_NAUKRI);
        var linkedin = configurationService.getCredential(ConfigurationService.CRED_LINKEDIN);
        var smtp = configurationService.getCredential(ConfigurationService.CRED_SMTP);
        boolean smtpVerified = smtpOutreachService.getSmtpStatus().configured();

        return new CredentialsResponse(
                indeed.username(), !indeed.secret().isBlank(),
                naukri.username(), !naukri.secret().isBlank(),
                linkedin.username(), !linkedin.secret().isBlank(),
                smtp.host(), smtp.port() != null ? smtp.port() : 587,
                smtp.username(), !smtp.secret().isBlank(),
                smtpVerified
        );
    }

    @PutMapping
    public CredentialsResponse updateCredentials(@Valid @RequestBody CredentialsRequest req) {
        configurationService.saveCredential(ConfigurationService.CRED_INDEED, req.indeedEmail(), req.indeedPassword(), null, null);
        configurationService.saveCredential(ConfigurationService.CRED_NAUKRI, req.naukriEmail(), req.naukriPassword(), null, null);
        configurationService.saveCredential(ConfigurationService.CRED_LINKEDIN, req.linkedinEmail(), req.linkedinPassword(), null, null);
        configurationService.saveCredential(ConfigurationService.CRED_SMTP, req.smtpEmail(), req.smtpPassword(), req.smtpServer(), req.smtpPort());
        botLogService.info("CREDENTIALS", "Account credentials & SMTP settings encrypted and saved to PostgreSQL.");
        return getCredentials();
    }

    @PostMapping("/smtp/test")
    public SmtpOutreachService.SmtpTestResult testSmtpConnection(@RequestBody SmtpTestRequest req) {
        return smtpOutreachService.testSmtpConnection(
                req.smtpServer(),
                req.smtpPort(),
                req.smtpEmail(),
                req.smtpPassword());
    }

    public record CredentialsResponse(
            String indeedEmail,
            boolean hasIndeedPassword,
            String naukriEmail,
            boolean hasNaukriPassword,
            String linkedinEmail,
            boolean hasLinkedinPassword,
            String smtpServer,
            int smtpPort,
            String smtpEmail,
            boolean hasSmtpPassword,
            boolean smtpVerified) {
    }
}
