package com.autoapply.service;

import com.autoapply.domain.mysql.entity.DailyMetricSnapshot;
import com.autoapply.domain.mysql.repository.DailyMetricSnapshotRepository;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregates live KPI metrics across PostgreSQL (applications), Redis (daily session counters),
 * and syncs daily snapshots into MySQL analytics ledger.
 */
@Service
public class DashboardAnalyticsService {

    private final JobApplicationRepository jobApplicationRepository;
    private final DailyMetricSnapshotRepository snapshotRepository;
    private final JobApplicationService jobApplicationService;
    private final ConfigurationService configurationService;

    public DashboardAnalyticsService(
            JobApplicationRepository jobApplicationRepository,
            DailyMetricSnapshotRepository snapshotRepository,
            JobApplicationService jobApplicationService,
            ConfigurationService configurationService) {
        this.jobApplicationRepository = jobApplicationRepository;
        this.snapshotRepository = snapshotRepository;
        this.jobApplicationService = jobApplicationService;
        this.configurationService = configurationService;
    }

    public DashboardMetrics getMetrics(boolean botRunning, boolean botPaused, String currentStatus) {
        return getMetrics(botRunning, botPaused, false, currentStatus, "", "");
    }

    public DashboardMetrics getMetrics(
            boolean botRunning,
            boolean botPaused,
            boolean botStopping,
            String currentStatus) {
        return getMetrics(botRunning, botPaused, botStopping, currentStatus, "", "");
    }

    public DashboardMetrics getMetrics(
            boolean botRunning,
            boolean botPaused,
            boolean botStopping,
            String currentStatus,
            String lastStopReason,
            String lastStopCategory) {
        long applied = jobApplicationRepository.countByStatusIn(List.of("Applied", "Manual Approval Apply"));
        long skipped = jobApplicationRepository.countByStatusIn(List.of("Skipped", "Rejected", "Manual User Disapproval"));
        long suggested = jobApplicationRepository.countByStatus("Suggested");
        long approvalNeeded = jobApplicationRepository.countByStatus("Approval Needed");
        long total = applied + skipped + suggested;

        double successRate = (applied + skipped) > 0
                ? Math.round(((double) applied / (applied + skipped)) * 1000.0) / 10.0
                : 0.0;

        long indeedCount = jobApplicationRepository.countByPlatform("Indeed");
        long naukriCount = jobApplicationRepository.countByPlatform("Naukri");
        long linkedinCount = jobApplicationRepository.countByPlatform("LinkedIn");
        long webCount = jobApplicationRepository.countByPlatform("Web Search");

        Map<String, Long> platforms = new LinkedHashMap<>();
        platforms.put("Indeed", indeedCount);
        platforms.put("Naukri", naukriCount);
        platforms.put("LinkedIn", linkedinCount);
        platforms.put("Web Search", webCount);

        long evaluatedToday = jobApplicationService.getEvaluatedTodayCount();
        long matchesToday = jobApplicationService.getMatchesTodayCount();
        long appliedToday = jobApplicationService.getAppliedTodayCount();
        SearchSettings settings = configurationService.getOrCreateSettings();

        syncTodaySnapshotToMysql(
                evaluatedToday, matchesToday, applied, skipped, suggested,
                indeedCount, naukriCount, linkedinCount, webCount);

        return new DashboardMetrics(
                applied,
                skipped,
                suggested,
                approvalNeeded,
                total,
                successRate,
                evaluatedToday,
                matchesToday,
                appliedToday,
                settings.getDailyApplyCap(),
                settings.isSafeMode(),
                botRunning,
                botPaused,
                botStopping,
                currentStatus,
                lastStopReason != null ? lastStopReason : "",
                lastStopCategory != null ? lastStopCategory : "",
                platforms
        );
    }

    private void syncTodaySnapshotToMysql(
            long evaluatedToday,
            long matchesToday,
            long applied,
            long skipped,
            long suggested,
            long indeed,
            long naukri,
            long linkedin,
            long web) {
        try {
            LocalDate today = LocalDate.now();
            DailyMetricSnapshot snap = snapshotRepository.findByMetricDate(today).orElseGet(() -> {
                DailyMetricSnapshot s = new DailyMetricSnapshot();
                s.setMetricDate(today);
                return s;
            });
            snap.setEvaluatedCount(evaluatedToday);
            snap.setMatchesCount(matchesToday);
            snap.setAppliedCount(applied);
            snap.setSkippedCount(skipped);
            snap.setSuggestedCount(suggested);
            snap.setIndeedCount(indeed);
            snap.setNaukriCount(naukri);
            snap.setLinkedinCount(linkedin);
            snap.setWebCount(web);
            snapshotRepository.save(snap);
        } catch (Exception ignored) {
        }
    }

    public record DashboardMetrics(
            long applied,
            long skipped,
            long suggested,
            long approvalNeeded,
            long totalEvaluated,
            double successRate,
            long evaluatedToday,
            long matchesToday,
            long appliedToday,
            int dailyApplyCap,
            boolean safeMode,
            boolean botRunning,
            boolean botPaused,
            boolean botStopping,
            String currentStatus,
            String lastStopReason,
            String lastStopCategory,
            Map<String, Long> platforms) {
    }
}
