package com.autoapply.web.controller;

import com.autoapply.ai.AiOutreachGeneratorService;
import com.autoapply.domain.mysql.entity.OutreachEmailLog;
import com.autoapply.domain.mysql.entity.RecruiterContact;
import com.autoapply.domain.mysql.repository.OutreachEmailLogRepository;
import com.autoapply.domain.mysql.repository.RecruiterContactRepository;
import com.autoapply.service.ContactExtractorService;
import com.autoapply.service.JobApplicationService;
import com.autoapply.service.SmtpOutreachService;
import com.autoapply.web.dto.SendEmailRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/contacts")
public class RecruiterContactController {

    private final RecruiterContactRepository contactRepository;
    private final OutreachEmailLogRepository emailLogRepository;
    private final ContactExtractorService contactExtractorService;
    private final AiOutreachGeneratorService outreachGeneratorService;
    private final SmtpOutreachService smtpOutreachService;
    private final JobApplicationService jobApplicationService;

    public RecruiterContactController(
            RecruiterContactRepository contactRepository,
            OutreachEmailLogRepository emailLogRepository,
            ContactExtractorService contactExtractorService,
            AiOutreachGeneratorService outreachGeneratorService,
            SmtpOutreachService smtpOutreachService,
            JobApplicationService jobApplicationService) {
        this.contactRepository = contactRepository;
        this.emailLogRepository = emailLogRepository;
        this.contactExtractorService = contactExtractorService;
        this.outreachGeneratorService = outreachGeneratorService;
        this.smtpOutreachService = smtpOutreachService;
        this.jobApplicationService = jobApplicationService;
    }

    @GetMapping
    public List<RecruiterContactResponse> listContacts(@RequestParam(required = false) String search) {
        String q = search != null ? search.trim().toLowerCase() : "";
        return contactRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(c -> q.isBlank() || containsIgnoreCase(c.getCompany(), q)
                        || containsIgnoreCase(c.getRole(), q)
                        || containsIgnoreCase(c.getRecruiterName(), q)
                        || containsIgnoreCase(c.getEmail(), q)
                        || containsIgnoreCase(c.getPhone(), q))
                .map(c -> new RecruiterContactResponse(
                        c.getId(),
                        c.getCompany(),
                        c.getRole(),
                        c.getRecruiterName(),
                        c.getEmail(),
                        c.getPhone(),
                        c.getPlatform(),
                        c.getJobUrl(),
                        contactExtractorService.buildWhatsAppLink(c.getPhone()),
                        c.getCreatedAt()))
                .toList();
    }

    @PostMapping("/{id}/pitch")
    public Map<String, String> generatePitch(@PathVariable Long id) {
        RecruiterContact contact = contactRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Contact not found: " + id));
        String pitch = outreachGeneratorService.generateRecruiterPitch(
                contact.getRecruiterName(), contact.getRole(), contact.getCompany());
        return Map.of("pitch", pitch);
    }

    @PostMapping("/send-email")
    public OutreachEmailLog sendDirectEmail(@Valid @RequestBody SendEmailRequest request) {
        OutreachEmailLog logEntry = smtpOutreachService.sendEmail(
                request.toEmail(),
                request.company(),
                request.role(),
                request.subject(),
                request.body(),
                request.attachmentPath());
        if (request.suggestionId() != null) {
            jobApplicationService.updateStatus(
                    request.suggestionId(),
                    "Applied",
                    "Directly sent cover letter via SMTP Outreach Engine");
        }
        return logEntry;
    }

    @GetMapping("/outreach-logs")
    public List<OutreachEmailLog> getOutreachLogs() {
        return emailLogRepository.findAllByOrderBySentAtDesc();
    }

    private boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase().contains(query);
    }

    public record RecruiterContactResponse(
            Long id,
            String company,
            String role,
            String recruiterName,
            String email,
            String phone,
            String platform,
            String jobUrl,
            String whatsappUrl,
            Instant createdAt) {
    }
}
