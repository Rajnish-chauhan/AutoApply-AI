package com.autoapply.web.controller;

import com.autoapply.automation.BotOrchestratorService;
import com.autoapply.automation.StatusTrackerService;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import com.autoapply.service.JobApplicationService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jobs")
public class JobApplicationController {

    private final JobApplicationService jobApplicationService;
    private final JobApplicationRepository jobApplicationRepository;
    private final BotOrchestratorService botOrchestratorService;
    private final StatusTrackerService statusTrackerService;

    public JobApplicationController(
            JobApplicationService jobApplicationService,
            JobApplicationRepository jobApplicationRepository,
            BotOrchestratorService botOrchestratorService,
            StatusTrackerService statusTrackerService) {
        this.jobApplicationService = jobApplicationService;
        this.jobApplicationRepository = jobApplicationRepository;
        this.botOrchestratorService = botOrchestratorService;
        this.statusTrackerService = statusTrackerService;
    }

    @GetMapping("/history")
    public List<JobApplication> getHistory() {
        return jobApplicationService.getAllHistory();
    }

    @GetMapping("/suggestions")
    public List<JobApplication> getSuggestions() {
        return jobApplicationService.getSuggestions();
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
        jobApplicationService.updateStatus(id, "Manual Approval Apply", "Approved by user â€” applying in background");
        botOrchestratorService.applySingleApprovedJobAsync(job);
        return Map.of("approved", true, "jobId", id, "message", "Applying to approved job in background...");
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
    public ResponseEntity<byte[]> exportCsv() {
        String csv = jobApplicationService.exportHistoryAsCsv();
        String fileName = "applied_jobs_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
