package com.autoapply.service;

import com.autoapply.domain.mysql.entity.OutreachEmailLog;
import com.autoapply.domain.mysql.repository.OutreachEmailLogRepository;
import jakarta.mail.internet.MimeMessage;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.Properties;

/**
 * Dynamic SMTP Outreach Engine with resume PDF attachment support,
 * recording delivery telemetry into MySQL outreach_email_logs.
 */
@Service
public class SmtpOutreachService {

    private final ConfigurationService configurationService;
    private final OutreachEmailLogRepository emailLogRepository;
    private final BotLogService botLogService;

    public SmtpOutreachService(
            ConfigurationService configurationService,
            OutreachEmailLogRepository emailLogRepository,
            BotLogService botLogService) {
        this.configurationService = configurationService;
        this.emailLogRepository = emailLogRepository;
        this.botLogService = botLogService;
    }

    public SmtpStatus getSmtpStatus() {
        ConfigurationService.DecryptedCredential smtp = configurationService.getCredential(ConfigurationService.CRED_SMTP);
        String host = smtp.host().isBlank() ? "smtp.gmail.com" : smtp.host();
        int port = smtp.port() != null && smtp.port() > 0 ? smtp.port() : 587;
        String senderEmail = smtp.username();
        boolean configured = !senderEmail.isBlank() && !smtp.secret().isBlank();
        return new SmtpStatus(configured, host, port, senderEmail);
    }

    public OutreachEmailLog sendEmail(
            String toEmail,
            String company,
            String role,
            String subject,
            String body,
            String attachmentPathOverride) {

        ConfigurationService.DecryptedCredential smtp = configurationService.getCredential(ConfigurationService.CRED_SMTP);
        String host = smtp.host().isBlank() ? "smtp.gmail.com" : smtp.host();
        int port = smtp.port() != null && smtp.port() > 0 ? smtp.port() : 587;
        String fromEmail = smtp.username();
        String password = smtp.secret();

        if (fromEmail.isBlank() || password.isBlank()) {
            throw new IllegalStateException("SMTP credentials are not configured in Accounts & SMTP.");
        }

        String attachmentPath = (attachmentPathOverride != null && !attachmentPathOverride.isBlank())
                ? attachmentPathOverride
                : configurationService.getOrCreateProfile().getResumePath();

        OutreachEmailLog logEntry = new OutreachEmailLog();
        logEntry.setRecipientEmail(toEmail);
        logEntry.setCompany(company);
        logEntry.setRole(role);
        logEntry.setSubject(subject);
        logEntry.setBody(body);
        logEntry.setAttachmentPath(attachmentPath);

        try {
            JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
            mailSender.setHost(host);
            mailSender.setPort(port);
            mailSender.setUsername(fromEmail);
            mailSender.setPassword(password);

            Properties props = mailSender.getJavaMailProperties();
            props.put("mail.transport.protocol", "smtp");
            props.put("mail.smtp.auth", "true");
            if (port == 465) {
                props.put("mail.smtp.ssl.enable", "true");
            } else {
                props.put("mail.smtp.starttls.enable", "true");
            }

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(body, false);

            if (attachmentPath != null && !attachmentPath.isBlank()) {
                File file = new File(attachmentPath);
                if (file.exists() && file.isFile()) {
                    helper.addAttachment(file.getName(), new FileSystemResource(file));
                }
            }

            mailSender.send(mimeMessage);
            logEntry.setDeliveryStatus("SENT");
            botLogService.info("SMTP", "Successfully sent email outreach to " + toEmail);
            return saveMysqlLog(logEntry);
        } catch (Exception e) {
            logEntry.setDeliveryStatus("FAILED");
            logEntry.setErrorMessage(e.getMessage());
            saveMysqlLog(logEntry);
            botLogService.error("SMTP", "Failed to send email to " + toEmail + ": " + e.getMessage());
            throw new IllegalStateException("SMTP send failed: " + e.getMessage(), e);
        }
    }

    private OutreachEmailLog saveMysqlLog(OutreachEmailLog entry) {
        try {
            return emailLogRepository.save(entry);
        } catch (Exception ignored) {
            return entry;
        }
    }

    public record SmtpStatus(boolean configured, String host, int port, String senderEmail) {
    }
}
