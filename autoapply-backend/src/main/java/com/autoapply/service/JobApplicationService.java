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
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates PostgreSQL JobApplication persistence, Redis O(1) URL deduplication
 * + daily safety cap counters, MongoDB raw job snapshot archiving, and CSV export.
 */
@Service
public class JobApplicationService {

    private static final String REDIS_APPLIED_URLS_KEY = "autoapply:applied_urls";
    private static final String REDIS_APPLIED_TODAY_PREFIX = "autoapply:safety:applied_today:";
    private static final String REDIS_EVALUATED_TODAY_PREFIX = "autoapply:stats:evaluated_today:";
    private static final String REDIS_MATCHES_TODAY_PREFIX = "autoapply:stats:matches_today:";

    private final Set<String> localUrlCache = ConcurrentHashMap.newKeySet();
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
            List<String> urls = jobApplicationRepository.findAllUrls();
            localUrlCache.addAll(urls);
            if (redisEnabled && !urls.isEmpty()) {
                redisTemplate.opsForSet().add(REDIS_APPLIED_URLS_KEY, urls.toArray(String[]::new));
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isAlreadySeen(String url) {
        if (url == null || url.isBlank()) {
            return true;
        }
        if (localUrlCache.contains(url)) {
            return true;
        }
        if (redisEnabled) {
            try {
                Boolean member = redisTemplate.opsForSet().isMember(REDIS_APPLIED_URLS_KEY, url);
                if (Boolean.TRUE.equals(member)) {
                    localUrlCache.add(url);
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        boolean existsInDb = jobApplicationRepository.existsByUrl(url);
        if (existsInDb) {
            localUrlCache.add(url);
        }
        return existsInDb;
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

        JobApplication app = jobApplicationRepository.findByUrl(url).orElseGet(JobApplication::new);
        app.setUrl(url);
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
        localUrlCache.add(url);
        if (redisEnabled) {
            try {
                redisTemplate.opsForSet().add(REDIS_APPLIED_URLS_KEY, url);
            } catch (Exception ignored) {
            }
        }
        if ("Applied".equals(status) || "Manual Approval Apply".equals(status)) {
            incrementDailyCounter(REDIS_APPLIED_TODAY_PREFIX);
        }
        return saved;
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
        try (CSVPrinter printer = new CSVPrinter(sw, CSVFormat.Builder.create()
                .setHeader("URL", "Title", "Company", "Platform", "Status", "Detail", "Score", "Timestamp")
                .get())) {
            for (JobApplication app : apps) {
                printer.printRecord(
                        app.getUrl(),
                        app.getTitle(),
                        app.getCompany(),
                        app.getPlatform(),
                        app.getStatus(),
                        app.getDetail(),
                        app.getMatchScore() != null ? app.getMatchScore() : "",
                        app.getCreatedAt()
                );
            }
            return sw.toString();
        } catch (Exception e) {
            botLogService.error("EXPORT", "CSV export failed: " + e.getMessage());
            throw new IllegalStateException("CSV export failed", e);
        }
    }
}
