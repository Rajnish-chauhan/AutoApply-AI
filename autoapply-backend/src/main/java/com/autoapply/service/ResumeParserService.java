package com.autoapply.service;

import com.autoapply.domain.mongo.document.ResumeDocument;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Parses candidate PDF resumes using Spring AI PagePdfDocumentReader,
 * persists structured chunks in MongoDB, and caches extracted text in Redis.
 */
@Service
public class ResumeParserService {

    private static final String REDIS_RESUME_CACHE_KEY = "autoapply:resume:latest_text";

    private final ConfigurationService configurationService;
    private final ResumeDocumentRepository resumeDocumentRepository;
    private final StringRedisTemplate redisTemplate;
    private final BotLogService botLogService;
    private final boolean redisEnabled;

    public ResumeParserService(
            ConfigurationService configurationService,
            ResumeDocumentRepository resumeDocumentRepository,
            StringRedisTemplate redisTemplate,
            BotLogService botLogService,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this.configurationService = configurationService;
        this.resumeDocumentRepository = resumeDocumentRepository;
        this.redisTemplate = redisTemplate;
        this.botLogService = botLogService;
        this.redisEnabled = redisEnabled;
    }

    public String extractResumeText() {
        CandidateProfile profile = configurationService.getOrCreateProfile();
        String pathStr = profile.getResumePath();
        if (pathStr == null || pathStr.isBlank()) {
            return getCachedOrMongoFallback(profile.getId())
                    .orElse("Resume file not found at local path.");
        }

        File file = new File(pathStr);
        if (!file.exists() || !file.isFile()) {
            return getCachedOrMongoFallback(profile.getId())
                    .orElse("Resume file not found at local path: " + pathStr);
        }

        return parseAndPersist(profile.getId(), file.toPath()).getRawText();
    }

    public ResumeDocument parseAndPersist(Long candidateId, Path pdfPath) {
        try {
            if (!Files.exists(pdfPath)) {
                throw new IllegalArgumentException("Resume PDF does not exist: " + pdfPath);
            }

            PagePdfDocumentReader pdfReader = new PagePdfDocumentReader(new FileSystemResource(pdfPath));
            List<Document> docs = pdfReader.get();
            List<String> pageChunks = docs.stream()
                    .map(Document::getText)
                    .filter(t -> t != null && !t.isBlank())
                    .toList();
            String combinedText = pageChunks.stream().collect(Collectors.joining("\n\n")).trim();

            ResumeDocument resumeDoc = resumeDocumentRepository
                    .findTopByCandidateIdOrderByParsedAtDesc(candidateId)
                    .orElseGet(ResumeDocument::new);

            resumeDoc.setCandidateId(candidateId);
            resumeDoc.setFileName(pdfPath.getFileName().toString());
            resumeDoc.setFilePath(pdfPath.toAbsolutePath().toString());
            resumeDoc.setRawText(combinedText);
            resumeDoc.setPageCount(pageChunks.size());
            resumeDoc.setPageChunks(pageChunks);
            resumeDoc.setParsedAt(Instant.now());

            ResumeDocument saved = resumeDocumentRepository.save(resumeDoc);
            cacheResumeText(combinedText);
            botLogService.info("RESUME", "Parsed PDF resume (" + pageChunks.size() + " pages) into MongoDB: " + saved.getFileName());
            return saved;
        } catch (Exception e) {
            botLogService.error("RESUME", "Failed to parse resume PDF: " + e.getMessage());
            ResumeDocument fallback = new ResumeDocument();
            fallback.setCandidateId(candidateId);
            fallback.setFileName(pdfPath.getFileName().toString());
            fallback.setFilePath(pdfPath.toString());
            fallback.setRawText("Error reading resume PDF: " + e.getMessage());
            return fallback;
        }
    }

    private Optional<String> getCachedOrMongoFallback(Long candidateId) {
        if (redisEnabled) {
            try {
                String cached = redisTemplate.opsForValue().get(REDIS_RESUME_CACHE_KEY);
                if (cached != null && !cached.isBlank()) {
                    return Optional.of(cached);
                }
            } catch (Exception ignored) {
            }
        }
        try {
            return resumeDocumentRepository.findTopByCandidateIdOrderByParsedAtDesc(candidateId)
                    .map(ResumeDocument::getRawText)
                    .filter(t -> !t.isBlank());
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private void cacheResumeText(String text) {
        if (!redisEnabled) {
            return;
        }
        try {
            if (text != null && !text.isBlank()) {
                redisTemplate.opsForValue().set(REDIS_RESUME_CACHE_KEY, text, Duration.ofHours(12));
            }
        } catch (Exception ignored) {
        }
    }
}
