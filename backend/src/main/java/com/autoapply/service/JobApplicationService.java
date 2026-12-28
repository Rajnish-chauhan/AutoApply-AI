package com.autoapply.service;

import com.autoapply.domain.mongo.document.ScrapedJobDocument;
import com.autoapply.domain.mongo.repository.ScrapedJobDocumentRepository;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.StringWriter;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Coordinates PostgreSQL JobApplication persistence, Redis O(1) URL deduplication
 * + daily safety cap counters, MongoDB raw job snapshot archiving, and CSV export.
 */
@Service
public class JobApplicationService {

    private static final String REDIS_APPLIED_URLS_KEY = "autoapply:applied_urls";
    private static final String REDIS_APPLIED_SIGNATURES_KEY = "autoapply:applied_signatures";
    private static final String REDIS_APPLIED_TODAY_PREFIX = "autoapply:safety:applied_today:";
    private static final String REDIS_EVALUATED_TODAY_PREFIX = "autoapply:stats:evaluated_today:";
    private static final String REDIS_MATCHES_TODAY_PREFIX = "autoapply:stats:matches_today:";
    private static final Pattern LINKEDIN_JOB_ID_PATTERN = Pattern.compile("/jobs/view/(?:[^/]+-)?(\\d+)");
    private static final Pattern INDEED_JK_PATTERN = Pattern.compile("(?:[?&]|^)jk=([^&#]+)");

    private final Set<String> localUrlCache = ConcurrentHashMap.newKeySet();
    private final Set<String> localSignatureCache = ConcurrentHashMap.newKeySet();
    private final JobApplicationRepository jobApplicationRepository;
    private final ScrapedJobDocumentRepository scrapedJobDocumentRepository;
    private final StringRedisTemplate redisTemplate;
    private final BotLogService botLogService;
    private final boolean redisEnabled;

    public JobApplicationService(
            JobApplicationRepository jobApplicationRepository,
            ScrapedJobDocumentRepository scrapedJobDocumentRepository,
            StringRedisTemplate redisTemplate,
            BotLogService botLogService,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this.jobApplicationRepository = jobApplicationRepository;
        this.scrapedJobDocumentRepository = scrapedJobDocumentRepository;
        this.redisTemplate = redisTemplate;
        this.botLogService = botLogService;
        this.redisEnabled = redisEnabled;
    }

