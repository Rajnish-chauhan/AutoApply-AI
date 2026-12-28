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
import java.util.regex.Pattern;

/**
 * Dynamic SMTP Outreach Engine with resume PDF attachment support,
 * strict format + handshake verification, and MySQL delivery telemetry.
 */
@Service
public class SmtpOutreachService {

    private static final Pattern HOST_PATTERN = Pattern.compile(
            "^(?:localhost|(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}|(?:\\d{1,3}\\.){3}\\d{1,3})$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}$");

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
        String host = smtp.host().isBlank() ? "" : smtp.host();
        int port = smtp.port() != null && smtp.port() > 0 ? smtp.port() : 587;
        String senderEmail = smtp.username();
        boolean formatOk = validateParameters(host, port, senderEmail, smtp.secret()) == null;
        boolean configured = smtp.verified() && formatOk;
        return new SmtpStatus(configured, host, port, senderEmail);
    }

    public SmtpTestResult testSmtpConnection(String rawHost, Integer rawPort, String rawEmail, String rawPassword) {
        ConfigurationService.DecryptedCredential saved =
                configurationService.getCredential(ConfigurationService.CRED_SMTP);

        String host = rawHost != null && !rawHost.isBlank() ? rawHost.trim() : saved.host().trim();
        int port = rawPort != null ? rawPort : (saved.port() != null ? saved.port() : 587);
        String senderEmail = rawEmail != null && !rawEmail.isBlank() ? rawEmail.trim() : saved.username().trim();
        String password = (rawPassword != null && !rawPassword.isBlank()) ? rawPassword.trim() : saved.secret();

        String validationError = validateParameters(host, port, senderEmail, password);
        if (validationError != null) {
            configurationService.setCredentialVerified(ConfigurationService.CRED_SMTP, false);
            return new SmtpTestResult(false, validationError);
        }

        try {
            JavaMailSenderImpl mailSender = buildMailSender(host, port, senderEmail, password);
            mailSender.testConnection();
            configurationService.saveCredential(ConfigurationService.CRED_SMTP, senderEmail, password, host, port);
            configurationService.setCredentialVerified(ConfigurationService.CRED_SMTP, true);
            botLogService.info("SMTP", "Verified outbound SMTP connection for " + senderEmail);
            return new SmtpTestResult(true, "SMTP verified and connected (" + senderEmail + ").");
        } catch (Exception e) {
            configurationService.setCredentialVerified(ConfigurationService.CRED_SMTP, false);
            String detail = extractRootCause(e);
            botLogService.warn("SMTP", "SMTP verification failed for " + senderEmail + ": " + detail);
            return new SmtpTestResult(false, "SMTP verification failed: " + detail);
        }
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

        String validationError = validateParameters(host, port, fromEmail, password);
        if (validationError != null) {
            throw new IllegalStateException("SMTP is not configured properly: " + validationError);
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
            JavaMailSenderImpl mailSender = buildMailSender(host, port, fromEmail, password);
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
            configurationService.setCredentialVerified(ConfigurationService.CRED_SMTP, true);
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

    private JavaMailSenderImpl buildMailSender(String host, int port, String username, String password) {
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(host);
        mailSender.setPort(port);
        mailSender.setUsername(username);
        mailSender.setPassword(password);

        Properties props = mailSender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "5000");
        props.put("mail.smtp.writetimeout", "5000");
        if (port == 465) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
        }
        return mailSender;
    }

    String validateParameters(String host, int port, String senderEmail, String password) {
        if (host == null || host.isBlank() || !HOST_PATTERN.matcher(host.trim()).matches()) {
            return "Enter a valid SMTP server hostname (for example, smtp.gmail.com).";
        }
        if (port < 1 || port > 65535) {
            return "SMTP port must be between 1 and 65535.";
        }
        if (senderEmail == null || senderEmail.isBlank() || !EMAIL_PATTERN.matcher(senderEmail.trim()).matches()) {
            return "Enter a valid sender email address (for example, you@gmail.com).";
        }
        if (password == null || password.isBlank()) {
            return "Enter your SMTP password or app password.";
        }
        return null;
    }

    private String extractRootCause(Throwable t) {
        Throwable cur = t;
        String best = t != null && t.getMessage() != null ? t.getMessage() : "Connection failed";
        while (cur != null && cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
            if (cur.getMessage() != null && !cur.getMessage().isBlank()) {
                best = cur.getMessage();
            }
        }
        return best;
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

    public record SmtpTestResult(boolean verified, String message) {
    }
}
