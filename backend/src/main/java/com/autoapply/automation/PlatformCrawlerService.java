package com.autoapply.automation;

import com.autoapply.ai.AiJobEvaluatorService;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.*;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Multi-platform crawler & evaluator for Indeed, Naukri, LinkedIn, and Web Search.
 */
@Service
public class PlatformCrawlerService {

    private final BotStateHolder stateHolder;
    private final ConfigurationService configurationService;
    private final LocationHierarchyService locationService;
    private final PlaywrightBrowserManager browserManager;
    private final ContactExtractorService contactExtractorService;
    private final AiJobEvaluatorService aiJobEvaluatorService;
    private final FormAutofillerService formAutofillerService;
    private final JobApplicationService jobApplicationService;
    private final JobScraperService jobScraperService;
    private final JobSearchFilterService jobSearchFilterService;
    private final BotLogService botLogService;
    private final Path screenshotsDir;
    private final java.util.concurrent.atomic.AtomicInteger sessionApplyStreak = new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.Map<String, java.util.Set<String>> seenPaginationCardsByQuery = new java.util.concurrent.ConcurrentHashMap<>();

    public PlatformCrawlerService(
            BotStateHolder stateHolder,
            ConfigurationService configurationService,
            LocationHierarchyService locationService,
            PlaywrightBrowserManager browserManager,
            ContactExtractorService contactExtractorService,
            AiJobEvaluatorService aiJobEvaluatorService,
            FormAutofillerService formAutofillerService,
            JobApplicationService jobApplicationService,
            JobScraperService jobScraperService,
            JobSearchFilterService jobSearchFilterService,
            BotLogService botLogService,
            @Value("${autoapply.storage.screenshots-dir:./screenshots}") String screenshotsDir) {
        this.stateHolder = stateHolder;
        this.configurationService = configurationService;
        this.locationService = locationService;
        this.browserManager = browserManager;
        this.contactExtractorService = contactExtractorService;
        this.aiJobEvaluatorService = aiJobEvaluatorService;
        this.formAutofillerService = formAutofillerService;
        this.jobApplicationService = jobApplicationService;
        this.jobScraperService = jobScraperService;
        this.jobSearchFilterService = jobSearchFilterService != null ? jobSearchFilterService : new JobSearchFilterService();
        this.botLogService = botLogService;
        this.screenshotsDir = Paths.get(screenshotsDir).toAbsolutePath().normalize();
    }

    public record CrawlSliceResult(
            int listingsFound,
            int unseenProcessed,
            boolean blockedByHumanGate,
            boolean safetyLimitReached,
            boolean pageExhausted,
            boolean endOfResults) {
        public CrawlSliceResult(
                int listingsFound,
                int unseenProcessed,
                boolean blockedByHumanGate,
                boolean safetyLimitReached) {
            this(listingsFound, unseenProcessed, blockedByHumanGate, safetyLimitReached, true, false);
        }

        public CrawlSliceResult(
                int listingsFound,
                int unseenProcessed,
                boolean blockedByHumanGate,
                boolean safetyLimitReached,
                boolean pageExhausted) {
            this(listingsFound, unseenProcessed, blockedByHumanGate, safetyLimitReached, pageExhausted, false);
        }

        public static CrawlSliceResult empty() {
            return new CrawlSliceResult(0, 0, false, false, true, true);
        }
    }

    public void checkPause() {
        while (stateHolder.isBotPaused() && stateHolder.isBotRunning()) {
            try {
                Thread.sleep(250L);
            } catch (InterruptedException e) {
                Thread.interrupted();
                if (!stateHolder.isBotRunning()) {
                    return;
                }
            }
        }
    }

    public boolean checkSafetyLimit() {
        SearchSettings settings = configurationService.getOrCreateSettings();
        if (settings.isSafeMode()) {
            long appliedToday = jobApplicationService.getAppliedTodayCount();
            if (appliedToday >= settings.getDailyApplyCap()) {
                botLogService.warn("SAFETY", "Safety limit reached: daily cap (" + appliedToday + "/" + settings.getDailyApplyCap() + "). Pausing automation.");
                stateHolder.setBotPaused(true);
                return true;
            }
        }
        return false;
    }

    public void humanDelay() {
        if (!stateHolder.isBotRunning()) {
            return;
        }
        SearchSettings settings = configurationService.getOrCreateSettings();
        int minD = Math.max(1, settings.getMinDelaySeconds());
        int maxD = Math.max(minD, settings.getMaxDelaySeconds());
        int delay = ThreadLocalRandom.current().nextInt(minD, maxD + 1);
        int streak = sessionApplyStreak.incrementAndGet();
        if (streak > 0 && streak % 5 == 0) {
            int breakSec = Math.max(delay, ThreadLocalRandom.current().nextInt(45, 76));
            botLogService.info("ANTI-BAN", "Human cooldown pause (" + breakSec + "s after " + streak + " applications) to prevent portal rate-limit/ban...");
            browserManager.sleepWhileRunning(breakSec);
            return;
        }
        botLogService.info("DELAY", "Human emulation delay: waiting " + delay + "s...");
        browserManager.sleepWhileRunning(delay);
    }

    private void shortYield() {
        if (!stateHolder.isBotRunning()) {
            return;
        }
        SearchSettings settings = configurationService.getOrCreateSettings();
        int minYield = Math.min(2, Math.max(1, settings.getMinDelaySeconds()));
        int maxYield = Math.max(minYield, Math.min(4, Math.max(2, settings.getMaxDelaySeconds())));
        int delay = ThreadLocalRandom.current().nextInt(minYield, maxYield + 1);
        browserManager.sleepWhileRunning(delay);
    }

    public boolean processJobEvaluation(
            String title,
            String company,
            String href,
            String descText,
            String platform,
            Page descPage,
            BrowserContext context) {
        return processJobEvaluation("", title, company, "", href, descText, platform, descPage, context);
    }