    public void warmUrlCache() {
        try {
            List<JobApplication> existing = jobApplicationRepository.findAll();
            for (JobApplication app : existing) {
                if (app.getUrl() != null && !app.getUrl().isBlank()) {
                    String canonical = canonicalizeUrl(app.getUrl());
                    localUrlCache.add(app.getUrl());
                    if (!canonical.isBlank()) {
                        localUrlCache.add(canonical);
                    }
                }
                String sig = normalizeJobSignature(app.getCompany(), app.getTitle());
                if (!sig.isBlank()) {
                    localSignatureCache.add(sig);
                }
            }
            if (redisEnabled && !localUrlCache.isEmpty()) {
                redisTemplate.opsForSet().add(REDIS_APPLIED_URLS_KEY, localUrlCache.toArray(String[]::new));
            }
            if (redisEnabled && !localSignatureCache.isEmpty()) {
                redisTemplate.opsForSet().add(REDIS_APPLIED_SIGNATURES_KEY, localSignatureCache.toArray(String[]::new));
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isAlreadySeen(String url) {
        return isAlreadySeen(url, null, null);
    }

    public boolean isAlreadySeen(String url, String title, String company) {
        if (url == null || url.isBlank()) {
            return true;
        }
        String canonicalUrl = canonicalizeUrl(url);
        if (localUrlCache.contains(url) || (!canonicalUrl.isBlank() && localUrlCache.contains(canonicalUrl))) {
            return true;
        }

        String signature = normalizeJobSignature(company, title);
        if (!signature.isBlank() && localSignatureCache.contains(signature)) {
            return true;
        }

        if (redisEnabled) {
            try {
                if (Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(REDIS_APPLIED_URLS_KEY, url))
                        || (!canonicalUrl.isBlank()
                        && Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(REDIS_APPLIED_URLS_KEY, canonicalUrl)))) {
                    localUrlCache.add(url);
                    if (!canonicalUrl.isBlank()) {
                        localUrlCache.add(canonicalUrl);
                    }
                    return true;
                }
                if (!signature.isBlank()
                        && Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(REDIS_APPLIED_SIGNATURES_KEY, signature))) {
                    localSignatureCache.add(signature);
                    return true;
                }
            } catch (Exception ignored) {
            }
        }

        boolean existsInDb = jobApplicationRepository.existsByUrl(url)
                || (!canonicalUrl.equals(url) && jobApplicationRepository.existsByUrl(canonicalUrl));
        if (existsInDb) {
            localUrlCache.add(url);
            if (!canonicalUrl.isBlank()) {
                localUrlCache.add(canonicalUrl);
            }
            return true;
        }

        if (!signature.isBlank()) {
            for (JobApplication existing : jobApplicationRepository.findAll()) {
                String existingSig = normalizeJobSignature(existing.getCompany(), existing.getTitle());
                if (signature.equals(existingSig)) {
                    localSignatureCache.add(signature);
                    if (!canonicalUrl.isBlank()) {
                        localUrlCache.add(canonicalUrl);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    public static String canonicalizeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        String trimmed = rawUrl.trim();
        try {
            URI uri = URI.create(trimmed);
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            String path = uri.getPath() != null ? uri.getPath() : "";
            String query = uri.getRawQuery() != null ? uri.getRawQuery() : "";

            if (host.contains("indeed.")) {
                Matcher jk = INDEED_JK_PATTERN.matcher(query);
                if (jk.find()) {
                    String jobKey = URLDecoder.decode(jk.group(1), StandardCharsets.UTF_8);
                    return "https://" + host + "/viewjob?jk=" + jobKey;
                }
            }

            if (host.contains("linkedin.com")) {
                Matcher li = LINKEDIN_JOB_ID_PATTERN.matcher(path);
                if (li.find()) {
                    return "https://www.linkedin.com/jobs/view/" + li.group(1);
                }
                int qIdx = trimmed.indexOf('?');
                return qIdx > 0 ? trimmed.substring(0, qIdx) : trimmed;
            }

            if (host.contains("naukri.com") && path.contains("job-listings")) {
                return "https://" + host + path;
            }

            int qIdx = trimmed.indexOf('?');
            if (qIdx > 0 && (query.contains("utm_") || query.contains("trackingId=") || query.contains("refId="))) {
                return trimmed.substring(0, qIdx);
            }
        } catch (Exception ignored) {
            int qIdx = trimmed.indexOf('?');
            return qIdx > 0 ? trimmed.substring(0, qIdx) : trimmed;
        }
        return trimmed;
    }

    public static String normalizeJobSignature(String company, String title) {
        String normTitle = normalizeToken(title);
        if (normTitle.isBlank()) {
            return "";
        }
        String normCompany = normalizeToken(company);
        if (normCompany.isBlank() || normCompany.equals("unknowncompany") || normCompany.equals("techcompany")) {
            return "";
        }
        return normCompany + "::" + normTitle;
    }

    private static String normalizeToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return raw.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "")
                .trim();
    }

    @Transactional
    public JobApplication saveOrUpdate(
            String url,
            String title,
            String company,
            String platform,
            String status,
            String detail,
            Integer matchScore,
            String aiReason,
            String doubtType,
            String screenshotPath) {

        String canonicalUrl = canonicalizeUrl(url);
        String storageUrl = canonicalUrl.isBlank() ? url : canonicalUrl;

        JobApplication app = jobApplicationRepository.findByUrl(storageUrl)
                .or(() -> storageUrl.equals(url) ? Optional.empty() : jobApplicationRepository.findByUrl(url))
                .or(() -> findBySignature(company, title))
                .orElseGet(JobApplication::new);

        app.setUrl(storageUrl);
        app.setTitle(title != null ? title : "Unknown Role");
        app.setCompany(company != null ? company : "Unknown Company");
        app.setPlatform(platform != null ? platform : "Web Search");
        app.setStatus(status);
        app.setDetail(detail != null ? detail : "");
        if (matchScore != null) {
            app.setMatchScore(matchScore);
        }
        if (aiReason != null) {
            app.setAiReason(aiReason);
        }
        if (doubtType != null) {
            app.setDoubtType(doubtType);
        }
        if (screenshotPath != null) {
            app.setScreenshotPath(screenshotPath);
        }

        JobApplication saved = jobApplicationRepository.save(app);
        localUrlCache.add(storageUrl);
        if (url != null && !url.isBlank()) {
            localUrlCache.add(url);
        }
        String signature = normalizeJobSignature(app.getCompany(), app.getTitle());
        if (!signature.isBlank()) {
            localSignatureCache.add(signature);
        }
        if (redisEnabled) {
            try {
                redisTemplate.opsForSet().add(REDIS_APPLIED_URLS_KEY, storageUrl);
                if (!signature.isBlank()) {
                    redisTemplate.opsForSet().add(REDIS_APPLIED_SIGNATURES_KEY, signature);
                }
            } catch (Exception ignored) {
            }
        }
        if ("Applied".equals(status) || "Manual Approval Apply".equals(status)) {
            incrementDailyCounter(REDIS_APPLIED_TODAY_PREFIX);
        }
        return saved;
    }

    private Optional<JobApplication> findBySignature(String company, String title) {
        String sig = normalizeJobSignature(company, title);
        if (sig.isBlank()) {
            return Optional.empty();
        }
        return jobApplicationRepository.findAll().stream()
                .filter(existing -> sig.equals(normalizeJobSignature(existing.getCompany(), existing.getTitle())))
                .findFirst();
    }

    public void archiveScrapedJobToMongo(
            String url,
            String platform,
            String title,
            String company,
            String location,
            String rawDescription,
            ContactExtractorService.ExtractedContacts contacts,
            String aiRawJson) {
        try {
            ScrapedJobDocument doc = scrapedJobDocumentRepository.findByUrl(url).orElseGet(ScrapedJobDocument::new);
            doc.setUrl(url);
            doc.setPlatform(platform);
            doc.setTitle(title);
            doc.setCompany(company);
            doc.setLocation(location);
            doc.setRawDescription(rawDescription);
            if (contacts != null) {
                doc.setExtractedEmails(contacts.emails());
                doc.setExtractedPhones(contacts.phones());
                doc.setExtractedHrNames(contacts.hrNames());
            }
            doc.setAiEvaluationRawJson(aiRawJson);
            scrapedJobDocumentRepository.save(doc);
        } catch (Exception ignored) {
        }
    }

    public void recordEvaluationToday(boolean matched) {
        incrementDailyCounter(REDIS_EVALUATED_TODAY_PREFIX);
        if (matched) {
            incrementDailyCounter(REDIS_MATCHES_TODAY_PREFIX);
        }
    }

    public long getAppliedTodayCount() {
        return getDailyCounter(REDIS_APPLIED_TODAY_PREFIX);
    }

    public long getEvaluatedTodayCount() {
        return getDailyCounter(REDIS_EVALUATED_TODAY_PREFIX);
    }

    public long getMatchesTodayCount() {
        return getDailyCounter(REDIS_MATCHES_TODAY_PREFIX);
    }

    private final java.util.concurrent.ConcurrentHashMap<String, Long> memoryCounters = new java.util.concurrent.ConcurrentHashMap<>();

    private void incrementDailyCounter(String prefix) {
        String key = prefix + LocalDate.now();
        memoryCounters.merge(key, 1L, Long::sum);
        if (!redisEnabled) {
            return;
        }
        try {
            redisTemplate.opsForValue().increment(key);
            redisTemplate.expire(key, Duration.ofDays(2));
        } catch (Exception ignored) {
        }
    }

    private long getDailyCounter(String prefix) {
        String key = prefix + LocalDate.now();
        if (!redisEnabled) {
            return memoryCounters.getOrDefault(key, 0L);
        }
        try {
            String val = redisTemplate.opsForValue().get(key);
            return val != null ? Long.parseLong(val) : memoryCounters.getOrDefault(key, 0L);
        } catch (Exception e) {
            return memoryCounters.getOrDefault(key, 0L);
        }
    }

    @Transactional
    public Optional<JobApplication> updateStatus(Long id, String newStatus, String newDetail) {
        return jobApplicationRepository.findById(id).map(app -> {
            app.setStatus(newStatus);
            if (newDetail != null && !newDetail.isBlank()) {
                app.setDetail(newDetail);
            }
            JobApplication saved = jobApplicationRepository.save(app);
            if ("Applied".equals(newStatus) || "Manual Approval Apply".equals(newStatus)) {
                incrementDailyCounter(REDIS_APPLIED_TODAY_PREFIX);
            }
            return saved;
        });
    }

    @Transactional
    public Optional<JobApplication> updateStatusByUrl(String url, String expectedOldStatus, String newStatus, String newDetail) {
        return jobApplicationRepository.findByUrl(url)
                .filter(app -> expectedOldStatus == null || expectedOldStatus.equals(app.getStatus()))
                .map(app -> {
                    app.setStatus(newStatus);
                    if (newDetail != null && !newDetail.isBlank()) {
                        app.setDetail(newDetail);
                    }
                    return jobApplicationRepository.save(app);
                });
    }

    public List<JobApplication> getAllHistory() {
        return jobApplicationRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<JobApplication> getSuggestions() {
        return jobApplicationRepository.findByStatusOrderByUpdatedAtDesc("Suggested");
    }

    public List<JobApplication> getDoubtQueue() {
        return jobApplicationRepository.findByStatusOrderByUpdatedAtDesc("Approval Needed");
    }

    public String exportHistoryAsCsv() {
        List<JobApplication> apps = getAllHistory();
        StringWriter sw = new StringWriter();
        java.time.format.DateTimeFormatter dateFmt =
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                        .withZone(java.time.ZoneId.systemDefault());
        try (CSVPrinter printer = new CSVPrinter(sw, CSVFormat.Builder.create()
                .setHeader("Company", "Role", "Platform", "Status", "Detail", "Date", "URL", "Apply URL")
                .get())) {
            for (JobApplication app : apps) {
                String dateCell = app.getCreatedAt() != null ? dateFmt.format(app.getCreatedAt()) : "-";
                String jobUrl = cleanCsvText(app.getUrl(), "");
                String directApplyUrl = resolveDirectApplyUrl(app, jobUrl);
                printer.printRecord(
                        cleanCsvText(app.getCompany(), "Unknown Company"),
                        cleanCsvText(app.getTitle(), "Unknown Role"),
                        cleanCsvText(app.getPlatform(), "Web Search"),
                        cleanCsvText(app.getStatus(), "-"),
                        cleanCsvDetails(app.getDetail(), app.getAiReason()),
                        dateCell,
                        jobUrl,
                        directApplyUrl
                );
            }
            return sw.toString();
        } catch (Exception e) {
            botLogService.error("EXPORT", "CSV export failed: " + e.getMessage());
            throw new IllegalStateException("CSV export failed", e);
        }
    }

    static String resolveDirectApplyUrl(JobApplication app, String fallbackUrl) {
        if (app != null && app.getDetail() != null && !app.getDetail().isBlank()) {
            java.util.regex.Matcher matcher = Pattern.compile("Career (?:Page|Link):\\s*(https?://\\S+)")
                    .matcher(app.getDetail());
            if (matcher.find()) {
                return matcher.group(1).trim();
            }
        }
        return fallbackUrl != null ? fallbackUrl : "";
    }

    private static String cleanCsvDetails(String detail, String aiReason) {
        String raw = (detail != null && !detail.isBlank()) ? detail : (aiReason != null ? aiReason : "");
        if (raw.isBlank()) {
            return "-";
        }
        String singleLine = raw
                .replaceAll("Skipped automatic waiting for [^\\n]+\\n*", "")
                .replace("You can review and submit manually from Approvals when ready.", "")
                .replaceAll("\\r?\\n+", " ")
                .replaceAll("\\s{2,}", " ")
                .trim();
        return singleLine.isBlank() ? "-" : singleLine;
    }

    private static String cleanCsvText(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return raw.replaceAll("\\r?\\n+", " ").replaceAll("\\s{2,}", " ").trim();
    }
}
