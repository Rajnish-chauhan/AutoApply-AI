package com.jobpilot.automation;

import com.jobpilot.domain.postgres.entity.JobApplication;
import com.jobpilot.domain.postgres.entity.SearchSettings;
import com.jobpilot.service.BotLogService;
import com.jobpilot.service.ConfigurationService;
import com.jobpilot.service.JobApplicationService;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Orchestrates the autonomous multi-platform job search & auto-apply bot
 * using Java 25 Virtual Threads for concurrent Indeed, Naukri, LinkedIn, and Web Scanner loops.
 */
@Service
public class BotOrchestratorService {

    private final BotStateHolder stateHolder;
    private final ConfigurationService configurationService;
    private final JobApplicationService jobApplicationService;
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
        this.stateHolder = stateHolder;
        this.configurationService = configurationService;
        this.jobApplicationService = jobApplicationService;
        this.browserManager = browserManager;
        this.crawlerService = crawlerService;
        this.autofillerService = autofillerService;
        this.botLogService = botLogService;
    }

    public boolean startBot() {
        if (!stateHolder.compareAndSetRunning(false, true)) {
            return false;
        }
        stateHolder.setBotPaused(false);
        stateHolder.setCurrentStatus("Initializing Browser");
        botLogService.broadcastStatus(Map.of("running", true, "paused", false, "status", "Initializing Browser"));

        Thread.ofVirtual().name("jobpilot-bot-main").start(this::runBotLoop);
        return true;
    }

    public boolean togglePause() {
        boolean next = !stateHolder.isBotPaused();
        stateHolder.setBotPaused(next);
        stateHolder.setCurrentStatus(next ? "Paused" : "Applying (Concurrently)");
        botLogService.info("BOT", next ? "Bot paused by user." : "Bot resumed by user.");
        botLogService.broadcastStatus(Map.of(
                "running", stateHolder.isBotRunning(),
                "paused", next,
                "status", stateHolder.getCurrentStatus()));
        return next;
    }

    public void stopBot() {
        stateHolder.setBotRunning(false);
        stateHolder.setBotPaused(false);
        stateHolder.setCurrentStatus("Stopping...");
        botLogService.info("BOT", "Stop command triggered.");
        botLogService.broadcastStatus(Map.of("running", false, "paused", false, "status", "Idle"));
    }

    private void runBotLoop() {
        botLogService.info("BOT", "Starting JobPilot-AI Autonomous Job Bot Loop...");
        jobApplicationService.warmUrlCache();

        try (Playwright playwright = Playwright.create();
             BrowserContext context = browserManager.launchPersistentContext(playwright, true)) {

            stateHolder.setActiveBrowserContext(context);
            SearchSettings settings = configurationService.getOrCreateSettings();
            List<String> targetPlatforms = settings.getTargetPlatforms();
            Map<String, Page> platformPages = new LinkedHashMap<>();

            if (targetPlatforms.contains("Indeed")) {
                stateHolder.setCurrentStatus("Indeed Auth Check");
                Page p = context.pages().isEmpty() ? context.newPage() : context.pages().getFirst();
                browserManager.verifyIndeedAuth(p);
                if (stateHolder.isBotRunning()) platformPages.put("Indeed", p);
            }

            if (targetPlatforms.contains("Naukri")) {
                stateHolder.setCurrentStatus("Naukri Auth Check");
                Page p = platformPages.isEmpty() && !context.pages().isEmpty() ? context.pages().getFirst() : context.newPage();
                browserManager.verifyNaukriAuth(p);
                if (stateHolder.isBotRunning()) platformPages.put("Naukri", p);
            }

            if (targetPlatforms.contains("LinkedIn")) {
                stateHolder.setCurrentStatus("LinkedIn Auth Check");
                Page p = platformPages.isEmpty() && !context.pages().isEmpty() ? context.pages().getFirst() : context.newPage();
                browserManager.verifyLinkedInAuth(p);
                if (stateHolder.isBotRunning()) platformPages.put("LinkedIn", p);
            }

            if (stateHolder.isBotRunning()) {
                stateHolder.setCurrentStatus("Applying (Concurrently)");
                botLogService.broadcastStatus(Map.of("running", true, "paused", false, "status", "Applying (Concurrently)"));

                try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                    List<CompletableFuture<Void>> futures = new ArrayList<>();
                    if (platformPages.containsKey("Indeed")) {
                        futures.add(CompletableFuture.runAsync(() -> crawlerService.runIndeedLoop(platformPages.get("Indeed"), context), executor));
                    }
                    if (platformPages.containsKey("Naukri")) {
                        futures.add(CompletableFuture.runAsync(() -> crawlerService.runNaukriLoop(platformPages.get("Naukri"), context), executor));
                    }
                    if (platformPages.containsKey("LinkedIn")) {
                        futures.add(CompletableFuture.runAsync(() -> crawlerService.runLinkedInLoop(platformPages.get("LinkedIn"), context), executor));
                    }
                    futures.add(CompletableFuture.runAsync(() -> crawlerService.runInternetScannerLoop(context), executor));
                    CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                }
            }
        } catch (Exception e) {
            botLogService.error("BOT", "Fatal error in browser loop: " + e.getMessage());
        } finally {
            stateHolder.setActiveBrowserContext(null);
            stateHolder.setBotRunning(false);
            stateHolder.setBotPaused(false);
            stateHolder.setCurrentStatus("Idle");
            botLogService.info("BOT", "Job Bot Stopped.");
            botLogService.broadcastStatus(Map.of("running", false, "paused", false, "status", "Idle"));
        }
    }

    public void applySingleApprovedJobAsync(JobApplication job) {
        Thread.ofVirtual().name("jobpilot-single-apply").start(() -> {
            BrowserContext active = stateHolder.getActiveBrowserContext();
            if (active != null) {
                try {
                    Page page = active.newPage();
                    try {
                        processSingleApply(page, job);
                    } finally {
                        page.close();
                    }
                    return;
                } catch (Exception e) {
                    botLogService.warn("APPLY", "Active context apply error: " + e.getMessage());
                }
            }

            try (Playwright playwright = Playwright.create();
                 BrowserContext standalone = browserManager.launchPersistentContext(playwright, false)) {
                Page page = standalone.pages().isEmpty() ? standalone.newPage() : standalone.pages().getFirst();
                processSingleApply(page, job);
            } catch (Exception e) {
                botLogService.error("APPLY", "Error in persistent single job apply: " + e.getMessage());
            }
        });
    }

    private void processSingleApply(Page page, JobApplication job) {
        botLogService.info("APPLY", "APPLYING APPROVED JOB: " + job.getTitle() + " at " + job.getCompany());
        browserManager.gotoWithRetry(page, job.getUrl(), 2);
        PlaywrightBrowserManager.sleepSeconds(3);

        String platform = job.getPlatform();
        if ("Naukri".equalsIgnoreCase(platform)) {
            if (page.locator("a#login_Layer").count() > 0 || page.url().contains("nlogin/login")) {
                browserManager.verifyNaukriAuth(page);
            }
        } else if ("Indeed".equalsIgnoreCase(platform)) {
            if (page.locator("a:has-text('Sign in')").count() > 0 || page.url().contains("secure.indeed.com")) {
                browserManager.verifyIndeedAuth(page);
            }
        } else if ("LinkedIn".equalsIgnoreCase(platform)) {
            if (!page.url().contains("feed") && page.locator("#username, #session_key").count() > 0) {
                browserManager.verifyLinkedInAuth(page);
            }
        }

        Locator applyBtn = page.locator(
                "button:has-text('Apply now'), button:has-text('Apply with Indeed'), button:has-text('Apply'), " +
                        "button#apply-button, button.jobs-apply-button:has-text('Easy Apply')");
        if (applyBtn.count() > 0) {
            applyBtn.first().click();
            PlaywrightBrowserManager.sleepSeconds(3);
            autofillerService.autoFillForm(page, job.getTitle(), job.getCompany(), job.getUrl(), platform);
            jobApplicationService.updateStatus(job.getId(), "Applied", "Manual Approval Apply");
        } else {
            botLogService.warn("APPLY", "Apply button not found on page. Waiting 30s for manual apply...");
            PlaywrightBrowserManager.sleepSeconds(30);
            jobApplicationService.updateStatus(job.getId(), "Manual Approval Apply", "Opened tab for manual approval apply");
        }
    }
}
