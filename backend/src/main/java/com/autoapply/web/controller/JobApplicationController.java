package com.autoapply.web.controller;

import com.autoapply.automation.BotOrchestratorService;
import com.autoapply.automation.StatusTrackerService;
import com.autoapply.domain.mongo.document.ScrapedJobDocument;
import com.autoapply.domain.mongo.repository.ScrapedJobDocumentRepository;
import com.autoapply.domain.mysql.entity.RecruiterContact;
import com.autoapply.domain.mysql.repository.RecruiterContactRepository;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import com.autoapply.service.JobApplicationService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/jobs")
public class JobApplicationController {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private final JobApplicationService jobApplicationService;
    private final JobApplicationRepository jobApplicationRepository;
    private final RecruiterContactRepository recruiterContactRepository;
    private final ScrapedJobDocumentRepository scrapedJobDocumentRepository;
    private final BotOrchestratorService botOrchestratorService;
    private final StatusTrackerService statusTrackerService;

    public JobApplicationController(
            JobApplicationService jobApplicationService,
            JobApplicationRepository jobApplicationRepository,
            RecruiterContactRepository recruiterContactRepository,
            ScrapedJobDocumentRepository scrapedJobDocumentRepository,
            BotOrchestratorService botOrchestratorService,
            StatusTrackerService statusTrackerService) {
        this.jobApplicationService = jobApplicationService;
        this.jobApplicationRepository = jobApplicationRepository;
        this.recruiterContactRepository = recruiterContactRepository;
        this.scrapedJobDocumentRepository = scrapedJobDocumentRepository;
        this.botOrchestratorService = botOrchestratorService;
        this.statusTrackerService = statusTrackerService;
    }

    @GetMapping("/history")
    public List<JobApplication> getHistory() {
        return jobApplicationService.getAllHistory();
    }

    @GetMapping("/suggestions")
    public List<SuggestionResponse> getSuggestions() {
        List<JobApplication> suggestions = jobApplicationService.getSuggestions();
        Map<String, String> emailByUrl = new HashMap<>();
        Map<String, String> emailByCompany = new HashMap<>();

        try {
            for (RecruiterContact c : recruiterContactRepository.findAllByOrderByCreatedAtDesc()) {
                if (c.getEmail() != null && !c.getEmail().isBlank()) {
                    if (c.getJobUrl() != null && !c.getJobUrl().isBlank()) {
                        emailByUrl.putIfAbsent(c.getJobUrl(), c.getEmail().trim());
                    }
                    if (c.getCompany() != null && !c.getCompany().isBlank()) {
                        emailByCompany.putIfAbsent(c.getCompany().trim().toLowerCase(), c.getEmail().trim());
                    }
                }
            }
        } catch (Exception ignored) {
        }

        return suggestions.stream()
                .map(job -> {
                    String resolvedEmail = resolveSuggestionEmail(job, emailByUrl, emailByCompany);
                    String careerUrl = resolveCareerUrl(job);
                    return new SuggestionResponse(
                            job.getId(),
                            job.getUrl(),
                            job.getTitle(),
                            job.getCompany(),
                            job.getPlatform(),
                            job.getStatus(),
                            job.getDetail(),
                            job.getMatchScore(),
                            job.getAiReason(),
                            resolvedEmail,
                            careerUrl,
                            job.getCreatedAt(),
                            job.getUpdatedAt());
                })
                .toList();
    }

    private String resolveSuggestionEmail(
            JobApplication job,
            Map<String, String> emailByUrl,
            Map<String, String> emailByCompany) {
        if (job.getDetail() != null) {
            Matcher m = EMAIL_PATTERN.matcher(job.getDetail());
            if (m.find()) {
                return m.group();
            }
        }
        if (job.getUrl() != null && emailByUrl.containsKey(job.getUrl())) {
            return emailByUrl.get(job.getUrl());
        }
        try {
            ScrapedJobDocument doc = job.getUrl() != null
                    ? scrapedJobDocumentRepository.findByUrl(job.getUrl()).orElse(null)
                    : null;
            if (doc != null && doc.getExtractedEmails() != null && !doc.getExtractedEmails().isEmpty()) {
                return doc.getExtractedEmails().getFirst();
            }
        } catch (Exception ignored) {
        }
        if (job.getCompany() != null) {
            String byComp = emailByCompany.get(job.getCompany().trim().toLowerCase());
            if (byComp != null) {
                return byComp;
            }
        }
        return "";
    }

