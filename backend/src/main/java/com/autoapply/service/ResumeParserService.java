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
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Parses candidate PDF resumes using Spring AI PagePdfDocumentReader,
 * caches in-memory and in Redis, and persists chunks to MongoDB as best-effort.
 */
@Service
public class ResumeParserService {

    private static final String REDIS_RESUME_CACHE_KEY = "autoapply:resume:latest_text";

    private final ConfigurationService configurationService;
    private final ResumeDocumentRepository resumeDocumentRepository;
    private final StringRedisTemplate redisTemplate;
    private final BotLogService botLogService;
    private final boolean redisEnabled;
    private final Map<Long, ResumeDocument> memoryCache = new ConcurrentHashMap<>();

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
        if (pathStr != null && !pathStr.isBlank()) {
            File file = new File(pathStr);
            if (file.exists() && file.isFile()) {
                return parseAndPersist(profile.getId(), file.toPath()).getRawText();
            }
        }
        ResumeDocument cached = memoryCache.get(profile.getId());
        if (cached != null && cached.getRawText() != null && !cached.getRawText().isBlank()) {
            return cached.getRawText();
        }
        return getCachedOrMongoFallback(profile.getId())
                .orElse("Resume file not found at local path.");
    }

    public String getResumeSummarySnippet(int maxChars) {
        if (maxChars <= 0) {
            return "";
        }
        String text = extractResumeText();
        if (text == null || text.isBlank() || text.startsWith("Resume file not found")) {
            return "";
        }
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }

    public String extractCandidateLocationFromResume() {
        String text = getResumeSummarySnippet(1200);
        return extractLocationFromText(text);
    }

    public String extractCandidateCityFromResume() {
        String loc = extractCandidateLocationFromResume();
        if (loc.isBlank()) {
            return "";
        }
        int comma = loc.indexOf(',');
        return comma > 0 ? loc.substring(0, comma).trim() : loc.trim();
    }

    public static String extractLocationFromText(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String[] lines = text.split("\\R");
        int maxLines = Math.min(lines.length, 15);
        java.util.regex.Pattern cityCountry = java.util.regex.Pattern.compile(
                "^[A-Z][a-zA-Z.\\s]{1,30},\\s*[A-Z][a-zA-Z.\\s]{1,30}(?:,\\s*[A-Z][a-zA-Z.\\s]{1,30})?$");

        for (int i = 0; i < maxLines; i++) {
            String[] segments = lines[i].split("[|•·\\t;]");
            for (String rawSeg : segments) {
                String seg = rawSeg.trim().replaceAll("^(?i)(location|address|city)\\s*[:\\-]\\s*", "");
                if (seg.isBlank() || seg.length() > 60) {
                    continue;
                }
                String lower = seg.toLowerCase();
                if (lower.contains("@") || lower.contains("http") || lower.contains("github")
                        || lower.contains("linkedin") || lower.contains("phone") || lower.contains("email")
                        || lower.contains("developer") || lower.contains("engineer") || lower.contains("summary")
                        || lower.contains("intern") || lower.matches(".*\\d{5,}.*")) {
                    continue;
                }
                if (cityCountry.matcher(seg).matches()) {
                    return seg;
                }
            }
        }
        return "";
    }

    public ResumeDocument getLatestParsedResume(CandidateProfile profile) {
        if (profile == null || profile.getId() == null) {
            return null;
        }
        ResumeDocument cached = memoryCache.get(profile.getId());
        if (cached != null && isSameFile(cached.getFilePath(), profile.getResumePath())) {
            return cached;
        }

        try {
            Optional<ResumeDocument> fromMongo =
                    resumeDocumentRepository.findTopByCandidateIdOrderByParsedAtDesc(profile.getId());
            if (fromMongo.isPresent() && isSameFile(fromMongo.get().getFilePath(), profile.getResumePath())) {
                memoryCache.put(profile.getId(), fromMongo.get());
                return fromMongo.get();
            }
        } catch (Exception ignored) {
        }

        if (profile.getResumePath() != null && !profile.getResumePath().isBlank()) {
            Path p = Paths.get(profile.getResumePath());
            if (Files.exists(p) && Files.isRegularFile(p)) {
                try {
                    return parseAndPersist(profile.getId(), p);
                } catch (Exception ignored) {
                }
            }
        }
        return cached;
    }

    public ResumeDocument parseAndPersist(Long candidateId, Path pdfPath) {
        if (!Files.exists(pdfPath) || !Files.isRegularFile(pdfPath)) {
            throw new IllegalArgumentException("Resume PDF does not exist: " + pdfPath);
        }

        List<String> pageChunks;
        try {
            PagePdfDocumentReader pdfReader = new PagePdfDocumentReader(new FileSystemResource(pdfPath));
            List<Document> docs = pdfReader.get();
            pageChunks = docs.stream()
                    .map(Document::getText)
                    .filter(t -> t != null && !t.isBlank())
                    .toList();
        } catch (Exception e) {
            botLogService.error("RESUME", "Failed to read PDF file: " + e.getMessage());
            throw new IllegalArgumentException("Unable to read PDF file: " + e.getMessage(), e);
        }

        String combinedText = pageChunks.stream()
                .map(chunk -> chunk.replaceAll("[ \\t]+", " ").trim())
                .filter(s -> !s.isBlank())
                .collect(Collectors.joining("\n\n"))
                .trim();
        if (combinedText.isBlank()) {
            combinedText = "PDF uploaded (no selectable text detected — scanned or image-only PDF).";
        }

        ResumeDocument resumeDoc = new ResumeDocument();
        resumeDoc.setCandidateId(candidateId);
        resumeDoc.setFileName(pdfPath.getFileName().toString());
        resumeDoc.setFilePath(pdfPath.toAbsolutePath().normalize().toString());
        resumeDoc.setRawText(combinedText);
        resumeDoc.setPageCount(pageChunks.size());
        resumeDoc.setPageChunks(pageChunks);
        resumeDoc.setParsedAt(Instant.now());

        memoryCache.put(candidateId, resumeDoc);
        cacheResumeText(combinedText);

        try {
            ResumeDocument existing = resumeDocumentRepository
                    .findTopByCandidateIdOrderByParsedAtDesc(candidateId)
                    .orElse(null);
            if (existing != null) {
                resumeDoc.setId(existing.getId());
            }
            ResumeDocument saved = resumeDocumentRepository.save(resumeDoc);
            memoryCache.put(candidateId, saved);
            botLogService.info("RESUME", "Parsed PDF resume (" + pageChunks.size() + " pages): " + saved.getFileName());
            return saved;
        } catch (Exception mongoErr) {
            botLogService.info("RESUME", "Parsed PDF resume (" + pageChunks.size() + " pages, local store): " + resumeDoc.getFileName());
            return resumeDoc;
        }
    }

    private boolean isSameFile(String cachedPath, String profilePath) {
        if (profilePath == null || profilePath.isBlank()) {
            return cachedPath == null || cachedPath.isBlank();
        }
        if (cachedPath == null || cachedPath.isBlank()) {
            return false;
        }
        return Paths.get(cachedPath).toAbsolutePath().normalize()
                .equals(Paths.get(profilePath).toAbsolutePath().normalize());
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
