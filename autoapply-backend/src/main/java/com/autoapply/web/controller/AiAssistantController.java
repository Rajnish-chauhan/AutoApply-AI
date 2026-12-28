package com.autoapply.web.controller;

import com.autoapply.ai.AiOutreachGeneratorService;
import com.autoapply.ai.AiRagAssistantService;
import com.autoapply.automation.JobScraperService;
import com.autoapply.domain.mongo.document.AiChatMessageDocument;
import com.autoapply.service.TailoredResumePdfService;
import com.autoapply.web.dto.AiChatRequest;
import com.autoapply.web.dto.CoverLetterRequest;
import com.autoapply.web.dto.TailorResumeRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {

    private final AiRagAssistantService ragAssistantService;
    private final AiOutreachGeneratorService outreachGeneratorService;
    private final TailoredResumePdfService tailoredResumePdfService;
    private final JobScraperService jobScraperService;

    public AiAssistantController(
            AiRagAssistantService ragAssistantService,
            AiOutreachGeneratorService outreachGeneratorService,
            TailoredResumePdfService tailoredResumePdfService,
            JobScraperService jobScraperService) {
        this.ragAssistantService = ragAssistantService;
        this.outreachGeneratorService = outreachGeneratorService;
        this.tailoredResumePdfService = tailoredResumePdfService;
        this.jobScraperService = jobScraperService;
    }

    @PostMapping("/chat")
    public AiRagAssistantService.RagChatResponse chat(@Valid @RequestBody AiChatRequest request) {
        return ragAssistantService.chat(request.sessionId(), request.message());
    }

    @GetMapping("/chat/history")
    public List<AiChatMessageDocument> chatHistory(@RequestParam(defaultValue = "default") String sessionId) {
        return ragAssistantService.getChatHistory(sessionId);
    }

    @DeleteMapping("/chat/history")
    public Map<String, Object> clearChatHistory(@RequestParam(defaultValue = "default") String sessionId) {
        ragAssistantService.clearChatHistory(sessionId);
        return Map.of("cleared", true, "sessionId", sessionId);
    }

    @PostMapping("/cover-letter")
    public Map<String, String> generateCoverLetter(@Valid @RequestBody CoverLetterRequest request) {
        String draft = outreachGeneratorService.generateCoverLetter(request.role(), request.company());
        return Map.of("coverLetter", draft);
    }

    @PostMapping("/tailor-resume")
    public Map<String, Object> tailorResume(@Valid @RequestBody TailorResumeRequest request) {
        TailoredResumePdfService.GeneratedPdfResult result = tailoredResumePdfService.generateTailoredResumePdf(
                request.jobTitle(), request.companyName(), request.jobDescription());
        return Map.of(
                "fileName", result.fileName(),
                "filePath", result.filePath(),
                "downloadUrl", "/api/ai/tailor-resume/download/" + result.fileName(),
                "content", result.content()
        );
    }

    @GetMapping("/tailor-resume/download/{fileName}")
    public ResponseEntity<Resource> downloadTailoredPdf(@PathVariable String fileName) {
        Path path = tailoredResumePdfService.resolveResumeFile(fileName);
        if (!Files.exists(path)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + path.getFileName() + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(new FileSystemResource(path));
    }

    @GetMapping("/scrape-preview")
    public List<JobScraperService.ScrapedJobResult> scrapePreview(
            @RequestParam(defaultValue = "Software Engineer") String query,
            @RequestParam(defaultValue = "India") String location,
            @RequestParam(defaultValue = "10") int limit) {
        return jobScraperService.fastScrapeJobs(query, location, limit);
    }
}