    private String resolveCareerUrl(JobApplication job) {
        String detail = job.getDetail() != null ? job.getDetail().trim() : "";
        if (detail.startsWith("Career Page:")) {
            return detail.substring("Career Page:".length()).trim();
        }
        if (detail.startsWith("Career Link:")) {
            return detail.substring("Career Link:".length()).trim();
        }
        return job.getUrl() != null ? job.getUrl() : "";
    }

    public record SuggestionResponse(
            Long id,
            String url,
            String title,
            String company,
            String platform,
            String status,
            String detail,
            Integer matchScore,
            String aiReason,
            String suggestedEmail,
            String careerUrl,
            Instant createdAt,
            Instant updatedAt) {
    }

    @PostMapping("/suggestions/{id}/mark-applied")
    public JobApplication markSuggestionApplied(@PathVariable Long id) {
        return jobApplicationService.updateStatus(id, "Applied", "Manually applied and marked done via checklist")
                .orElseThrow(() -> new IllegalArgumentException("Suggestion not found: " + id));
    }

    @GetMapping("/approvals")
    public List<JobApplication> getApprovals() {
        return jobApplicationService.getDoubtQueue();
    }

    @PostMapping("/approvals/{id}/approve")
    public Map<String, Object> approveJob(@PathVariable Long id) {
        JobApplication job = jobApplicationRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Approval item not found: " + id));
        List<Long> queued = botOrchestratorService.applySelectedJobsAsync(List.of(job));
        return Map.of(
                "approved", !queued.isEmpty(),
                "queued", queued.size(),
                "jobId", id,
                "message", "Applying to selected job via all automated paths (fallback to human intervention if blocked)...");
    }

    @PostMapping("/apply-selected")
    public Map<String, Object> applySelectedJobs(@RequestBody ApplySelectedRequest request) {
        List<Long> ids = request != null && request.jobIds() != null ? request.jobIds() : List.of();
        if (ids.isEmpty()) {
            return Map.of("queued", 0, "skippedAlreadyApplied", 0, "jobIds", List.of(), "message", "No jobs selected.");
        }
        List<JobApplication> found = jobApplicationRepository.findAllById(ids);
        long alreadyApplied = found.stream().filter(j -> "Applied".equalsIgnoreCase(j.getStatus())).count();
        List<Long> queuedIds = botOrchestratorService.applySelectedJobsAsync(found);
        return Map.of(
                "queued", queuedIds.size(),
                "skippedAlreadyApplied", alreadyApplied,
                "jobIds", queuedIds,
                "message", queuedIds.isEmpty()
                        ? "No eligible pending jobs selected."
                        : "Queued " + queuedIds.size() + " selected job(s) for multi-strategy apply."
        );
    }

    public record ApplySelectedRequest(List<Long> jobIds) {
    }

    @PostMapping("/approvals/{id}/reject")
    public JobApplication rejectJob(@PathVariable Long id) {
        return jobApplicationService.updateStatus(id, "Manual User Disapproval", "Manual User Disapproval")
                .orElseThrow(() -> new IllegalArgumentException("Approval item not found: " + id));
    }

    @PostMapping("/tracker/scan")
    public Map<String, Object> scanStatuses() {
        boolean started = statusTrackerService.triggerStatusScanAsync();
        return Map.of("started", started);
    }

    @GetMapping("/export/csv")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        String csv = "\uFEFF" + jobApplicationService.exportHistoryAsCsv(status, q);
        String fileName = "autoapply_applications_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/export/pdf")
    public ResponseEntity<byte[]> exportPdf(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        byte[] pdf = jobApplicationService.exportHistoryAsPdf(status, q);
        String fileName = "autoapply_applications_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".pdf";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
