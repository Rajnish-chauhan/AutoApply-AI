package com.autoapply.automation;

import com.autoapply.ai.AiJobEvaluatorService;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orchestrates the autonomous multi-platform job search & auto-apply bot.
 * All Playwright BrowserContext/Page operations execute strictly on the owning Playwright
 * thread to satisfy Playwright Java's single-thread affinity requirement.
 */
@Service
public class BotOrchestratorService {

    private static final int MAX_PLATFORM_PAGES = 25;
    private static final Pattern CAREER_URL_PATTERN = Pattern.compile("(?i)Career\\s+(?:Page|Link):\\s*(https?://\\S+)");

    private final ConcurrentLinkedQueue<JobApplication> approvedJobQueue = new ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.AtomicBoolean standaloneDrainScheduled = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final ExecutorService singleApplyExecutor = Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("autoapply-single-apply-", 0).factory());
    private final BotStateHolder stateHolder;
    private final ConfigurationService configurationService;
    private final JobApplicationService jobApplicationService;
    private final JobApplicationRepository jobApplicationRepository;
    private final PlaywrightBrowserManager browserManager;
    private final PlatformCrawlerService crawlerService;
    private final FormAutofillerService autofillerService;
    private final BotLogService botLogService;

    public BotOrchestratorService(
            BotStateHolder stateHolder,
            ConfigurationService configurationService,
            JobApplicationService jobApplicationService,
            PlaywrightBrowserManager browserManager,
            PlatformCrawlerService crawlerService,
            FormAutofillerService autofillerService,
            BotLogService botLogService) {
        this(stateHolder, configurationService, jobApplicationService, null,
                browserManager, crawlerService, autofillerService, botLogService);
    }

    @Autowired
    public BotOrchestratorService(
            BotStateHolder stateHolder,
            ConfigurationService configurationService,
            JobApplicationService jobApplicationService,
            JobApplicationRepository jobApplicationRepository,
            PlaywrightBrowserManager browserManager,
            PlatformCrawlerService crawlerService,
            FormAutofillerService autofillerService,
            BotLogService botLogService) {
        this.stateHolder = stateHolder;
        this.configurationService = configurationService;
        this.jobApplicationService = jobApplicationService;
        this.jobApplicationRepository = jobApplicationRepository;
        this.browserManager = browserManager;
        this.crawlerService = crawlerService;
        this.autofillerService = autofillerService;
        this.botLogService = botLogService;
    }

    public boolean startBot() {
        Thread existingThread = stateHolder.getBotThread();
        if (stateHolder.isBotStopping()
                || (existingThread != null && existingThread.isAlive())
                || !stateHolder.compareAndSetRunning(false, true)) {
            return false;
        }
        stateHolder.setBotPaused(false);
        stateHolder.setBotStopping(false);
        stateHolder.clearLastStop();
        stateHolder.setPausedFromStatus("Connecting Portals...");
        stateHolder.setCurrentStatus("Searching Jobs...");
        botLogService.broadcastStatus(Map.of(
                "running", true,
                "paused", false,
                "stopping", false,
                "status", "Searching Jobs...",
                "lastStopReason", "",
                "lastStopCategory", ""));

        Thread.ofVirtual().name("autoapply-bot-main").start(this::runBotLoop);
        return true;
    }

    public boolean togglePause() {
        if (!stateHolder.isBotRunning() || stateHolder.isBotStopping()) {
            return false;
        }
        boolean next = !stateHolder.isBotPaused();
        if (next) {
            String activeStatus = stateHolder.getCurrentStatus();
            if (activeStatus != null && !"Paused".equalsIgnoreCase(activeStatus)) {
                stateHolder.setPausedFromStatus(activeStatus);
            }
            stateHolder.setBotPaused(true);
            stateHolder.setCurrentStatus("Paused");
        } else {
            stateHolder.setBotPaused(false);
            String resumedStatus = stateHolder.getPausedFromStatus();
            if (resumedStatus == null || resumedStatus.isBlank() || "Idle".equalsIgnoreCase(resumedStatus)) {
                resumedStatus = "Searching Jobs...";
            }
            stateHolder.setCurrentStatus(resumedStatus);
        }
        botLogService.info("BOT", next ? "Automation paused by user." : "Automation resumed.");
        botLogService.broadcastStatus(Map.of(
                "running", stateHolder.isBotRunning(),
                "paused", next,
                "stopping", false,
                "status", stateHolder.getCurrentStatus()));
        return next;
    }

    public void stopBot() {
        if (!stateHolder.isBotRunning() && !stateHolder.isBotStopping()) {
            return;
        }
        stateHolder.setBotStopping(true);
        stateHolder.setBotRunning(false);
        stateHolder.setBotPaused(false);
        stateHolder.setCurrentStatus("Stopping...");
        botLogService.info("BOT", "Stop requested — closing automation session...");
        botLogService.broadcastStatus(Map.of(
                "running", false,
                "paused", false,
                "stopping", true,
                "status", "Stopping..."));
        stateHolder.interruptBotThread();
    }

    private void runBotLoop() {
        stateHolder.setBotThread(Thread.currentThread());
        botLogService.info("BOT", "Starting AutoApply AI Autonomous Job Bot Loop...");
        jobApplicationService.warmUrlCache();

        boolean stoppedByUser = false;
        long appliedBefore = jobApplicationService.getAppliedTodayCount();
        RunSummary summary = null;
        try {
            browserManager.acquireProfileLockInterruptibly();
            try (Playwright playwright = Playwright.create();
                 BrowserContext context = launchBrowserWithRetry(playwright)) {

            stateHolder.setActiveBrowserContext(context);
            SearchSettings settings = configurationService.getOrCreateSettings();
            Map<String, Page> platformPages = preparePlatformPages(context, settings.getTargetPlatforms());

            // Consolidate to 1 shared search tab across portals so at most 1-2 tabs ever stay open.
            if (platformPages.size() > 1) {
                Page sharedSearchTab = platformPages.values().iterator().next();
                for (String key : new ArrayList<>(platformPages.keySet())) {
                    platformPages.put(key, sharedSearchTab);
                }
                browserManager.enforceMaxTabs(context, 1, sharedSearchTab);
            }

            if (stateHolder.isBotRunning()) {
                try {
                    summary = runRoundRobinCrawlWithSummary(context, settings, platformPages);
                    drainApprovedJobsOnOwnerThread(context);
                } finally {
                    browserManager.closeAllTabsCleanly(context);
                }
                if (stateHolder.isBotRunning() && !stateHolder.isBotStopping() && summary != null) {
                    long appliedDelta = Math.max(0L, jobApplicationService.getAppliedTodayCount() - appliedBefore);
                    StopOutcome outcome = resolveStopOutcome(settings, platformPages, summary, appliedDelta);
                    stateHolder.setLastStop(outcome.category(), outcome.reason());
                    botLogService.info("BOT", outcome.reason());
                    botLogService.broadcastApplicationEvent(
                            "COMPLETED", "AutoApply AI", "Job search finished",
                            "", 0, outcome.reason(), "");
                }
            } else {
                stoppedByUser = true;
                browserManager.closeAllTabsCleanly(context);
            }
            }
        } catch (Exception e) {
            if (stateHolder.isBotRunning() && !stateHolder.isBotStopping()) {
                String msg = e.getMessage() != null ? e.getMessage() : "Browser launch failed";
                String simplified = simplifyBrowserError(msg);
                stateHolder.setLastStop("error", simplified);
                botLogService.error("BOT", "Automation stopped due to browser error: " + msg);
                botLogService.broadcastApplicationEvent(
                        "BOT_ERROR", "Browser", "Automation stopped", "",
                        0, simplified, "");
            } else {
                stoppedByUser = true;
                botLogService.info("BOT", "Browser session closed cleanly.");
            }
        } finally {
            browserManager.releaseProfileLock();
            Thread.interrupted();
            stateHolder.setBotThread(null);
            stateHolder.setActiveBrowserContext(null);
            stateHolder.setBotRunning(false);
            stateHolder.setBotPaused(false);
            stateHolder.setBotStopping(false);
            stateHolder.setCurrentStatus("Idle");
            if (stoppedByUser && stateHolder.getLastStopReason().isBlank()) {
                stateHolder.setLastStop("user_stopped", "Search stopped by you.");
            }
            if (!stoppedByUser) {
                botLogService.info("BOT", "Job Bot Stopped.");
            }
            botLogService.broadcastStatus(Map.of(
                    "running", false,
                    "paused", false,
                    "stopping", false,
                    "status", "Idle",
                    "lastStopReason", stateHolder.getLastStopReason(),
                    "lastStopCategory", stateHolder.getLastStopCategory()));
        }
    }

    private BrowserContext launchBrowserWithRetry(Playwright playwright) {
        try {
            return browserManager.launchPersistentContext(playwright, true);
        } catch (Exception firstError) {
            if (!stateHolder.isBotRunning()) {
                throw firstError;
            }
            botLogService.warn("BROWSER", "Browser profile lock busy — retrying launch in 2s...");
            PlaywrightBrowserManager.sleepSeconds(2);
            return browserManager.launchPersistentContext(playwright, true);
        }
    }

    private String simplifyBrowserError(String raw) {
        if (raw == null) return "Unexpected browser error.";
        String lower = raw.toLowerCase();
        if (lower.contains("processsingleton") || lower.contains("lock") || lower.contains("targetclosed")) {
            return "Close any other Edge automation window holding the profile and click Start again.";
        }
        return raw.length() > 140 ? raw.substring(0, 140) : raw;
    }

    Map<String, Page> preparePlatformPages(BrowserContext context, List<String> targetPlatforms) {
        Map<String, Page> readyPages = new LinkedHashMap<>();
        if (targetPlatforms == null || targetPlatforms.isEmpty()) {
            return readyPages;
        }

        List<String> portals = List.of("Indeed", "Naukri", "LinkedIn");
        for (String portal : portals) {
            if (!stateHolder.isBotRunning()) {
                break;
            }
            if (targetPlatforms.stream().noneMatch(p -> p.equalsIgnoreCase(portal))) {
                continue;
            }

            stateHolder.setCurrentStatus("Connecting " + portal + "...");
            Page page = readyPages.isEmpty() && !context.pages().isEmpty()
                    ? context.pages().getFirst()
                    : context.newPage();

            boolean authenticated = switch (portal) {
                case "Indeed" -> browserManager.verifyIndeedAuth(page);
                case "Naukri" -> browserManager.verifyNaukriAuth(page);
                case "LinkedIn" -> browserManager.verifyLinkedInAuth(page);
                default -> false;
            };

            if (authenticated && stateHolder.isBotRunning()) {
                readyPages.put(portal, page);
            } else {
                botLogService.warn("AUTH", "Skipping " + portal + " for this run (manual sign-in/verification needed). Continuing...");
                if (!readyPages.isEmpty() && page != null && !page.isClosed()) {
                    try {
                        page.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return readyPages;
    }

    record RunSummary(
            boolean noQueries,
            boolean safetyCapReached,
            boolean maxPerQueryReached,
            int totalListingsSeen,
            int totalUnseenProcessed,
            Set<String> blockedPlatforms) {
    }

    record StopOutcome(String category, String reason) {
    }

    void runRoundRobinCrawl(BrowserContext context, SearchSettings settings, Map<String, Page> platformPages) {
        runRoundRobinCrawlWithSummary(context, settings, platformPages);
    }

    RunSummary runRoundRobinCrawlWithSummary(BrowserContext context, SearchSettings settings, Map<String, Page> platformPages) {
        List<String> queries = settings.getQueries();
        if (queries == null || queries.isEmpty()) {
            botLogService.warn("BOT", "No search queries configured — nothing to crawl.");
            return new RunSummary(true, false, false, 0, 0, Set.of());
        }

        List<String> rotationPlatforms = new ArrayList<>(platformPages.keySet());
        boolean webSearchSelected = settings.getTargetPlatforms() != null
                && settings.getTargetPlatforms().stream().anyMatch(p -> "Web Search".equalsIgnoreCase(p));
        if (webSearchSelected && !rotationPlatforms.contains("Web Search")) {
            rotationPlatforms.add("Web Search");
        }

        if (rotationPlatforms.isEmpty()) {
            botLogService.warn("BOT", "None of the selected job portals in Job Search Filters are signed in or ready.");
            return new RunSummary(false, false, false, 0, 0, Set.of());
        } else {
            botLogService.info("BOT", "Sequential portal-by-portal apply active across: " + String.join(" -> ", rotationPlatforms));
        }

        int maxJobs = (settings.getMaxJobsPerQuery() >= 9999 || settings.getMaxJobsPerQuery() <= 0)
                ? Integer.MAX_VALUE
                : settings.getMaxJobsPerQuery();

        Set<String> blockedPlatforms = new LinkedHashSet<>();
        int totalListingsSeen = 0;
        int totalUnseenProcessed = 0;
        boolean safetyCapReached = false;
        boolean maxPerQueryReached = false;

        // Complete each enabled portal and query sequentially one-by-one without continuously switching tabs.
        for (String platform : rotationPlatforms) {
            if (!stateHolder.isBotRunning()) {
                return new RunSummary(false, safetyCapReached, maxPerQueryReached,
                        totalListingsSeen, totalUnseenProcessed, blockedPlatforms);
            }
            if (blockedPlatforms.contains(platform)) {
                continue;
            }

            int maxPagesForPlatform = "Web Search".equals(platform) ? 1 : MAX_PLATFORM_PAGES;
            for (String query : queries) {
                if (!stateHolder.isBotRunning() || blockedPlatforms.contains(platform)) {
                    break;
                }
                int processedForKey = 0;
                int activePageNum = 0;
                int consecutiveZeroNewPages = 0;

                for (int pass = 0; pass < maxPagesForPlatform && stateHolder.isBotRunning(); pass++) {
                    int remaining = maxJobs == Integer.MAX_VALUE
                            ? Integer.MAX_VALUE
                            : (maxJobs - processedForKey);
                    if (remaining <= 0) {
                        maxPerQueryReached = true;
                        break;
                    }

                    drainApprovedJobsOnOwnerThread(context);

                    String statusLabel = "Applying One-by-One · " + platform + " (" + query + ")";
                    stateHolder.setCurrentStatus(statusLabel);
                    botLogService.broadcastStatus(Map.of(
                            "running", true,
                            "paused", stateHolder.isBotPaused(),
                            "stopping", false,
                            "status", statusLabel));

                    PlatformCrawlerService.CrawlSliceResult result = crawlerService.crawlPlatformQuerySlice(
                            platform, platformPages.get(platform), context, query, activePageNum, remaining);

                    totalListingsSeen += result.listingsFound();
                    totalUnseenProcessed += result.unseenProcessed();

                    if (result.safetyLimitReached()) {
                        safetyCapReached = true;
                        return new RunSummary(false, true, maxPerQueryReached,
                                totalListingsSeen, totalUnseenProcessed, blockedPlatforms);
                    }
                    if (result.blockedByHumanGate()) {
                        blockedPlatforms.add(platform);
                        botLogService.warn("BOT", "Paused " + platform + " for remainder of cycle due to login/verification gate; continuing next portal.");
                        break;
                    }

                    processedForKey += result.unseenProcessed();
                    if (processedForKey >= maxJobs && maxJobs != Integer.MAX_VALUE) {
                        maxPerQueryReached = true;
                        break;
                    }
                    if (result.listingsFound() == 0 || result.endOfResults()) {
                        break;
                    }
                    if (result.unseenProcessed() == 0) {
                        consecutiveZeroNewPages++;
                        if (consecutiveZeroNewPages >= 2) {
                            botLogService.info(platform.toUpperCase(),
                                    "No new listings found across consecutive pages for '" + query + "' — moving on.");
                            break;
                        }
                    } else {
                        consecutiveZeroNewPages = 0;
                    }
                    if (result.pageExhausted()) {
                        activePageNum++;
                    }
                }
            }
        }
        drainApprovedJobsOnOwnerThread(context);
        return new RunSummary(false, safetyCapReached, maxPerQueryReached,
                totalListingsSeen, totalUnseenProcessed, blockedPlatforms);
    }

    static StopOutcome resolveStopOutcome(
            SearchSettings settings,
            Map<String, Page> platformPages,
            RunSummary summary,
            long appliedDelta) {
        if (summary.noQueries()) {
            return new StopOutcome("no_queries",
                    "Stopped: no search queries are configured. Add target job titles in AI & Preferences.");
        }
        if (summary.safetyCapReached()) {
            return new StopOutcome("daily_cap",
                    "Paused automatically: daily application cap (" + settings.getDailyApplyCap()
                            + ") reached. Raise the cap or turn off Account Safety Mode in AI & Preferences.");
        }
        List<String> requestedPortals = settings.getTargetPlatforms() != null ? settings.getTargetPlatforms() : List.of();
        List<String> skippedAuthPortals = new ArrayList<>();
        for (String portal : requestedPortals) {
            if (!platformPages.containsKey(portal) || summary.blockedPlatforms().contains(portal)) {
                skippedAuthPortals.add(portal);
            }
        }
        String authNote = skippedAuthPortals.isEmpty()
                ? ""
                : " Sign-in/verification needed on: " + String.join(", ", skippedAuthPortals) + ".";

        if (summary.totalUnseenProcessed() == 0) {
            if (summary.totalListingsSeen() == 0) {
                if (!requestedPortals.isEmpty() && skippedAuthPortals.size() >= requestedPortals.size()) {
                    return new StopOutcome("auth_required",
                            "Stopped: all selected portals (" + String.join(", ", skippedAuthPortals)
                                    + ") require sign-in or human verification in Edge, and Web Search returned no new listings.");
                }
                return new StopOutcome("no_jobs",
                        "Stopped: no matching job listings were found across the active search queries." + authNote);
            }
            return new StopOutcome("no_jobs",
                    "Stopped: checked " + summary.totalListingsSeen()
                            + " listings, all were already seen or processed earlier." + authNote);
        }

        String limitNote = summary.maxPerQueryReached()
                ? " Reached Max Jobs / Query (" + settings.getMaxJobsPerQuery() + ") limit."
                : "";
        return new StopOutcome("completed",
                "Search finished: evaluated " + summary.totalUnseenProcessed()
                        + " new job(s) across " + summary.totalListingsSeen() + " scanned listings ("
                        + appliedDelta + " applied)." + limitNote + authNote);
    }

    private void drainApprovedJobsOnOwnerThread(BrowserContext context) {
        JobApplication queued;
        Set<String> sessionKeys = new HashSet<>();
        while (stateHolder.isBotRunning() && (queued = approvedJobQueue.poll()) != null) {
            String key = queued.getId() + "::" + JobApplicationService.normalizeJobSignature(queued.getCompany(), queued.getTitle());
            if (!sessionKeys.add(key)) {
                botLogService.info("APPLY", "Skipped duplicate queued approval: " + queued.getTitle() + " at " + queued.getCompany());
                continue;
            }
            Page page = context.newPage();
            try {
                processSingleApply(context, page, queued);
            } catch (Exception e) {
                botLogService.warn("APPLY", "Queued approved job apply error: " + e.getMessage());
            } finally {
                page.close();
            }
        }
    }

    public List<Long> applySelectedJobsAsync(List<JobApplication> selectedJobs) {
        if (selectedJobs == null || selectedJobs.isEmpty()) {
            return List.of();
        }
        List<Long> queuedIds = new ArrayList<>();
        for (JobApplication job : selectedJobs) {
            if (job == null || "Applied".equalsIgnoreCase(job.getStatus())) {
                continue;
            }
            if (job.getId() != null) {
                jobApplicationService.updateStatus(
                        job.getId(), "Applying", "Queued by user — trying all automated apply methods");
                queuedIds.add(job.getId());
            }
            applySingleApprovedJobAsync(job);
        }
        return queuedIds;
    }

    public void applySingleApprovedJobAsync(JobApplication job) {
        String sig = JobApplicationService.normalizeJobSignature(job.getCompany(), job.getTitle());
        boolean alreadyQueued = approvedJobQueue.stream().anyMatch(q ->
                Objects.equals(q.getId(), job.getId())
                        || (!sig.isBlank() && sig.equals(JobApplicationService.normalizeJobSignature(q.getCompany(), q.getTitle()))));
        if (alreadyQueued) {
            botLogService.info("APPLY", "Selected job '" + job.getTitle() + "' is already queued — preventing dual apply.");
            return;
        }

        if (stateHolder.isBotRunning() && stateHolder.getActiveBrowserContext() != null) {
            approvedJobQueue.offer(job);
            botLogService.info("APPLY", "Queued selected job '" + job.getTitle() + "' for active Playwright session.");
            return;
        }

        approvedJobQueue.offer(job);
        botLogService.info("APPLY", "Queued selected job '" + job.getTitle() + "' for sequential one-by-one apply.");
        if (!standaloneDrainScheduled.compareAndSet(false, true)) {
            return;
        }

        singleApplyExecutor.submit(() -> {
            try {
                if (approvedJobQueue.isEmpty()) {
                    return;
                }
                if (stateHolder.isBotRunning() && stateHolder.getActiveBrowserContext() != null) {
                    return;
                }
                try {
                    browserManager.acquireProfileLockInterruptibly();
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (approvedJobQueue.isEmpty() || (stateHolder.isBotRunning() && stateHolder.getActiveBrowserContext() != null)) {
                    return;
                }
                try (Playwright playwright = Playwright.create();
                     BrowserContext standalone = launchBrowserWithRetry(playwright)) {
                    Page page = standalone.pages().isEmpty() ? standalone.newPage() : standalone.pages().getFirst();
                    browserManager.enforceMaxTabs(standalone, 1, page);
                    try {
                        int processedCount = 0;
                        JobApplication nextJob;
                        while ((nextJob = approvedJobQueue.poll()) != null) {
                            page = browserManager.ensureLivePage(standalone, page);
                            browserManager.enforceMaxTabs(standalone, 1, page);
                            try {
                                processSingleApply(standalone, page, nextJob);
                            } finally {
                                browserManager.enforceMaxTabs(standalone, 1, page);
                            }
                            processedCount++;
                            if (!approvedJobQueue.isEmpty()) {
                                int waitSec = (processedCount % 5 == 0)
                                        ? java.util.concurrent.ThreadLocalRandom.current().nextInt(35, 55)
                                        : java.util.concurrent.ThreadLocalRandom.current().nextInt(5, 11);
                                botLogService.info("ANTI-BAN", "Waiting " + waitSec + "s before next selected job...");
                                PlaywrightBrowserManager.sleepSeconds(waitSec);
                            }
                        }
                    } finally {
                        browserManager.closeAllTabsCleanly(standalone);
                    }
                } catch (Exception e) {
                    String errMsg = "Automated apply could not launch browser session (" + e.getMessage() + ") — queued for human intervention.";
                    botLogService.error("APPLY", errMsg);
                    JobApplication remaining;
                    while ((remaining = approvedJobQueue.poll()) != null) {
                        escalateSelectedJobToHumanIntervention(remaining, errMsg);
                    }
                }
            } finally {
                browserManager.releaseProfileLock();
                standaloneDrainScheduled.set(false);
                if (!approvedJobQueue.isEmpty() && !stateHolder.isBotRunning()) {
                    JobApplication retryPeek = approvedJobQueue.poll();
                    if (retryPeek != null) {
                        applySingleApprovedJobAsync(retryPeek);
                    }
                }
            }
        });
    }

    private void processSingleApply(BrowserContext context, Page page, JobApplication job) {
        botLogService.info("APPLY", "APPLYING SELECTED JOB: " + job.getTitle() + " at " + job.getCompany());
        String targetUrl = JobApplicationService.canonicalizeUrl(job.getUrl());
        if (targetUrl.isBlank()) {
            targetUrl = job.getUrl();
        }
        String extractedCareerUrl = extractCareerPageUrl(job.getDetail());

        try {
            page = browserManager.ensureLivePage(context, page);
            browserManager.gotoWithRetry(page, targetUrl, 2);
            PlaywrightBrowserManager.sleepSeconds(3);

            String platform = job.getPlatform();
            boolean authReady = true;
            if ("Naukri".equalsIgnoreCase(platform) && PlaywrightBrowserManager.isPlatformSignedOut(page, "Naukri")) {
                authReady = browserManager.verifyNaukriAuth(page);
            } else if ("Indeed".equalsIgnoreCase(platform) && PlaywrightBrowserManager.isPlatformSignedOut(page, "Indeed")) {
                authReady = browserManager.verifyIndeedAuth(page);
            } else if ("LinkedIn".equalsIgnoreCase(platform) && PlaywrightBrowserManager.isPlatformSignedOut(page, "LinkedIn")) {
                authReady = browserManager.verifyLinkedInAuth(page);
            }

            if (!authReady || PlaywrightBrowserManager.isHumanGatePresent(page)) {
                // Before escalating, if a direct external Career Page URL was extracted earlier, try applying there directly
                if (!extractedCareerUrl.isBlank() && !extractedCareerUrl.equals(targetUrl)) {
                    botLogService.info("APPLY", "Portal requires login — trying extracted external Career Page URL: " + extractedCareerUrl);
                    AiJobEvaluatorService.JobEvaluationResult eval = new AiJobEvaluatorService.JobEvaluationResult(
                            job.getMatchScore() != null ? job.getMatchScore() : 75, true,
                            job.getAiReason() != null ? job.getAiReason() : "Selected for apply", true, "{}");
                    boolean careerApplied = crawlerService.attemptExternalUrlFallback(
                            platform, job.getTitle(), job.getCompany(), targetUrl, extractedCareerUrl,
                            eval, page, context, job.getScreenshotPath());
                    if (careerApplied) {
                        if (job.getId() != null) {
                            jobApplicationService.updateStatus(job.getId(), "Applied", "Submitted cleanly via external career page fallback");
                        }
                        return;
                    }
                }
                String msg = "Manual sign-in or verification required before applying on " + platform + ".";
                botLogService.warn("APPLY", "Escalating selected job '" + job.getTitle() + "' for human intervention: " + msg);
                escalateSelectedJobToHumanIntervention(job, msg);
                return;
            }

            AiJobEvaluatorService.JobEvaluationResult eval = new AiJobEvaluatorService.JobEvaluationResult(
                    job.getMatchScore() != null ? job.getMatchScore() : 75,
                    true,
                    job.getAiReason() != null && !job.getAiReason().isBlank() ? job.getAiReason() : "Selected by user",
                    true,
                    "{}");

            boolean applied = crawlerService.applyOnLoadedJobPage(
                    platform,
                    job.getTitle(),
                    job.getCompany(),
                    targetUrl,
                    eval,
                    page,
                    context,
                    job.getScreenshotPath(),
                    "");

            if (!applied && !extractedCareerUrl.isBlank()
                    && !extractedCareerUrl.equals(targetUrl)
                    && !extractedCareerUrl.equals(page.url())
                    && !isAlreadyAppliedInDb(job.getId())) {
                botLogService.info("APPLY", "Primary path incomplete — trying extracted Career Page fallback (" + extractedCareerUrl + ")...");
                page = browserManager.ensureLivePage(context, page);
                applied = crawlerService.attemptExternalUrlFallback(
                        platform,
                        job.getTitle(),
                        job.getCompany(),
                        targetUrl,
                        extractedCareerUrl,
                        eval,
                        page,
                        context,
                        job.getScreenshotPath());
            }

            if (applied) {
                if (job.getId() != null) {
                    jobApplicationService.updateStatus(job.getId(), "Applied", "Submitted cleanly from selected apply queue");
                }
                return;
            }

            if (!isAlreadyAppliedInDb(job.getId())) {
                String fallbackMsg = "All automated apply paths (portal & career site) could not complete submission — human intervention required.";
                escalateSelectedJobToHumanIntervention(job, fallbackMsg);
            }
        } catch (Exception e) {
            String errMsg = "Automated apply attempt failed (" + e.getMessage() + ") — queued for human intervention.";
            botLogService.warn("APPLY", errMsg);
            escalateSelectedJobToHumanIntervention(job, errMsg);
        }
    }

    private boolean isAlreadyAppliedInDb(Long jobId) {
        if (jobId == null || jobApplicationRepository == null) {
            return false;
        }
        return jobApplicationRepository.findById(jobId)
                .map(j -> "Applied".equalsIgnoreCase(j.getStatus()))
                .orElse(false);
    }

    private void escalateSelectedJobToHumanIntervention(JobApplication job, String reason) {
        String existingDetail = "";
        if (job.getId() != null && jobApplicationRepository != null) {
            Optional<JobApplication> fresh = jobApplicationRepository.findById(job.getId());
            if (fresh.isPresent()) {
                if ("Approval Needed".equalsIgnoreCase(fresh.get().getStatus())
                        && fresh.get().getDetail() != null && !fresh.get().getDetail().isBlank()) {
                    // Keep specific form/login doubt message if already captured by FormAutofiller/Crawler
                    botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", job.getPlatform(), job.getTitle(), job.getCompany(), job.getMatchScore(), fresh.get().getDetail(), job.getUrl());
                    return;
                }
                existingDetail = fresh.get().getDetail() != null ? fresh.get().getDetail() : "";
            }
        }
        String career = extractCareerPageUrl(existingDetail.isBlank() ? job.getDetail() : existingDetail);
        String finalDetail = !career.isBlank()
                ? reason + " | Career Page: " + career
                : reason;
        if (job.getId() != null) {
            jobApplicationService.updateStatus(job.getId(), "Approval Needed", finalDetail);
        } else {
            jobApplicationService.saveOrUpdate(
                    job.getUrl(), job.getTitle(), job.getCompany(), job.getPlatform(),
                    "Approval Needed", finalDetail, job.getMatchScore(), job.getAiReason(),
                    "manual_intervention", job.getScreenshotPath());
        }
        botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", job.getPlatform(), job.getTitle(), job.getCompany(), job.getMatchScore(), finalDetail, job.getUrl());
    }

    private static String extractCareerPageUrl(String detail) {
        if (detail == null || detail.isBlank()) {
            return "";
        }
        Matcher m = CAREER_URL_PATTERN.matcher(detail);
        return m.find() ? m.group(1).trim() : "";
    }
}
