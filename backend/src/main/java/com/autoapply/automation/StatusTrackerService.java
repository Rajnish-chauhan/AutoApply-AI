package com.autoapply.automation;

import com.autoapply.service.BotLogService;
import com.autoapply.service.JobApplicationService;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.springframework.stereotype.Service;

/**
 * Background portal status tracker syncing Interviewing, Not Selected, and Offer Received
 * updates back into PostgreSQL JobApplication records.
 */
@Service
public class StatusTrackerService {

    private final BotStateHolder stateHolder;
    private final PlaywrightBrowserManager browserManager;
    private final JobApplicationService jobApplicationService;
    private final BotLogService botLogService;

    public StatusTrackerService(
            BotStateHolder stateHolder,
            PlaywrightBrowserManager browserManager,
            JobApplicationService jobApplicationService,
            BotLogService botLogService) {
        this.stateHolder = stateHolder;
        this.browserManager = browserManager;
        this.jobApplicationService = jobApplicationService;
        this.botLogService = botLogService;
    }

    public boolean triggerStatusScanAsync() {
        if (!stateHolder.tryStartTracker()) {
            botLogService.info("TRACKER", "TRACKER: Already running.");
            return false;
        }

        Thread.ofVirtual().name("autoapply-status-tracker").start(() -> {
            try {
                botLogService.info("TRACKER", "TRACKER: Fetching live status updates from platforms...");
                if (jobApplicationService.getAllHistory().isEmpty()) {
                    botLogService.info("TRACKER", "TRACKER: No jobs in database to track status.");
                    return;
                }

                if (!browserManager.tryAcquireProfileLock()) {
                    botLogService.info("TRACKER", "TRACKER: Skipped scan while active Edge search/apply session holds the browser profile.");
                    return;
                }
                try (Playwright playwright = Playwright.create();
                     BrowserContext context = browserManager.launchPersistentContext(playwright, false)) {

                    Page page = context.newPage();
                    botLogService.info("TRACKER", "TRACKER: Scanning Indeed applied jobs portal...");
                    browserManager.gotoWithRetry(page, "https://in.indeed.com/myjobs/applied", 1);
                    PlaywrightBrowserManager.sleepSeconds(4);

                    Locator cards = page.locator("[data-gnav-element-name='myjobs_applied_job'], .css-1q2s2g4, .css-kyg84b");
                    int cardCount = cards.count();
                    botLogService.info("TRACKER", "TRACKER: Found " + cardCount + " applied jobs on Indeed portal.");

                    for (int i = 0; i < cardCount; i++) {
                        try {
                            Locator card = cards.nth(i);
                            String textLower = card.innerText().toLowerCase();

                            String statusUpdate = null;
                            if (textLower.contains("interview") || textLower.contains("shortlist")) {
                                statusUpdate = "Interviewing";
                            } else if (textLower.contains("not selected") || textLower.contains("rejected") || textLower.contains("declined")) {
                                statusUpdate = "Not Selected";
                            } else if (textLower.contains("offer")) {
                                statusUpdate = "Offer Received";
                            }

                            if (statusUpdate != null) {
                                Locator links = card.locator("a");
                                if (links.count() > 0) {
                                    String href = links.first().getAttribute("href");
                                    if (href != null && !href.isBlank()) {
                                        String fullUrl = href.startsWith("/") ? "https://in.indeed.com" + href : href;
                                        jobApplicationService.updateStatusByUrl(
                                                fullUrl, "Applied", statusUpdate, "Updated via Indeed portal sync");
                                    }
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    botLogService.info("TRACKER", "TRACKER: Tracking update complete! Database is synced.");
                }
            } catch (Exception e) {
                botLogService.error("TRACKER", "Status tracker failed: " + e.getMessage());
            } finally {
                browserManager.releaseProfileLock();
                stateHolder.finishTracker();
            }
        });
        return true;
    }
}