    public boolean processJobEvaluation(
            String activeQuery,
            String title,
            String company,
            String jobLocation,
            String href,
            String descText,
            String platform,
            Page descPage,
            BrowserContext context) {

        if (checkSafetyLimit()) {
            return false;
        }

        SearchSettings settings = configurationService.getOrCreateSettings();
        JobSearchFilterService.FilterDecision filterDecision = jobSearchFilterService.evaluateFullListing(
                platform, activeQuery, title, jobLocation, descText, settings);
        if (!filterDecision.allowed()) {
            botLogService.info("FILTER", platform + " skipped by Job Search Filter: " + title + " — " + filterDecision.reason());
            jobApplicationService.saveOrUpdate(
                    href, title, company, platform,
                    "Skipped", filterDecision.reason(),
                    0, filterDecision.reason(), null, null
            );
            return false;
        }

        ContactExtractorService.ExtractedContacts contacts = contactExtractorService.extract(descText);
        if (!contacts.emails().isEmpty() || !contacts.phones().isEmpty() || !contacts.hrNames().isEmpty()) {
            contactExtractorService.extractAndSave(company, title, platform, href, descText);
        }

        AiJobEvaluatorService.JobEvaluationResult eval = aiJobEvaluatorService.evaluateJob(title, descText);
        if (!stateHolder.isBotRunning()) {
            return false;
        }
        jobApplicationService.recordEvaluationToday(eval.isMatch());
        jobApplicationService.archiveScrapedJobToMongo(
                href, platform, title, company, jobLocation != null ? jobLocation : "", descText, contacts, eval.rawJson());

        if (eval.isMatch()) {
            String screenshotPath = captureScreenshot(descPage, platform);
            String fallbackEmail = contacts.emails().isEmpty() ? "" : contacts.emails().getFirst();
            return applyOnLoadedJobPage(platform, title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        } else {
            botLogService.info("EVAL", platform + " skipped (" + eval.score() + "%): " + eval.reason());
            jobApplicationService.saveOrUpdate(
                    href, title, company, platform,
                    "Skipped", eval.reason(),
                    eval.score(), eval.reason(), null, null
            );
            return false;
        }
    }

    boolean applyOnLoadedJobPage(
            String platform,
            String title,
            String company,
            String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage,
            BrowserContext context,
            String screenshotPath,
            String fallbackEmail) {
        if ("Indeed".equalsIgnoreCase(platform)) {
            return handleIndeedApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        } else if ("Naukri".equalsIgnoreCase(platform)) {
            return handleNaukriApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        } else if ("LinkedIn".equalsIgnoreCase(platform)) {
            return handleLinkedInApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        } else {
            return handleWebSearchApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        }
    }

    private boolean handleIndeedApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, BrowserContext context, String screenshotPath, String fallbackEmail) {

        try {
            descPage.waitForSelector(
                    "#indeedApplyButton, [data-testid='indeedApplyButton'], a:has-text('Apply on company site'), button:has-text('Apply on company site')",
                    new Page.WaitForSelectorOptions().setTimeout(1500));
        } catch (Exception ignored) {
        }

        Locator applyBtn = descPage.locator(
                "button#indeedApplyButton, #indeedApplyButton, [data-testid='indeedApplyButton'], " +
                        "[data-testid='indeed-apply-button'], button:has-text('Apply now'), " +
                        "button:has-text('Apply with Indeed'), a:has-text('Apply now')[href*='applystart']");
        Locator externalApply = descPage.locator(
                "a:has-text('Apply on company site'), button:has-text('Apply on company site'), " +
                        "a[aria-label*='Apply on company site'], button[aria-label*='Apply on company site'], " +
                        "a:has-text('Apply on company website'), button:has-text('Apply on company website'), " +
                        "a:has-text('Apply now'):not([href*='applystart']), a:has-text('Apply'):not([href*='login']):not([href*='signin'])");

        if (applyBtn.count() > 0) {
            botLogService.info("INDEED", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Initiating Easy Apply...");
            if (executePortalApplyFlow("Indeed", "indeed.com", applyBtn.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail)) {
                return true;
            }
        }
        if (externalApply.count() > 0) {
            String careerUrl = externalApply.first().getAttribute("href");
            String targetUrl = (careerUrl != null && !careerUrl.isBlank()) ? careerUrl : href;
            botLogService.info("INDEED", "MATCH FOUND (" + eval.score() + "%): Trying external career page for " + title + " at " + company + "...");
            return navigateAndAttemptExternalApply("Indeed", title, company, href, targetUrl, eval, descPage, context, screenshotPath, fallbackEmail);
        }
        if (applyBtn.count() == 0) {
            saveManualFallback("Indeed", title, company, href, eval, screenshotPath, fallbackEmail);
        }
        return false;
    }

    private boolean handleNaukriApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, BrowserContext context, String screenshotPath, String fallbackEmail) {

        try {
            descPage.waitForSelector(
                    "#apply-button, #company-site-button, .apply-button, button:has-text('Apply')",
                    new Page.WaitForSelectorOptions().setTimeout(2000));
        } catch (Exception ignored) {
        }

        Locator externalBtn = descPage.locator(
                "button#company-site-button:visible, a:visible:has-text('Apply on company site'), " +
                        "button:visible:has-text('Apply on company site'), a:visible:has-text('Apply on company website'), " +
                        "button:visible:has-text('Apply on company website')");
        if (externalBtn.count() > 0) {
            botLogService.info("NAUKRI", "MATCH FOUND (" + eval.score() + "%): Opening external company site for " + title + " at " + company + "...");
            if (executePortalApplyFlow("Naukri", "naukri.com", externalBtn.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail)) {
                return true;
            }
        }

        Locator applyBtn = descPage.locator("button#apply-button:visible, button:visible:has-text('Apply'), .apply-button:visible");
        if (applyBtn.count() > 0) {
            String btnText = "";
            try {
                btnText = applyBtn.first().innerText().trim().toLowerCase();
            } catch (Exception ignored) {
            }
            if (btnText.equals("applied")) {
                botLogService.info("NAUKRI", "Already applied on Naukri for '" + title + "' — marking as Applied.");
                jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Applied", "Already applied on Naukri", eval.score(), eval.reason(), null, screenshotPath);
                return false;
            }
            botLogService.info("NAUKRI", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Clicking Apply...");
            return executePortalApplyFlow("Naukri", "naukri.com", applyBtn.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        }
        if (externalBtn.count() == 0) {
            saveManualFallback("Naukri", title, company, href, eval, screenshotPath, fallbackEmail);
        }
        return false;
    }

    private boolean handleLinkedInApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, BrowserContext context, String screenshotPath, String fallbackEmail) {

        Locator easyApplyBtn = descPage.locator(
                "button.jobs-apply-button:visible:has-text('Easy Apply'), " +
                        "button[data-live-test-job-apply-button]:visible:has-text('Easy Apply'), " +
                        "button[aria-label*='Easy Apply']:visible, " +
                        "button:visible:has-text('Easy Apply'), " +
                        "a[aria-label*='Easy Apply']:visible");
        Locator applyBtn = descPage.locator(
                "div.jobs-apply-button--top-card a:visible, div.jobs-apply-button--top-card button:visible, " +
                        "div.jobs-s-apply a:visible, div.jobs-s-apply button:visible, " +
                        "a.jobs-apply-button:visible, button.jobs-apply-button:visible, " +
                        "a[data-live-test-job-apply-button]:visible, button[data-live-test-job-apply-button]:visible, " +
                        "a[aria-label*='Apply']:visible, button[aria-label*='Apply']:visible, " +
                        "main button:visible:has-text('Apply'), main a:visible:has-text('Apply')");

        if (easyApplyBtn.count() > 0) {
            botLogService.info("LINKEDIN", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Clicking Easy Apply...");
            if (executePortalApplyFlow("LinkedIn", "linkedin.com", easyApplyBtn.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail)) {
                return true;
            }
            // If Easy Apply failed cleanly and an alternate non-Easy-Apply external button/link also exists, try it as backup
            if (!descPage.isClosed()) {
                Locator altExternal = descPage.locator("a.jobs-apply-button:visible:not(:has-text('Easy Apply')), div.jobs-apply-button--top-card a:visible");
                if (altExternal.count() > 0) {
                    botLogService.info("LINKEDIN", "Easy Apply fallback — trying external Apply link for " + title + " at " + company + "...");
                    return executePortalApplyFlow("LinkedIn", "linkedin.com", altExternal.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
                }
            }
            return false;
        } else if (applyBtn.count() > 0) {
            botLogService.info("LINKEDIN", "MATCH FOUND (" + eval.score() + "%): Opening external Apply link for " + title + " at " + company + "...");
            return executePortalApplyFlow("LinkedIn", "linkedin.com", applyBtn.first(), title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
        }
        try {
            if (descPage.locator(".artdeco-inline-feedback:has-text('Applied'), span:visible:text-matches('^Applied(?:\\s|$)'), div.jobs-s-apply:has-text('Applied')").count() > 0) {
                botLogService.info("LINKEDIN", "Already applied on LinkedIn for '" + title + "' — marking as Applied.");
                jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Applied", "Already applied on LinkedIn", eval.score(), eval.reason(), null, screenshotPath);
                return false;
            }
        } catch (Exception ignored) {
        }
        saveManualFallback("LinkedIn", title, company, href, eval, screenshotPath, fallbackEmail);
        return false;
    }

    private boolean executePortalApplyFlow(
            String platform,
            String portalHostToken,
            Locator triggerButton,
            String title,
            String company,
            String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage,
            BrowserContext context,
            String screenshotPath,
            String fallbackEmail) {

        Page targetPage = descPage;
        Page openedPopup = null;
        try {
            if (!triggerButton.isEnabled()) {
                botLogService.info(platform.toUpperCase(), "Apply button is disabled or already applied for '" + title + "' — skipping.");
                jobApplicationService.saveOrUpdate(href, title, company, platform, "Skipped", "Apply control unavailable or closed", eval.score(), eval.reason(), null, screenshotPath);
                return false;
            }
            triggerButton.scrollIntoViewIfNeeded();
            try {
                openedPopup = context.waitForPage(
                        new BrowserContext.WaitForPageOptions().setTimeout(4500),
                        triggerButton::click
                );
                targetPage = openedPopup;
                browserManager.sleepPauseAware(2);
            } catch (Exception noPopupException) {
                if ("LinkedIn".equalsIgnoreCase(platform)) {
                    try {
                        descPage.waitForSelector(
                                "div.jobs-easy-apply-modal, div[data-test-modal-id='easy-apply-modal'], div[role='dialog'], main form, main input:visible, main select:visible, " +
                                        "button[aria-label='Continue to next step']:visible, button:visible:has-text('Next'), button:visible:has-text('Submit application')",
                                new Page.WaitForSelectorOptions().setTimeout(4500));
                    } catch (Exception ignored) {
                    }
                } else if ("Naukri".equalsIgnoreCase(platform)) {
                    try {
                        descPage.waitForSelector(
                                "div.chatbot_Drawer:visible, div[class*='chatbot' i]:visible, " +
                                        "button#apply-button:has-text('Applied'), span:has-text('successfully applied'), " +
                                        "div[role='dialog']:visible, form input:visible",
                                new Page.WaitForSelectorOptions().setTimeout(4500));
                    } catch (Exception ignored) {
                    }
                }
                browserManager.sleepPauseAware(2);
            }

            String activeUrl = targetPage.url() != null ? targetPage.url() : href;
            if (!activeUrl.toLowerCase().contains(portalHostToken)) {
                botLogService.info(platform.toUpperCase(), "External career site opened (" + activeUrl + ") — checking direct application availability...");
                return attemptExternalCareerApply(platform, title, company, href, eval, targetPage, context, screenshotPath, fallbackEmail);
            }

            // Handle links whose direct external href was not followed as popup or same-tab navigation
            try {
                String btnHref = triggerButton.getAttribute("href");
                if (btnHref != null && btnHref.startsWith("http")
                        && !btnHref.toLowerCase().contains(portalHostToken)
                        && descPage.locator(
                                "div.jobs-easy-apply-modal, div[role='dialog'], button[aria-label='Submit application']:visible").count() == 0) {
                    botLogService.info(platform.toUpperCase(), "Following direct external Apply href (" + btnHref + ")...");
                    return navigateAndAttemptExternalApply(platform, title, company, href, btnHref, eval, descPage, context, screenshotPath, fallbackEmail);
                }
            } catch (Exception ignored) {
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(targetPage)
                    || PlaywrightBrowserManager.isPlatformSignedOut(targetPage, platform)
                    || PlaywrightBrowserManager.isAccountCreationOrLoginRequired(targetPage)) {
                String gateReason = platform + " requested account sign-in or human verification to apply — skipped without waiting.";
                botLogService.warn(platform.toUpperCase(), gateReason + " (" + title + ")");
                jobApplicationService.saveOrUpdate(href, title, company, platform, "Approval Needed", gateReason, eval.score(), eval.reason(), "manual_intervention", screenshotPath);
                botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), gateReason, href);
                return false;
            }

            FormAutofillerService.AutofillOutcome outcome =
                    formAutofillerService.autoFillFormWithOutcome(targetPage, title, company, href, platform);
            return persistAutofillOutcome(platform, title, company, href, eval, outcome, screenshotPath);
        } catch (Exception e) {
            botLogService.warn(platform.toUpperCase(), "Apply click failed (" + e.getMessage() + ") — moving to next job.");
            saveManualFallback(platform, title, company, href, eval, screenshotPath, fallbackEmail);
            return false;
        } finally {
            if (openedPopup != null && !openedPopup.isClosed()) {
                try {
                    openedPopup.close();
                } catch (Exception ignored) {
                }
            }
            browserManager.enforceMaxTabs(context, 2, descPage);
        }
    }

    private boolean handleWebSearchApply(
            String title,
            String company,
            String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage,
            BrowserContext context,
            String screenshotPath,
            String fallbackEmail) {
        if (href == null || href.isBlank()) {
            saveManualFallback("Web Search", title, company, href, eval, screenshotPath, fallbackEmail);
            return false;
        }
        botLogService.info("WEBSCAN", "MATCH FOUND (" + eval.score() + "%): Checking career page for " + title + " at " + company + "...");
        return navigateAndAttemptExternalApply("Web Search", title, company, href, href, eval, descPage, context, screenshotPath, fallbackEmail);
    }

    private boolean navigateAndAttemptExternalApply(
            String platform,
            String title,
            String company,
            String jobUrl,
            String careerUrl,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page workerPage,
            BrowserContext context,
            String screenshotPath,
            String fallbackEmail) {
        try {
            if (careerUrl != null && !careerUrl.isBlank()
                    && (workerPage.url() == null || !workerPage.url().equals(careerUrl))) {
                browserManager.gotoWithRetry(workerPage, careerUrl, 1);
                browserManager.sleepPauseAware(3);
            }
            if (workerPage.url() != null && workerPage.url().toLowerCase().contains("linkedin.com/jobs/")) {
                if (!PlaywrightBrowserManager.isPlatformSignedOut(workerPage, "LinkedIn")) {
                    Locator easyApply = workerPage.locator(
                            "button[aria-label*='Easy Apply']:visible, button.jobs-apply-button:visible:has-text('Easy Apply'), button:visible:has-text('Easy Apply')");
                    if (easyApply.count() > 0) {
                        return executePortalApplyFlow(platform, "linkedin.com", easyApply.first(),
                                title, company, jobUrl, eval, workerPage, context, screenshotPath, fallbackEmail);
                    }
                    Locator externalApply = workerPage.locator(
                            "button.jobs-apply-button:visible, main button:visible:has-text('Apply'), a[aria-label*='Apply']:visible");
                    if (externalApply.count() > 0) {
                        return executePortalApplyFlow(platform, "linkedin.com", externalApply.first(),
                                title, company, jobUrl, eval, workerPage, context, screenshotPath, fallbackEmail);
                    }
                }
                String detail = !fallbackEmail.isBlank() ? "Email resume to: " + fallbackEmail : "Career Link: " + jobUrl;
                jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Suggested", detail, eval.score(), eval.reason(), null, screenshotPath);
                botLogService.broadcastApplicationEvent("SUGGESTED", platform, title, company, eval.score(), detail, jobUrl);
                return false;
            }
            return attemptExternalCareerApply(platform, title, company, jobUrl, eval, workerPage, context, screenshotPath, fallbackEmail);
        } catch (Exception e) {
            String detail = "Career Page: " + (careerUrl != null ? careerUrl : jobUrl);
            jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Suggested", detail, eval.score(), eval.reason(), null, screenshotPath);
            botLogService.broadcastApplicationEvent("SUGGESTED", platform, title, company, eval.score(), detail, jobUrl);
            return false;
        }
    }

    private boolean attemptExternalCareerApply(
            String platform,
            String title,
            String company,
            String jobUrl,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page activePage,
            BrowserContext context,
            String screenshotPath,
            String fallbackEmail) {

        Page formPage = activePage;
        Page spawnedPopup = null;
        try {
            try {
                formPage.waitForLoadState(com.microsoft.playwright.options.LoadState.DOMCONTENTLOADED);
            } catch (Exception ignored) {
            }
            try {
                formPage.waitForSelector(
                        "input:visible:not([type='search']), select:visible, textarea:visible, input[type='file'], " +
                                "[role='button']:visible:has-text('Apply'), button:visible:has-text('Apply'), a:visible:has-text('Apply')",
                        new Page.WaitForSelectorOptions().setTimeout(6000));
            } catch (Exception ignored) {
            }

            dismissCookieBannersIfPresent(formPage);

            if (PlaywrightBrowserManager.isHumanGatePresent(formPage)) {
                String careerUrl = safePageUrl(formPage, jobUrl);
                String gateMsg = "Human verification/CAPTCHA encountered on career page — queued for manual review. Career Page: " + careerUrl;
                jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Approval Needed", gateMsg,
                        eval.score(), eval.reason(), "manual_intervention", screenshotPath);
                botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), gateMsg, jobUrl);
                return false;
            }
            if (PlaywrightBrowserManager.isAccountCreationOrLoginRequired(formPage)) {
                String careerUrl = safePageUrl(formPage, jobUrl);
                String authMsg = "Account sign-up or login required on career portal — queued for human intervention. Career Page: " + careerUrl;
                botLogService.warn(platform.toUpperCase(), authMsg + " (" + title + " at " + company + ")");
                jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Approval Needed", authMsg,
                        eval.score(), eval.reason(), "manual_intervention", screenshotPath);
                botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), authMsg, jobUrl);
                return false;
            }

            for (int revealStep = 0; revealStep < 2; revealStep++) {
                boolean hasFormControls = formPage.locator(
                        "form input:visible:not([type='search']), main input:visible:not([type='search']), " +
                                "form select:visible, main select:visible, textarea:visible, input[type='file']").count() > 0;
                if (hasFormControls) {
                    break;
                }
                Locator revealApply = formPage.locator(
                        "a:visible:has-text('Continue as Guest'), button:visible:has-text('Continue as Guest'), [role='button']:visible:has-text('Continue as Guest'), " +
                                "a:visible:has-text('Apply as Guest'), button:visible:has-text('Apply as Guest'), [role='button']:visible:has-text('Apply as Guest'), " +
                                "a:visible:has-text('Continue without signing in'), button:visible:has-text('Continue without signing in'), " +
                                "a:visible:has-text('Apply Manually'), button:visible:has-text('Apply Manually'), [role='button']:visible:has-text('Apply Manually'), " +
                                "a:visible:has-text('Start Application'), button:visible:has-text('Start Application'), [role='button']:visible:has-text('Start Application'), " +
                                "a:visible:has-text('Apply for this job'), button:visible:has-text('Apply for this job'), [role='button']:visible:has-text('Apply for this job'), " +
                                "a:visible:has-text('Apply Now'), button:visible:has-text('Apply Now'), [role='button']:visible:has-text('Apply Now'), " +
                                "a:visible:has-text('Apply Here'), button:visible:has-text('Apply Here'), [role='button']:visible:has-text('Apply Here'), " +
                                "a:visible:has-text('Apply'), button:visible:has-text('Apply'), [role='button']:visible:has-text('Apply')");
                boolean clickedReveal = false;
                for (Locator candidate : revealApply.all()) {
                    try {
                        String btnText = candidate.innerText().trim().toLowerCase();
                        if (btnText.isBlank() || btnText.length() > 45
                                || btnText.contains("sign in") || btnText.contains("log in") || btnText.contains("register")
                                || btnText.contains("account") || btnText.contains("applied") || btnText.contains("alert")
                                || btnText.contains("linkedin")) {
                            continue;
                        }
                        candidate.scrollIntoViewIfNeeded();
                        try {
                            Page maybePopup = context.waitForPage(
                                    new BrowserContext.WaitForPageOptions().setTimeout(3500),
                                    candidate::click
                            );
                            if (spawnedPopup != null && !spawnedPopup.isClosed()) {
                                try {
                                    spawnedPopup.close();
                                } catch (Exception ignored) {
                                }
                            }
                            spawnedPopup = maybePopup;
                            formPage = spawnedPopup;
                        } catch (Exception sameTab) {
                            // Handled navigation or SPA expansion in same tab
                        }
                        browserManager.sleepPauseAware(3);
                        clickedReveal = true;
                        break;
                    } catch (Exception ignored) {
                    }
                }
                if (!clickedReveal) {
                    break;
                }
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(formPage)
                    || PlaywrightBrowserManager.isAccountCreationOrLoginRequired(formPage)) {
                String careerUrl = safePageUrl(formPage, jobUrl);
                String authMsg = "Career page requires account registration, login, or verification — queued for human intervention. Career Page: " + careerUrl;
                botLogService.warn(platform.toUpperCase(), authMsg + " (" + title + " at " + company + ")");
                jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Approval Needed", authMsg,
                        eval.score(), eval.reason(), "manual_intervention", screenshotPath);
                botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), authMsg, jobUrl);
                return false;
            }

            boolean hasApplyUi = formPage.locator(
                    "input:visible:not([type='search']), select:visible, textarea:visible, input[type='file'], " +
                            "button:visible:has-text('Submit application'), button:visible:has-text('Submit')").count() > 0;
            if (!hasApplyUi) {
                String embeddedUrl = findEmbeddedAtsFormFrameUrl(formPage);
                if (!embeddedUrl.isBlank() && !embeddedUrl.equals(formPage.url())) {
                    botLogService.info(platform.toUpperCase(), "Found embedded ATS form iframe (" + embeddedUrl + ") — opening directly...");
                    browserManager.gotoWithRetry(formPage, embeddedUrl, 1);
                    browserManager.sleepPauseAware(3);
                    if (PlaywrightBrowserManager.isHumanGatePresent(formPage)
                            || PlaywrightBrowserManager.isAccountCreationOrLoginRequired(formPage)) {
                        String authMsg = "Embedded career form requires login or verification — queued for human intervention. Career Page: " + embeddedUrl;
                        jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Approval Needed", authMsg,
                                eval.score(), eval.reason(), "manual_intervention", screenshotPath);
                        botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), authMsg, jobUrl);
                        return false;
                    }
                    hasApplyUi = formPage.locator(
                            "input:visible:not([type='search']), select:visible, textarea:visible, input[type='file'], " +
                                    "button:visible:has-text('Submit application'), button:visible:has-text('Submit')").count() > 0;
                }
            }
            if (!hasApplyUi) {
                String careerUrl = safePageUrl(formPage, jobUrl);
                String detail = !fallbackEmail.isBlank()
                        ? "Email resume to: " + fallbackEmail + " | Career Page: " + careerUrl
                        : "Career Page: " + careerUrl;
                jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Suggested", detail,
                        eval.score(), eval.reason(), null, screenshotPath);
                botLogService.broadcastApplicationEvent("SUGGESTED", platform, title, company, eval.score(), detail, jobUrl);
                return false;
            }

            String careerUrl = safePageUrl(formPage, jobUrl);
            FormAutofillerService.AutofillOutcome outcome =
                    formAutofillerService.autoFillFormWithOutcome(formPage, title, company, jobUrl, platform);
            return persistAutofillOutcome(platform, title, company, jobUrl, careerUrl, eval, outcome, screenshotPath);
        } catch (Exception e) {
            botLogService.warn(platform.toUpperCase(), "External career page apply check failed (" + e.getMessage() + ") — saving link.");
            String detail = "Career Link: " + jobUrl;
            jobApplicationService.saveOrUpdate(jobUrl, title, company, platform, "Suggested", detail,
                    eval.score(), eval.reason(), null, screenshotPath);
            botLogService.broadcastApplicationEvent("SUGGESTED", platform, title, company, eval.score(), detail, jobUrl);
            return false;
        } finally {
            if (spawnedPopup != null && !spawnedPopup.isClosed()) {
                try {
                    spawnedPopup.close();
                } catch (Exception ignored) {
                }
            }
            browserManager.enforceMaxTabs(context, 2, activePage);
        }
    }

    private static String safePageUrl(Page page, String fallback) {
        if (page != null && !page.isClosed() && page.url() != null && !page.url().isBlank()) {
            return page.url();
        }
        return fallback != null ? fallback : "";
    }

    private void dismissCookieBannersIfPresent(Page page) {
        try {
            Locator cookieAccept = page.locator(
                    "button[id*='accept' i]:visible, button:visible:has-text('Accept All'), button:visible:has-text('Accept Cookies')");
            if (cookieAccept.count() > 0) {
                cookieAccept.first().click();
            }
        } catch (Exception ignored) {
        }
    }

    private String findEmbeddedAtsFormFrameUrl(Page page) {
        try {
            for (com.microsoft.playwright.Frame frame : page.frames()) {
                if (frame.equals(page.mainFrame())) {
                    continue;
                }
                String url = frame.url();
                if (url == null || !url.startsWith("http")) {
                    continue;
                }
                String lower = url.toLowerCase();
                if (lower.contains("recaptcha") || lower.contains("hcaptcha") || lower.contains("challenges.cloudflare")
                        || lower.contains("doubleclick") || lower.contains("googletagmanager")) {
                    continue;
                }
                if (frame.locator("input:visible:not([type='search']), select:visible, textarea:visible, input[type='file']").count() > 0) {
                    return url;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private boolean persistAutofillOutcome(
            String platform,
            String title,
            String company,
            String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            FormAutofillerService.AutofillOutcome outcome,
            String screenshotPath) {
        return persistAutofillOutcome(platform, title, company, href, href, eval, outcome, screenshotPath);
    }

    private boolean persistAutofillOutcome(
            String platform,
            String title,
            String company,
            String href,
            String careerUrl,
            AiJobEvaluatorService.JobEvaluationResult eval,
            FormAutofillerService.AutofillOutcome outcome,
            String screenshotPath) {

        boolean hasExternalCareerUrl = careerUrl != null && !careerUrl.isBlank() && !careerUrl.equals(href);
        if (outcome.submitted()) {
            String detail = hasExternalCareerUrl
                    ? eval.reason() + " | Career Page: " + careerUrl
                    : eval.reason();
            jobApplicationService.saveOrUpdate(href, title, company, platform, "Applied", detail, eval.score(), eval.reason(), null, screenshotPath);
            botLogService.info(platform.toUpperCase(), "APPLIED: " + title + " at " + company + " (" + outcome.summary() + ")");
            botLogService.broadcastApplicationEvent("APPLIED", platform, title, company, eval.score(), outcome.summary(), href);
            return true;
        }
        if (outcome.doubtCount() == 0) {
            String detail = hasExternalCareerUrl
                    ? "Human action required: " + outcome.summary() + " | Career Page: " + careerUrl
                    : "Human action required: " + outcome.summary();
            jobApplicationService.saveOrUpdate(
                    href, title, company, platform,
                    "Approval Needed", detail,
                    eval.score(), eval.reason(), "manual_intervention", screenshotPath);
        }
        botLogService.warn(platform.toUpperCase(), "Skipped manual step for '" + title + "' at '" + company + "': " + outcome.summary());
        botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, eval.score(), outcome.summary(), href);
        return false;
    }

    private void saveManualFallback(
            String platform,
            String title,
            String company,
            String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            String screenshotPath,
            String fallbackEmail) {
        String detail = !fallbackEmail.isBlank() ? "Email resume to: " + fallbackEmail : "Apply manually";
        jobApplicationService.saveOrUpdate(href, title, company, platform, "Suggested", detail, eval.score(), eval.reason(), null, screenshotPath);
        botLogService.broadcastApplicationEvent("SUGGESTED", platform, title, company, eval.score(), detail, href);
    }

    public CrawlSliceResult crawlPlatformQuerySlice(
            String platform,
            Page page,
            BrowserContext context,
            String query,
            int pageNum,
            int sliceLimit) {

        checkPause();
        if (!stateHolder.isBotRunning()) {
            return CrawlSliceResult.empty();
        }
        if (checkSafetyLimit()) {
            return new CrawlSliceResult(0, 0, false, true);
        }

        if ("Indeed".equalsIgnoreCase(platform)) {
            return crawlIndeedQuerySlice(page, context, query, pageNum, sliceLimit);
        } else if ("Naukri".equalsIgnoreCase(platform)) {
            return crawlNaukriQuerySlice(page, context, query, pageNum, sliceLimit);
        } else if ("LinkedIn".equalsIgnoreCase(platform)) {
            return crawlLinkedInQuerySlice(page, context, query, pageNum, sliceLimit);
        } else if ("Web Search".equalsIgnoreCase(platform)) {
            return crawlWebSearchQuerySlice(context, query, sliceLimit);
        }
        return CrawlSliceResult.empty();
    }

    boolean attemptExternalUrlFallback(
            String platform,
            String title,
            String company,
            String jobUrl,
            String careerUrl,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page workerPage,
            BrowserContext context,
            String screenshotPath) {
        return navigateAndAttemptExternalApply(
                platform, title, company, jobUrl, careerUrl, eval, workerPage, context, screenshotPath, "");
    }

    public CrawlSliceResult crawlIndeedQuerySlice(Page page, BrowserContext context, String query, int pageNum, int sliceLimit) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int cap = normalizeSliceCap(sliceLimit);
        List<String> locations = "Entire Country".equals(settings.getLocationScope()) || settings.getPreferredLocations().isEmpty()
                ? List.of("") : settings.getPreferredLocations();

        int totalFound = 0;
        int unseenProcessed = 0;
        boolean anyLocationHadFreshPage = false;

        for (String loc : locations) {
            checkPause();
            if (!stateHolder.isBotRunning() || unseenProcessed >= cap) {
                break;
            }
            if (checkSafetyLimit()) {
                return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
            }

            try {
                page = browserManager.ensureLivePage(context, page);
            } catch (Exception e) {
                botLogService.warn("INDEED", "Search page unavailable: " + e.getMessage());
                break;
            }

            String searchQuery = query;
            if ("Remote".equalsIgnoreCase(settings.getLocationType())) searchQuery += " remote";
            else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) searchQuery += " hybrid";
            else if ("On-site".equalsIgnoreCase(settings.getLocationType())) searchQuery += " onsite";

            String qEncoded = locationService.encodeQueryForUrl(searchQuery, "indeed");
            StringBuilder url = new StringBuilder("https://in.indeed.com/jobs?q=").append(qEncoded);
            if (!loc.isBlank()) {
                url.append("&l=").append(locationService.getLocationSearchTerm(loc).replace(" ", "+"));
            }
            url.append("&fromage=2");
            if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=ENTRY_LEVEL");
            else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=MID_LEVEL");
            else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=SENIOR_LEVEL");

            if ("Full-time".equalsIgnoreCase(settings.getJobType())) url.append("&jt=fulltime");
            else if ("Internship".equalsIgnoreCase(settings.getJobType())) url.append("&jt=internship");
            else if ("Contract".equalsIgnoreCase(settings.getJobType())) url.append("&jt=contract");
            if (pageNum > 0) url.append("&start=").append(pageNum * 10);

            botLogService.info("INDEED", "Searching '" + searchQuery + "' (Page " + (pageNum + 1) + (loc.isBlank() ? "" : ", " + loc) + ")...");
            try {
                browserManager.gotoWithRetry(page, url.toString(), 2);
                PlaywrightBrowserManager.sleepSeconds(4);
            } catch (Exception e) {
                if (page.isClosed()) {
                    try {
                        page = browserManager.ensureLivePage(context, null);
                    } catch (Exception ignored) {
                    }
                }
                continue;
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(page) || PlaywrightBrowserManager.isPlatformSignedOut(page, "Indeed")) {
                botLogService.warn("INDEED", "Human sign-in or verification required on Indeed search — skipping Indeed and switching platform.");
                return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
            }

            List<Locator> cards = page.locator("div.job_seen_beacon").all();
            totalFound += cards.size();
            botLogService.info("INDEED", "Found " + cards.size() + " listings.");
            if (cards.isEmpty()) {
                continue;
            }

            List<LinkedInCardSnapshot> snapshots = new ArrayList<>();
            List<String> pageCardKeys = new ArrayList<>();
            for (Locator card : cards) {
                try {
                    Locator titleEl = card.locator("a.jcs-JobTitle");
                    if (titleEl.count() == 0) continue;
                    String title = titleEl.innerText().trim();
                    String href = titleEl.getAttribute("href");
                    if (href == null || href.isBlank()) continue;
                    if (href.startsWith("/")) href = "https://in.indeed.com" + href;

                    Locator compEl = card.locator("[data-testid='company-name']");
                    String company = compEl.count() > 0 ? compEl.innerText().trim() : "Unknown Company";
                    Locator locEl = card.locator("[data-testid='text-location'], div.companyLocation");
                    String cardLoc = locEl.count() > 0 ? locEl.first().innerText().trim() : "";

                    snapshots.add(new LinkedInCardSnapshot(href, title, company, cardLoc));
                    pageCardKeys.add(buildPaginationCardKey(company, title, href));
                } catch (Exception ignored) {
                }
            }

            if (registerOrDetectRepeatedSearchPage("Indeed", query, loc, pageNum, pageCardKeys)) {
                botLogService.info("INDEED", "Search pagination repeated earlier results for '" + query + "' (Page " + (pageNum + 1) + ") — moving to next query/platform.");
                continue;
            }
            anyLocationHadFreshPage = true;

            for (LinkedInCardSnapshot snap : snapshots) {
                checkPause();
                if (!stateHolder.isBotRunning() || unseenProcessed >= cap) break;
                if (checkSafetyLimit()) {
                    return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
                }

                if (jobApplicationService.isAlreadySeen(snap.canonicalHref(), snap.title(), snap.company())) {
                    botLogService.info("INDEED", "Skipped duplicate listing: " + snap.title() + " at " + snap.company());
                    continue;
                }
                JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                        "Indeed", query, snap.title(), snap.cardLoc(), settings);
                if (!cardDecision.allowed()) {
                    botLogService.info("FILTER", "Indeed skipped '" + snap.title() + "': " + cardDecision.reason());
                    jobApplicationService.saveOrUpdate(snap.canonicalHref(), snap.title(), snap.company(), "Indeed", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                    continue;
                }
                unseenProcessed++;

                boolean humanGateHit = inspectAndEvaluateListing(
                        "Indeed", query, snap.title(), snap.company(), snap.cardLoc(), snap.canonicalHref(), "#jobDescriptionText", context);
                if (humanGateHit) {
                    return new CrawlSliceResult(totalFound, unseenProcessed, true, false, false, false);
                }
            }
        }
        boolean endOfResults = pageNum > 0 && !anyLocationHadFreshPage && unseenProcessed == 0;
        return new CrawlSliceResult(totalFound, unseenProcessed, false, false, unseenProcessed < cap, endOfResults);
    }

    public CrawlSliceResult crawlNaukriQuerySlice(Page page, BrowserContext context, String query, int pageNum, int sliceLimit) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int cap = normalizeSliceCap(sliceLimit);
        List<String> locations = "Custom Cities & States".equals(settings.getLocationScope()) && !settings.getPreferredLocations().isEmpty()
                ? settings.getPreferredLocations().stream().map(locationService::getLocationSearchTerm).toList()
                : List.of("");

        int totalFound = 0;
        int unseenProcessed = 0;
        boolean anyLocationHadFreshPage = false;

        for (String loc : locations) {
            checkPause();
            if (!stateHolder.isBotRunning() || unseenProcessed >= cap) {
                break;
            }
            if (checkSafetyLimit()) {
                return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
            }

            try {
                page = browserManager.ensureLivePage(context, page);
            } catch (Exception e) {
                botLogService.warn("NAUKRI", "Search page unavailable: " + e.getMessage());
                break;
            }

            String qEncoded = locationService.encodeQueryForUrl(query, "naukri");
            StringBuilder url = new StringBuilder("https://www.naukri.com/").append(qEncoded).append("-jobs");
            if (!loc.isBlank()) {
                url.append("-in-").append(loc.toLowerCase().replace(" ", "-"));
            }
            if (pageNum > 0) {
                url.append("-").append(pageNum + 1);
            }
            url.append("?src=discovery&jobAge=2");
            if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=0");
            else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=3");
            else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=7");

            if ("Remote".equalsIgnoreCase(settings.getLocationType())) url.append("&workMode=3");
            else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) url.append("&workMode=2");
            else if ("On-site".equalsIgnoreCase(settings.getLocationType())) url.append("&workMode=0");

            botLogService.info("NAUKRI", "Searching '" + query + "' (Page " + (pageNum + 1) + ") in '" + (loc.isBlank() ? "Entire Country" : loc) + "'...");
            try {
                browserManager.gotoWithRetry(page, url.toString(), 2);
                PlaywrightBrowserManager.sleepSeconds(4);
            } catch (Exception e) {
                if (page.isClosed()) {
                    try {
                        page = browserManager.ensureLivePage(context, null);
                    } catch (Exception ignored) {
                    }
                }
                continue;
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(page) || PlaywrightBrowserManager.isPlatformSignedOut(page, "Naukri")) {
                botLogService.warn("NAUKRI", "Human sign-in or verification required on Naukri search — skipping Naukri and switching platform.");
                return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
            }

            List<Locator> cards = page.locator("div.srp-jobtuple-wrapper, div.srp-jobtuple, article.jobTuple, div.cust-job-tuple").all();
            totalFound += cards.size();
            botLogService.info("NAUKRI", "Found " + cards.size() + " listings.");
            if (cards.isEmpty()) {
                continue;
            }

            List<LinkedInCardSnapshot> snapshots = new ArrayList<>();
            List<String> pageCardKeys = new ArrayList<>();
            for (Locator card : cards) {
                try {
                    Locator titleEl = card.locator("a.title, a.job-title");
                    if (titleEl.count() == 0) continue;
                    String title = titleEl.innerText().trim();
                    String href = titleEl.getAttribute("href");
                    if (href == null || href.isBlank()) continue;

                    Locator compEl = card.locator("a.comp-name, .companyName");
                    String company = compEl.count() > 0 ? compEl.innerText().trim() : "Unknown Company";
                    Locator locEl = card.locator("span.locWdth, .loc-wrap, span[class*='loc']");
                    String cardLoc = locEl.count() > 0 ? locEl.first().innerText().trim() : "";

                    snapshots.add(new LinkedInCardSnapshot(href, title, company, cardLoc));
                    pageCardKeys.add(buildPaginationCardKey(company, title, href));
                } catch (Exception ignored) {
                }
            }

            if (registerOrDetectRepeatedSearchPage("Naukri", query, loc, pageNum, pageCardKeys)) {
                botLogService.info("NAUKRI", "Search pagination repeated earlier results for '" + query + "' (Page " + (pageNum + 1) + ") — moving to next query/platform.");
                continue;
            }
            anyLocationHadFreshPage = true;

            for (LinkedInCardSnapshot snap : snapshots) {
                checkPause();
                if (!stateHolder.isBotRunning() || unseenProcessed >= cap) break;
                if (checkSafetyLimit()) {
                    return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
                }

                if (jobApplicationService.isAlreadySeen(snap.canonicalHref(), snap.title(), snap.company())) {
                    botLogService.info("NAUKRI", "Skipped duplicate listing: " + snap.title() + " at " + snap.company());
                    continue;
                }
                JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                        "Naukri", query, snap.title(), snap.cardLoc(), settings);
                if (!cardDecision.allowed()) {
                    botLogService.info("FILTER", "Naukri skipped '" + snap.title() + "': " + cardDecision.reason());
                    jobApplicationService.saveOrUpdate(snap.canonicalHref(), snap.title(), snap.company(), "Naukri", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                    continue;
                }
                unseenProcessed++;

                boolean humanGateHit = inspectAndEvaluateListing(
                        "Naukri", query, snap.title(), snap.company(), snap.cardLoc(), snap.canonicalHref(), ".job-desc, .jd-header-title, #jobDescriptionText", context);
                if (humanGateHit) {
                    return new CrawlSliceResult(totalFound, unseenProcessed, true, false, false, false);
                }
            }
        }
        boolean endOfResults = pageNum > 0 && !anyLocationHadFreshPage && unseenProcessed == 0;
        return new CrawlSliceResult(totalFound, unseenProcessed, false, false, unseenProcessed < cap, endOfResults);
    }

    public CrawlSliceResult crawlLinkedInQuerySlice(Page page, BrowserContext context, String query, int pageNum, int sliceLimit) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int cap = normalizeSliceCap(sliceLimit);
        List<String> locations = "Entire Country".equals(settings.getLocationScope()) || settings.getPreferredLocations().isEmpty()
                ? List.of("") : settings.getPreferredLocations();

        int totalFound = 0;
        int unseenProcessed = 0;
        boolean anyLocationHadFreshPage = false;

        for (String loc : locations) {
            checkPause();
            if (!stateHolder.isBotRunning() || unseenProcessed >= cap) {
                break;
            }
            if (checkSafetyLimit()) {
                return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
            }

            try {
                page = browserManager.ensureLivePage(context, page);
            } catch (Exception e) {
                botLogService.warn("LINKEDIN", "Search page unavailable: " + e.getMessage());
                break;
            }

            String qEncoded = locationService.encodeQueryForUrl(query, "linkedin");
            String searchLoc = !loc.isBlank() ? locationService.getLocationSearchTerm(loc) : "India";
            String urlEasyApply = buildLinkedInSearchUrl(qEncoded, searchLoc, settings, pageNum, true, true);
            String urlBroad = buildLinkedInSearchUrl(qEncoded, searchLoc, settings, pageNum, true, false);

            botLogService.info("LINKEDIN", "Searching Easy Apply jobs for '" + query + "' (Page " + (pageNum + 1) + ")...");
            if (!navigateAndHydrateLinkedInSearch(page, urlEasyApply)) {
                continue;
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(page) || PlaywrightBrowserManager.isPlatformSignedOut(page, "LinkedIn")) {
                botLogService.warn("LINKEDIN", "Human sign-in or checkpoint required on LinkedIn search — skipping LinkedIn and switching platform.");
                botLogService.broadcastApplicationEvent("BLOCKED", "LinkedIn", query, "", 0, "Sign-in or verification required", urlEasyApply);
                return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
            }

            boolean widenedToBroad = false;
            List<Locator> cards = locateLinkedInCards(page);
            if (cards.isEmpty()) {
                botLogService.info("LINKEDIN", "No Easy Apply cards returned on filtered search — widening LinkedIn search to include external career links...");
                if (navigateAndHydrateLinkedInSearch(page, urlBroad)) {
                    if (PlaywrightBrowserManager.isHumanGatePresent(page) || PlaywrightBrowserManager.isPlatformSignedOut(page, "LinkedIn")) {
                        botLogService.warn("LINKEDIN", "Human sign-in or checkpoint required on LinkedIn search — skipping LinkedIn and switching platform.");
                        botLogService.broadcastApplicationEvent("BLOCKED", "LinkedIn", query, "", 0, "Sign-in or verification required", urlBroad);
                        return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
                    }
                    cards = locateLinkedInCards(page);
                    widenedToBroad = true;
                }
            }

            totalFound += cards.size();
            botLogService.info("LINKEDIN", "Found " + cards.size() + " listings.");

            if (cards.isEmpty()) {
                List<Locator> viewLinks = page.locator("main a[href*='/jobs/view/'], a[href*='/jobs/view/']").all();
                if (!viewLinks.isEmpty()) {
                    botLogService.info("LINKEDIN", "Found " + viewLinks.size() + " direct job links on search page.");
                    java.util.Set<String> seenLinks = new java.util.HashSet<>();
                    List<String> directCardKeys = new ArrayList<>();
                    for (Locator link : viewLinks) {
                        try {
                            String rawHref = link.getAttribute("href");
                            if (rawHref == null || rawHref.isBlank()) continue;
                            if (rawHref.startsWith("/")) rawHref = "https://www.linkedin.com" + rawHref;
                            directCardKeys.add(JobApplicationService.canonicalizeUrl(rawHref));
                        } catch (Exception ignored) {
                        }
                    }
                    if (!registerOrDetectRepeatedSearchPage("LinkedIn-links", query, loc, pageNum, directCardKeys)) {
                        anyLocationHadFreshPage = true;
                        for (Locator link : viewLinks) {
                            checkPause();
                            if (!stateHolder.isBotRunning() || unseenProcessed >= cap) break;
                            if (checkSafetyLimit()) {
                                return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
                            }
                            try {
                                String rawHref = link.getAttribute("href");
                                if (rawHref == null || rawHref.isBlank()) continue;
                                if (rawHref.startsWith("/")) rawHref = "https://www.linkedin.com" + rawHref;
                                String canonicalHref = JobApplicationService.canonicalizeUrl(rawHref);
                                if (!seenLinks.add(canonicalHref)) continue;

                                String title = link.innerText().trim().split("\\R")[0];
                                if (title.isBlank()) title = "Software Role";
                                if (jobApplicationService.isAlreadySeen(canonicalHref, title, null)) continue;

                                JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                                        "LinkedIn", query, title, "", settings);
                                if (!cardDecision.allowed()) {
                                    botLogService.info("FILTER", "LinkedIn skipped '" + title + "': " + cardDecision.reason());
                                    jobApplicationService.saveOrUpdate(canonicalHref, title, "LinkedIn Employer", "LinkedIn", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                                    continue;
                                }

                                totalFound++;
                                unseenProcessed++;
                                boolean humanGateHit = inspectAndEvaluateListing(
                                        "LinkedIn", query, title, "LinkedIn Employer", "", canonicalHref,
                                        ".jobs-description__content, .jobs-box__html-content, #job-details, .jobs-description, .show-more-less-html__markup, div[class*='description']",
                                        context);
                                if (humanGateHit) {
                                    return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                    continue;
                }

                botLogService.info("LINKEDIN", "DOM cards unavailable on search page (" + page.url() + ") — loading Easy Apply guest job URLs (offset " + (pageNum * 25) + ")...");
                List<JobScraperService.ScrapedJobResult> guestJobs = jobScraperService.fastScrapeJobs(
                        query, searchLoc, 25, pageNum * 25, true, settings);
                if (guestJobs.isEmpty()) {
                    guestJobs = jobScraperService.fastScrapeJobs(query, searchLoc, 25, pageNum * 25, false, settings);
                }
                totalFound += guestJobs.size();
                List<String> guestKeys = guestJobs.stream()
                        .map(item -> buildPaginationCardKey(item.company(), item.title(), item.url()))
                        .toList();
                if (!registerOrDetectRepeatedSearchPage("LinkedIn-guest", query, loc, pageNum, guestKeys)) {
                    anyLocationHadFreshPage = true;
                    for (JobScraperService.ScrapedJobResult item : guestJobs) {
                        checkPause();
                        if (!stateHolder.isBotRunning() || unseenProcessed >= cap) break;
                        if (checkSafetyLimit()) {
                            return new CrawlSliceResult(totalFound, unseenProcessed, false, true);
                        }
                        String targetHref = JobApplicationService.canonicalizeUrl(item.url());
                        if (jobApplicationService.isAlreadySeen(targetHref, item.title(), item.company())) {
                            continue;
                        }
                        JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                                "LinkedIn", query, item.title(), item.location(), settings);
                        if (!cardDecision.allowed()) {
                            botLogService.info("FILTER", "LinkedIn skipped '" + item.title() + "': " + cardDecision.reason());
                            jobApplicationService.saveOrUpdate(targetHref, item.title(), item.company(), "LinkedIn", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                            continue;
                        }
                        unseenProcessed++;
                        boolean humanGateHit = inspectAndEvaluateListing(
                                "LinkedIn", query, item.title(), item.company(), item.location(), targetHref,
                                ".jobs-description__content, .jobs-box__html-content, #job-details, .jobs-description, .show-more-less-html__markup, div[class*='description']",
                                context);
                        if (humanGateHit) {
                            return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
                        }
                    }
                }
                continue;
            }

            java.util.Set<String> seenCardUrls = new java.util.HashSet<>();
            List<LinkedInCardSnapshot> easySnapshots = extractLinkedInCardSnapshots(cards, seenCardUrls);
            boolean easyRepeated = registerOrDetectRepeatedSearchPage(
                    widenedToBroad ? "LinkedIn-broad" : "LinkedIn-easy",
                    query, loc, pageNum, toLinkedInSignatureKeys(easySnapshots));
            if (easyRepeated) {
                botLogService.info("LINKEDIN", "Search pagination repeated earlier results for '" + query + "' (Page " + (pageNum + 1) + ") — moving to next query/platform.");
                continue;
            }
            anyLocationHadFreshPage = true;
            int processedNow = processLinkedInSnapshots(
                    easySnapshots, context, query, settings, unseenProcessed, cap);
            if (processedNow < 0) {
                return new CrawlSliceResult(totalFound, cap, processedNow == -2, processedNow == -3, false, false);
            }
            unseenProcessed = processedNow;

            if (!widenedToBroad && unseenProcessed < cap && stateHolder.isBotRunning() && !checkSafetyLimit()) {
                botLogService.info("LINKEDIN", "Checking external company-site listings on LinkedIn for '" + query + "' (Page " + (pageNum + 1) + ")...");
                if (navigateAndHydrateLinkedInSearch(page, urlBroad)) {
                    if (PlaywrightBrowserManager.isHumanGatePresent(page) || PlaywrightBrowserManager.isPlatformSignedOut(page, "LinkedIn")) {
                        botLogService.warn("LINKEDIN", "Human sign-in or checkpoint required on LinkedIn search — skipping LinkedIn and switching platform.");
                        botLogService.broadcastApplicationEvent("BLOCKED", "LinkedIn", query, "", 0, "Sign-in or verification required", urlBroad);
                        return new CrawlSliceResult(totalFound, unseenProcessed, true, false);
                    }
                    List<Locator> broadCards = locateLinkedInCards(page);
                    totalFound += broadCards.size();
                    List<LinkedInCardSnapshot> broadSnapshots = extractLinkedInCardSnapshots(broadCards, seenCardUrls);
                    if (!registerOrDetectRepeatedSearchPage("LinkedIn-broad", query, loc, pageNum, toLinkedInSignatureKeys(broadSnapshots))) {
                        anyLocationHadFreshPage = true;
                        int afterBroad = processLinkedInSnapshots(
                                broadSnapshots, context, query, settings, unseenProcessed, cap);
                        if (afterBroad < 0) {
                            return new CrawlSliceResult(totalFound, cap, afterBroad == -2, afterBroad == -3, false, false);
                        }
                        unseenProcessed = afterBroad;
                    }
                }
            }
        }
        boolean pageExhausted = unseenProcessed < cap;
        boolean endOfResults = pageNum > 0 && !anyLocationHadFreshPage && unseenProcessed == 0;
        return new CrawlSliceResult(totalFound, unseenProcessed, false, false, pageExhausted, endOfResults);
    }

    private record LinkedInCardSnapshot(String canonicalHref, String title, String company, String cardLoc) {
    }

    private String buildPaginationCardKey(String company, String title, String href) {
        String sig = JobApplicationService.normalizeJobSignature(company, title);
        if (sig != null && !sig.isBlank()) {
            return sig;
        }
        return JobApplicationService.canonicalizeUrl(href);
    }

    private List<String> toLinkedInSignatureKeys(List<LinkedInCardSnapshot> snapshots) {
        return snapshots.stream()
                .map(s -> s.canonicalHref() != null && !s.canonicalHref().isBlank()
                        ? s.canonicalHref()
                        : buildPaginationCardKey(s.company(), s.title(), ""))
                .toList();
    }

    private boolean registerOrDetectRepeatedSearchPage(
            String platformKey, String query, String loc, int pageNum, List<String> pageCardKeys) {
        String key = (platformKey != null ? platformKey.toLowerCase() : "") + "|"
                + (query != null ? query.trim().toLowerCase() : "") + "|"
                + (loc != null ? loc.trim().toLowerCase() : "");
        if (pageNum <= 0) {
            seenPaginationCardsByQuery.put(key, pageCardKeys != null
                    ? new java.util.HashSet<>(pageCardKeys)
                    : new java.util.HashSet<>());
            return false;
        }
        java.util.Set<String> seenEarlier = seenPaginationCardsByQuery.computeIfAbsent(key, k -> new java.util.HashSet<>());
        if (pageCardKeys == null || pageCardKeys.isEmpty()) {
            return true;
        }
        int matched = 0;
        for (String cardKey : pageCardKeys) {
            if (seenEarlier.contains(cardKey)) {
                matched++;
            }
        }
        seenEarlier.addAll(pageCardKeys);
        return matched == pageCardKeys.size()
                || (pageCardKeys.size() >= 3 && matched * 10 >= pageCardKeys.size() * 9);
    }

    private List<LinkedInCardSnapshot> extractLinkedInCardSnapshots(
            List<Locator> cards,
            java.util.Set<String> seenCardUrls) {
        List<LinkedInCardSnapshot> snapshots = new ArrayList<>();
        for (Locator card : cards) {
            if (!stateHolder.isBotRunning()) {
                break;
            }
            try {
                String componentKey = card.getAttribute("componentkey");
                String title = "";
                String company = "Unknown Company";
                String cardLoc = "";
                String canonicalHref = "";

                if (componentKey != null && componentKey.startsWith("job-card-component-ref-")) {
                    String jobId = componentKey.replace("job-card-component-ref-", "").replaceAll("[^0-9]", "");
                    if (!jobId.isBlank()) {
                        canonicalHref = "https://www.linkedin.com/jobs/view/" + jobId;
                        if (!seenCardUrls.add(canonicalHref)) {
                            continue;
                        }
                        String rawText = card.innerText(new Locator.InnerTextOptions().setTimeout(2000));
                        if (rawText != null && rawText.toLowerCase().contains("\napplied")) {
                            continue;
                        }
                        String[] lines = rawText != null ? rawText.split("\\R") : new String[0];
                        for (String rawLine : lines) {
                            String line = rawLine.replaceFirst("^Selected,\\s*", "").replaceAll("\\s*\\(Verified job\\)$", "").trim();
                            if (line.isBlank()) continue;
                            if (title.isBlank()) {
                                title = line;
                            } else if (!line.equalsIgnoreCase(title) && company.equals("Unknown Company")
                                    && !line.contains("ago") && !line.equalsIgnoreCase("Easy Apply")) {
                                company = line;
                            } else if (cardLoc.isBlank() && !line.equalsIgnoreCase(title) && !line.equalsIgnoreCase(company)
                                    && !line.contains("ago") && !line.equalsIgnoreCase("Easy Apply")) {
                                cardLoc = line;
                                break;
                            }
                        }
                    }
                }

                if (canonicalHref.isBlank()) {
                    Locator titleEl = card.locator("a.job-card-list__title, .artdeco-entity-lockup__title a, a.job-card-container__link, a[href*='/jobs/view/'], a[data-control-id]");
                    if (titleEl.count() == 0) continue;

                    title = titleEl.first().innerText(new Locator.InnerTextOptions().setTimeout(2000)).trim().split("\\R")[0];
                    String href = titleEl.first().getAttribute("href");
                    if (href == null || href.isBlank()) continue;
                    if (href.startsWith("/")) href = "https://www.linkedin.com" + href;
                    canonicalHref = JobApplicationService.canonicalizeUrl(href);
                    if (!seenCardUrls.add(canonicalHref)) {
                        continue;
                    }

                    Locator compEl = card.locator(".job-card-container__primary-description, .artdeco-entity-lockup__subtitle, .job-card-container__company-name, span[dir='ltr']");
                    company = compEl.count() > 0 ? compEl.first().innerText(new Locator.InnerTextOptions().setTimeout(1500)).trim().split("\\R")[0] : "Unknown Company";
                    Locator locEl = card.locator(".job-card-container__metadata-wrapper li, .artdeco-entity-lockup__caption");
                    cardLoc = locEl.count() > 0 ? locEl.first().innerText(new Locator.InnerTextOptions().setTimeout(1500)).trim().split("\\R")[0] : "";
                }

                if (title.isBlank()) title = "Software Role";
                snapshots.add(new LinkedInCardSnapshot(canonicalHref, title, company, cardLoc));
            } catch (Exception ignored) {
            }
        }
        return snapshots;
    }

    /**
     * Returns updated unseenProcessed count, or -2 (human gate hit) / -3 (safety limit hit).
     */
    private int processLinkedInSnapshots(
            List<LinkedInCardSnapshot> snapshots,
            BrowserContext context,
            String activeQuery,
            SearchSettings settings,
            int unseenProcessed,
            int cap) {
        for (LinkedInCardSnapshot snap : snapshots) {
            checkPause();
            if (!stateHolder.isBotRunning() || unseenProcessed >= cap) {
                break;
            }
            if (checkSafetyLimit()) {
                return -3;
            }

            if (jobApplicationService.isAlreadySeen(snap.canonicalHref(), snap.title(), snap.company())) {
                botLogService.info("LINKEDIN", "Skipped duplicate listing: " + snap.title() + " at " + snap.company());
                continue;
            }
            JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                    "LinkedIn", activeQuery, snap.title(), snap.cardLoc(), settings);
            if (!cardDecision.allowed()) {
                botLogService.info("FILTER", "LinkedIn skipped '" + snap.title() + "': " + cardDecision.reason());
                jobApplicationService.saveOrUpdate(snap.canonicalHref(), snap.title(), snap.company(), "LinkedIn", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                continue;
            }
            unseenProcessed++;

            boolean humanGateHit = inspectAndEvaluateListing(
                    "LinkedIn", activeQuery, snap.title(), snap.company(), snap.cardLoc(), snap.canonicalHref(),
                    ".jobs-description__content, .jobs-box__html-content, #job-details, .jobs-description, div[class*='description']",
                    context);
            if (humanGateHit) {
                return -2;
            }
        }
        return unseenProcessed;
    }

    private String buildLinkedInSearchUrl(
            String qEncoded, String searchLoc, SearchSettings settings, int pageNum, boolean recentOnly, boolean easyApplyOnly) {
        StringBuilder url = new StringBuilder("https://www.linkedin.com/jobs/search/?keywords=")
                .append(qEncoded)
                .append("&location=").append(searchLoc.replace(" ", "%20"));
        if (recentOnly) {
            url.append("&f_TPR=r172800");
        }
        if (easyApplyOnly) {
            url.append("&f_AL=true");
        }
        if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=1%2C2");
        else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=3");
        else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=4%2C5");

        if ("Full-time".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=F");
        else if ("Internship".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=I");
        else if ("Contract".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=C");

        if ("Remote".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=2");
        else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=3");
        else if ("On-site".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=1");
        if (pageNum > 0) url.append("&start=").append(pageNum * 25);
        return url.toString();
    }

    private boolean navigateAndHydrateLinkedInSearch(Page page, String url) {
        try {
            browserManager.gotoWithRetry(page, url, 2);
            try {
                page.waitForSelector(
                        "div[componentkey^='job-card-component-ref-'], li[data-occludable-job-id], div[data-view-name='job-card'], div.job-card-container, a[href*='/jobs/view/']",
                        new Page.WaitForSelectorOptions().setTimeout(7000));
            } catch (Exception ignored) {
            }
            try {
                Locator dismissCoachmark = page.locator(
                        "div[role='tooltip'] button[aria-label='Dismiss']:visible, " +
                                "div[role='dialog'] button[aria-label='Dismiss']:visible, " +
                                "button[aria-label='Dismiss']:visible");
                if (dismissCoachmark.count() > 0) {
                    dismissCoachmark.first().click();
                }
            } catch (Exception ignored) {
            }
            for (int s = 1; s <= 3; s++) {
                page.evaluate("(() => {"
                        + "const list = document.querySelector('.jobs-search-results-list, .scaffold-layout__list');"
                        + "if (list) list.scrollTo(0, " + (s * 700) + ");"
                        + "else window.scrollBy(0, 700);"
                        + "})()");
                browserManager.sleepPauseAware(1);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private List<Locator> locateLinkedInCards(Page page) {
        return page.locator(
                "div[componentkey^='job-card-component-ref-'], div[role='button'][componentkey*='job-card'], " +
                        "div[data-view-name='job-card'], li[data-occludable-job-id], li.jobs-search-results__list-item, " +
                        "div.job-card-container, li.scaffold-layout__list-item, div[data-job-id], div[data-entity-urn*='jobPosting']").all();
    }

    public CrawlSliceResult crawlWebSearchQuerySlice(BrowserContext context, String query, int sliceLimit) {
        checkPause();
        if (!stateHolder.isBotRunning()) {
            return CrawlSliceResult.empty();
        }
        int cap = normalizeSliceCap(sliceLimit);
        SearchSettings settings = configurationService.getOrCreateSettings();
        boolean linkedInEnabled = settings.getTargetPlatforms() != null
                && settings.getTargetPlatforms().stream().anyMatch(p -> "LinkedIn".equalsIgnoreCase(p));

        String searchLoc = "Custom Cities & States".equalsIgnoreCase(settings.getLocationScope())
                && settings.getPreferredLocations() != null && !settings.getPreferredLocations().isEmpty()
                ? locationService.getLocationSearchTerm(settings.getPreferredLocations().getFirst())
                : "India";

        botLogService.info("WEBSCAN", "Scanning public web career pages for '" + query + "' in '" + searchLoc + "'...");
        List<JobScraperService.ScrapedJobResult> scraped = jobScraperService.fastScrapeJobs(
                query, searchLoc, Math.min(Math.max(cap, 5), 10), linkedInEnabled ? 50 : 0, false, settings);
        if (scraped.isEmpty() && linkedInEnabled) {
            scraped = jobScraperService.fastScrapeJobs(query, searchLoc, Math.min(Math.max(cap, 5), 10), 0, false, settings);
        }
        int processed = 0;

        for (JobScraperService.ScrapedJobResult item : scraped) {
            checkPause();
            if (!stateHolder.isBotRunning() || processed >= cap) {
                break;
            }
            if (checkSafetyLimit()) {
                return new CrawlSliceResult(scraped.size(), processed, false, true);
            }
            if (jobApplicationService.isAlreadySeen(item.url(), item.title(), item.company())) {
                continue;
            }
            JobSearchFilterService.FilterDecision cardDecision = jobSearchFilterService.evaluateTitleAndCard(
                    "Web Search", query, item.title(), item.location(), settings);
            if (!cardDecision.allowed()) {
                botLogService.info("FILTER", "Web Search skipped '" + item.title() + "': " + cardDecision.reason());
                jobApplicationService.saveOrUpdate(item.url(), item.title(), item.company(), "Web Search", "Skipped", cardDecision.reason(), 0, cardDecision.reason(), null, null);
                continue;
            }
            processed++;

            Page searchPrimary = context.pages().isEmpty() ? null : context.pages().getFirst();
            Page webPage = context.newPage();
            browserManager.enforceMaxTabs(context, 2, searchPrimary, webPage);
            try {
                processJobEvaluation(query, item.title(), item.company(), item.location(), item.url(), item.description(), "Web Search", webPage, context);
            } catch (Exception e) {
                botLogService.warn("WEBSCAN", "Evaluation notice: " + e.getMessage());
            } finally {
                if (!webPage.isClosed()) {
                    try {
                        webPage.close();
                    } catch (Exception ignored) {
                    }
                }
                browserManager.enforceMaxTabs(context, 1, searchPrimary);
            }
            shortYield();
        }
        return new CrawlSliceResult(scraped.size(), processed, false, false);
    }

    private boolean inspectAndEvaluateListing(
            String platform,
            String activeQuery,
            String title,
            String company,
            String cardLocation,
            String href,
            String descSelector,
            BrowserContext context) {

        boolean appliedInteractively = false;
        boolean humanGateHit = false;
        Page searchPrimary = context.pages().isEmpty() ? null : context.pages().getFirst();
        Page descPage = context.newPage();
        browserManager.enforceMaxTabs(context, 2, searchPrimary, descPage);
        try {
            browserManager.gotoWithRetry(descPage, href, 2);
            browserManager.sleepPauseAware(3);
            checkPause();
            if (!stateHolder.isBotRunning()) {
                return false;
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(descPage)
                    || PlaywrightBrowserManager.isPlatformSignedOut(descPage, platform)) {
                String gateReason = platform + " requested sign-in or human verification before displaying/applying to this job.";
                botLogService.warn(platform.toUpperCase(),
                        "Human verification or sign-in gate encountered on listing '" + title + "' — skipping " + platform + " and continuing.");
                jobApplicationService.saveOrUpdate(
                        href, title, company, platform,
                        "Approval Needed", gateReason,
                        null, "HUMAN INTERVENTION: " + platform + " verification gate", "manual_intervention", null);
                botLogService.broadcastApplicationEvent("MANUAL_REQUIRED", platform, title, company, 0, gateReason, href);
                humanGateHit = true;
            } else {
                Locator descEl = descPage.locator(descSelector);
                String descText = descEl.count() > 0 ? descEl.first().innerText() : "";
                if (descText.trim().length() < 80) {
                    try {
                        Locator mainEl = descPage.locator("main:visible, body");
                        if (mainEl.count() > 0) {
                            String fallbackText = mainEl.first().innerText();
                            if (fallbackText != null && fallbackText.length() > descText.length()) {
                                descText = fallbackText.substring(0, Math.min(fallbackText.length(), 3500));
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                String lowerDesc = descText.toLowerCase();
                if (lowerDesc.contains("no longer accepting applications")) {
                    botLogService.info(platform.toUpperCase(), "Listing closed ('no longer accepting applications'): " + title);
                    jobApplicationService.saveOrUpdate(
                            href, title, company, platform,
                            "Skipped", "Job is no longer accepting applications",
                            0, "No longer accepting applications", null, null);
                } else {
                    browserManager.humanReadAndScroll(descPage);
                    extractFullPageContacts(descPage, company, title, platform, href);
                    appliedInteractively = processJobEvaluation(activeQuery, title, company, cardLocation, href, descText, platform, descPage, context);
                }
            }
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (!descPage.isClosed() || !msg.contains("TargetClosedError")) {
                botLogService.warn(platform.toUpperCase(), "Inspection notice: " + msg);
            }
        } finally {
            if (!descPage.isClosed()) {
                try {
                    descPage.close();
                } catch (Exception ignored) {
                }
            }
            browserManager.enforceMaxTabs(context, 1, searchPrimary);
        }

        if (!humanGateHit) {
            if (appliedInteractively) {
                humanDelay();
            } else {
                shortYield();
            }
        }
        return humanGateHit;
    }

    public void runIndeedLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = normalizeSliceCap(settings.getMaxJobsPerQuery());
        for (String query : settings.getQueries()) {
            for (int pageNum = 0; pageNum < 3; pageNum++) {
                CrawlSliceResult r = crawlIndeedQuerySlice(page, context, query, pageNum, maxJobs);
                if (!stateHolder.isBotRunning() || r.blockedByHumanGate() || r.safetyLimitReached() || r.listingsFound() == 0) {
                    break;
                }
            }
        }
    }

    public void runNaukriLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = normalizeSliceCap(settings.getMaxJobsPerQuery());
        for (String query : settings.getQueries()) {
            CrawlSliceResult r = crawlNaukriQuerySlice(page, context, query, 0, maxJobs);
            if (!stateHolder.isBotRunning() || r.blockedByHumanGate() || r.safetyLimitReached()) {
                return;
            }
        }
    }

    public void runLinkedInLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = normalizeSliceCap(settings.getMaxJobsPerQuery());
        for (String query : settings.getQueries()) {
            CrawlSliceResult r = crawlLinkedInQuerySlice(page, context, query, 0, maxJobs);
            if (!stateHolder.isBotRunning() || r.blockedByHumanGate() || r.safetyLimitReached()) {
                return;
            }
        }
    }

    public void runInternetScannerLoop(BrowserContext context) {
        botLogService.info("WEBSCAN", "Initializing Rapid Web Career Page Scanner...");
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = normalizeSliceCap(settings.getMaxJobsPerQuery());
        for (String query : settings.getQueries()) {
            CrawlSliceResult r = crawlWebSearchQuerySlice(context, query, maxJobs);
            if (!stateHolder.isBotRunning() || r.safetyLimitReached()) {
                return;
            }
        }
    }

    private int normalizeSliceCap(int limit) {
        return (limit >= 9999 || limit <= 0) ? Integer.MAX_VALUE : limit;
    }

    private void extractFullPageContacts(Page page, String company, String title, String platform, String href) {
        try {
            String bodyText = page.innerText("body");
            contactExtractorService.extractAndSave(company, title, platform, href, bodyText);
        } catch (Exception ignored) {
        }
    }

    private String captureScreenshot(Page page, String platform) {
        try {
            Files.createDirectories(screenshotsDir);
            String filename = platform.toLowerCase().replace(" ", "_") + "_match_" + ThreadLocalRandom.current().nextInt(1000, 9999) + ".png";
            Path out = screenshotsDir.resolve(filename);
            page.screenshot(new Page.ScreenshotOptions().setPath(out));
            return out.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
