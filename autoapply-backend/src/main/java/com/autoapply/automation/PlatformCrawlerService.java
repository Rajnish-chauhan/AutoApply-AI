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
    private final BotLogService botLogService;
    private final Path screenshotsDir;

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
        this.botLogService = botLogService;
        this.screenshotsDir = Paths.get(screenshotsDir).toAbsolutePath().normalize();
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
        botLogService.info("DELAY", "Human emulation delay: waiting " + delay + "s...");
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

        if (checkSafetyLimit()) {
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
                href, platform, title, company, "", descText, contacts, eval.rawJson());

        if (eval.isMatch()) {
            if (eval.shouldApprove()) {
                botLogService.info("EVAL", "DOUBT DETECTED (" + eval.score() + "%): Queueing '" + title + "' at '" + company + "' in Approvals.");
                jobApplicationService.saveOrUpdate(
                        href, title, company, platform,
                        "Approval Needed", descText,
                        eval.score(), eval.reason(), "job_match", null
                );
                return true;
            }

            String screenshotPath = captureScreenshot(descPage, platform);
            String fallbackEmail = contacts.emails().isEmpty() ? "" : contacts.emails().getFirst();

            if ("Indeed".equalsIgnoreCase(platform)) {
                handleIndeedApply(title, company, href, eval, descPage, screenshotPath, fallbackEmail);
            } else if ("Naukri".equalsIgnoreCase(platform)) {
                handleNaukriApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
            } else if ("LinkedIn".equalsIgnoreCase(platform)) {
                handleLinkedInApply(title, company, href, eval, descPage, context, screenshotPath, fallbackEmail);
            } else {
                jobApplicationService.saveOrUpdate(
                        href, title, company, platform,
                        "Suggested", "Career Link: " + href,
                        eval.score(), eval.reason(), null, screenshotPath
                );
            }
            return true;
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

    private void handleIndeedApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, String screenshotPath, String fallbackEmail) {

        Locator applyBtn = descPage.locator("button:has-text('Apply now'), button:has-text('Apply with Indeed')");
        Locator externalApply = descPage.locator("a:has-text('Apply on company site')");

        if (applyBtn.count() > 0) {
            botLogService.info("INDEED", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Initiating Easy Apply...");
            applyBtn.first().click();
            PlaywrightBrowserManager.sleepSeconds(3);
            int doubts = formAutofillerService.autoFillForm(descPage, title, company, href, "Indeed");
            waitForManualSubmission(descPage, doubts > 0);
            jobApplicationService.saveOrUpdate(href, title, company, "Indeed", "Applied", eval.reason(), eval.score(), eval.reason(), null, screenshotPath);
        } else if (externalApply.count() > 0) {
            String careerUrl = externalApply.first().getAttribute("href");
            jobApplicationService.saveOrUpdate(href, title, company, "Indeed", "Suggested", "Career Page: " + careerUrl, eval.score(), eval.reason(), null, screenshotPath);
        } else if (!fallbackEmail.isBlank()) {
            jobApplicationService.saveOrUpdate(href, title, company, "Indeed", "Suggested", "Email resume to: " + fallbackEmail, eval.score(), eval.reason(), null, screenshotPath);
        } else {
            jobApplicationService.saveOrUpdate(href, title, company, "Indeed", "Suggested", "Apply manually", eval.score(), eval.reason(), null, screenshotPath);
        }
    }

    private void handleNaukriApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, BrowserContext context, String screenshotPath, String fallbackEmail) {

        Locator applyBtn = descPage.locator("button:has-text('Apply'), button#apply-button, .apply-button");
        if (applyBtn.count() > 0) {
            botLogService.info("NAUKRI", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Clicking Apply...");
            try {
                Page newTab = context.waitForPage(
                        new BrowserContext.WaitForPageOptions().setTimeout(5000),
                        () -> applyBtn.first().click()
                );
                PlaywrightBrowserManager.sleepSeconds(2);
                String redirectUrl = newTab.url();
                newTab.close();
                jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Suggested", "Career Page: " + redirectUrl, eval.score(), eval.reason(), null, screenshotPath);
            } catch (Exception ignored) {
                PlaywrightBrowserManager.sleepSeconds(3);
                String currentUrl = descPage.url();
                if (!currentUrl.contains("naukri.com")) {
                    jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Suggested", "Career Page: " + currentUrl, eval.score(), eval.reason(), null, screenshotPath);
                } else {
                    int doubts = formAutofillerService.autoFillForm(descPage, title, company, href, "Naukri");
                    waitForManualSubmission(descPage, doubts > 0);
                    jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Applied", eval.reason(), eval.score(), eval.reason(), null, screenshotPath);
                }
            }
        } else if (!fallbackEmail.isBlank()) {
            jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Suggested", "Email resume to: " + fallbackEmail, eval.score(), eval.reason(), null, screenshotPath);
        } else {
            jobApplicationService.saveOrUpdate(href, title, company, "Naukri", "Suggested", "Apply manually", eval.score(), eval.reason(), null, screenshotPath);
        }
    }

    private void handleLinkedInApply(
            String title, String company, String href,
            AiJobEvaluatorService.JobEvaluationResult eval,
            Page descPage, BrowserContext context, String screenshotPath, String fallbackEmail) {

        Locator easyApplyBtn = descPage.locator("button.jobs-apply-button:has-text('Easy Apply'), button:has-text('Easy Apply'), button[aria-label*='Easy Apply']");
        Locator applyBtn = descPage.locator("button.jobs-apply-button, button:has-text('Apply'), a:has-text('Apply')");

        if (easyApplyBtn.count() > 0) {
            botLogService.info("LINKEDIN", "MATCH FOUND (" + eval.score() + "%): " + title + " at " + company + ". Clicking Easy Apply...");
            easyApplyBtn.first().click();
            PlaywrightBrowserManager.sleepSeconds(3);
            int doubts = formAutofillerService.autoFillForm(descPage, title, company, href, "LinkedIn");
            waitForManualSubmission(descPage, doubts > 0);
            jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Applied", eval.reason(), eval.score(), eval.reason(), null, screenshotPath);
        } else if (applyBtn.count() > 0) {
            try {
                Page newTab = context.waitForPage(
                        new BrowserContext.WaitForPageOptions().setTimeout(5000),
                        () -> applyBtn.first().click()
                );
                PlaywrightBrowserManager.sleepSeconds(2);
                String redirectUrl = newTab.url();
                newTab.close();
                jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Suggested", "Career Page: " + redirectUrl, eval.score(), eval.reason(), null, screenshotPath);
            } catch (Exception ignored) {
                jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Suggested", "Career Link: " + href, eval.score(), eval.reason(), null, screenshotPath);
            }
        } else if (!fallbackEmail.isBlank()) {
            jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Suggested", "Email resume to: " + fallbackEmail, eval.score(), eval.reason(), null, screenshotPath);
        } else {
            jobApplicationService.saveOrUpdate(href, title, company, "LinkedIn", "Suggested", "Apply manually", eval.score(), eval.reason(), null, screenshotPath);
        }
    }

    public void runIndeedLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = settings.getMaxJobsPerQuery() >= 9999 || settings.getMaxJobsPerQuery() <= 0
                ? Integer.MAX_VALUE : settings.getMaxJobsPerQuery();
        List<String> locations = "Entire Country".equals(settings.getLocationScope()) || settings.getPreferredLocations().isEmpty()
                ? List.of("") : settings.getPreferredLocations();

        for (String query : settings.getQueries()) {
            for (String loc : locations) {
                checkPause();
                if (!stateHolder.isBotRunning()) return;

                String searchQuery = query;
                if ("Remote".equalsIgnoreCase(settings.getLocationType())) searchQuery += " remote";
                else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) searchQuery += " hybrid";
                else if ("On-site".equalsIgnoreCase(settings.getLocationType())) searchQuery += " onsite";

                String qEncoded = locationService.encodeQueryForUrl(searchQuery, "indeed");
                int processed = 0;

                for (int pageNum = 0; pageNum < 3; pageNum++) {
                    checkPause();
                    if (!stateHolder.isBotRunning()) return;

                    StringBuilder url = new StringBuilder("https://in.indeed.com/jobs?q=").append(qEncoded).append("&iafilter=1");
                    if (!loc.isBlank()) {
                        url.append("&l=").append(locationService.getLocationSearchTerm(loc).replace(" ", "+"));
                    }
                    url.append("&fromage=1");
                    if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=ENTRY_LEVEL");
                    else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=MID_LEVEL");
                    else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&explvl=SENIOR_LEVEL");

                    if ("Full-time".equalsIgnoreCase(settings.getJobType())) url.append("&jt=fulltime");
                    else if ("Internship".equalsIgnoreCase(settings.getJobType())) url.append("&jt=internship");
                    else if ("Contract".equalsIgnoreCase(settings.getJobType())) url.append("&jt=contract");

                    if (pageNum > 0) url.append("&start=").append(pageNum * 10);

                    botLogService.info("INDEED", "Searching '" + searchQuery + "' (Page " + (pageNum + 1) + ")...");
                    try {
                        browserManager.gotoWithRetry(page, url.toString(), 2);
                        PlaywrightBrowserManager.sleepSeconds(5);
                    } catch (Exception e) {
                        break;
                    }

                    List<Locator> cards = page.locator("div.job_seen_beacon").all();
                    botLogService.info("INDEED", "Found " + cards.size() + " listings.");
                    if (cards.isEmpty()) break;

                    for (Locator card : cards) {
                        checkPause();
                        if (!stateHolder.isBotRunning() || processed >= maxJobs) break;

                        Locator titleEl = card.locator("a.jcs-JobTitle");
                        if (titleEl.count() == 0) continue;
                        String title = titleEl.innerText().trim();
                        String href = titleEl.getAttribute("href");
                        if (href == null || href.isBlank()) continue;
                        if (href.startsWith("/")) href = "https://in.indeed.com" + href;

                        if (jobApplicationService.isAlreadySeen(href)) continue;
                        processed++;

                        Locator compEl = card.locator("[data-testid='company-name']");
                        String company = compEl.count() > 0 ? compEl.innerText().trim() : "Unknown Company";

                        Page descPage = context.newPage();
                        try {
                            browserManager.gotoWithRetry(descPage, href, 2);
                            PlaywrightBrowserManager.sleepSeconds(3);
                            String descText = descPage.locator("#jobDescriptionText").count() > 0
                                    ? descPage.locator("#jobDescriptionText").innerText() : "";
                            extractFullPageContacts(descPage, company, title, "Indeed", href);
                            processJobEvaluation(title, company, href, descText, "Indeed", descPage, context);
                        } catch (Exception e) {
                            botLogService.warn("INDEED", "Inspection error: " + e.getMessage());
                        } finally {
                            descPage.close();
                        }
                        humanDelay();
                    }
                }
            }
        }
    }

    public void runNaukriLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = settings.getMaxJobsPerQuery() >= 9999 || settings.getMaxJobsPerQuery() <= 0
                ? Integer.MAX_VALUE : settings.getMaxJobsPerQuery();
        List<String> locations = "Custom Cities & States".equals(settings.getLocationScope()) && !settings.getPreferredLocations().isEmpty()
                ? settings.getPreferredLocations().stream().map(locationService::getLocationSearchTerm).toList()
                : List.of("");

        for (String query : settings.getQueries()) {
            for (String loc : locations) {
                checkPause();
                if (!stateHolder.isBotRunning()) return;

                String qEncoded = locationService.encodeQueryForUrl(query, "naukri");
                StringBuilder url = new StringBuilder("https://www.naukri.com/").append(qEncoded).append("-jobs");
                if (!loc.isBlank()) {
                    url.append("-in-").append(loc.toLowerCase().replace(" ", "-"));
                }
                url.append("?src=discovery");
                if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=0");
                else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=3");
                else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&experience=7");

                if ("Remote".equalsIgnoreCase(settings.getLocationType())) url.append("&workMode=3");
                else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) url.append("&workMode=2");

                botLogService.info("NAUKRI", "Searching '" + query + "' in '" + (loc.isBlank() ? "Entire Country" : loc) + "'...");
                try {
                    browserManager.gotoWithRetry(page, url.toString(), 2);
                    PlaywrightBrowserManager.sleepSeconds(5);
                } catch (Exception e) {
                    continue;
                }

                List<Locator> cards = page.locator("div.srp-jobtuple, article.jobTuple, div.cust-job-tuple").all();
                botLogService.info("NAUKRI", "Found " + cards.size() + " listings.");

                int count = 0;
                for (Locator card : cards) {
                    checkPause();
                    if (!stateHolder.isBotRunning() || count >= maxJobs) break;

                    Locator titleEl = card.locator("a.title, a.job-title");
                    if (titleEl.count() == 0) continue;
                    String title = titleEl.innerText().trim();
                    String href = titleEl.getAttribute("href");
                    if (href == null || href.isBlank() || jobApplicationService.isAlreadySeen(href)) continue;
                    count++;

                    Locator compEl = card.locator("a.comp-name, .companyName");
                    String company = compEl.count() > 0 ? compEl.innerText().trim() : "Unknown Company";

                    Page descPage = context.newPage();
                    try {
                        browserManager.gotoWithRetry(descPage, href, 2);
                        PlaywrightBrowserManager.sleepSeconds(3);
                        Locator descEl = descPage.locator(".job-desc, .jd-header-title, #jobDescriptionText");
                        String descText = descEl.count() > 0 ? descEl.first().innerText() : "";
                        extractFullPageContacts(descPage, company, title, "Naukri", href);
                        processJobEvaluation(title, company, href, descText, "Naukri", descPage, context);
                    } catch (Exception e) {
                        botLogService.warn("NAUKRI", "Inspection error: " + e.getMessage());
                    } finally {
                        descPage.close();
                    }
                    browserManager.sleepWhileRunning(ThreadLocalRandom.current().nextInt(3, 8));
                }
            }
        }
    }

    public void runLinkedInLoop(Page page, BrowserContext context) {
        SearchSettings settings = configurationService.getOrCreateSettings();
        int maxJobs = settings.getMaxJobsPerQuery() >= 9999 || settings.getMaxJobsPerQuery() <= 0
                ? Integer.MAX_VALUE : settings.getMaxJobsPerQuery();
        List<String> locations = "Entire Country".equals(settings.getLocationScope()) || settings.getPreferredLocations().isEmpty()
                ? List.of("") : settings.getPreferredLocations();

        for (String query : settings.getQueries()) {
            for (String loc : locations) {
                checkPause();
                if (!stateHolder.isBotRunning()) return;

                String qEncoded = locationService.encodeQueryForUrl(query, "linkedin");
                StringBuilder url = new StringBuilder("https://www.linkedin.com/jobs/search/?keywords=").append(qEncoded);
                if (!loc.isBlank()) {
                    url.append("&location=").append(locationService.getLocationSearchTerm(loc).replace(" ", "%20"));
                } else {
                    url.append("&location=India");
                }
                url.append("&f_TPR=r86400");
                if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=1%2C2");
                else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=3");
                else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) url.append("&f_E=4%2C5");

                if ("Full-time".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=F");
                else if ("Internship".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=I");
                else if ("Contract".equalsIgnoreCase(settings.getJobType())) url.append("&f_JT=C");

                if ("Remote".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=2");
                else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=3");
                else if ("On-site".equalsIgnoreCase(settings.getLocationType())) url.append("&f_WT=1");

                botLogService.info("LINKEDIN", "Searching '" + query + "'...");
                try {
                    browserManager.gotoWithRetry(page, url.toString(), 2);
                    PlaywrightBrowserManager.sleepSeconds(5);
                    for (int s = 1; s <= 3; s++) {
                        page.evaluate("document.querySelector('.jobs-search-results-list')?.scrollTo(0, " + (s * 800) + ")");
                        PlaywrightBrowserManager.sleepSeconds(1);
                    }
                } catch (Exception e) {
                    continue;
                }

                List<Locator> cards = page.locator("li.jobs-search-results__list-item, div.job-card-container, li.scaffold-layout__list-item").all();
                botLogService.info("LINKEDIN", "Found " + cards.size() + " listings.");

                int count = 0;
                for (Locator card : cards) {
                    checkPause();
                    if (!stateHolder.isBotRunning() || count >= maxJobs) break;

                    try {
                        card.click();
                        PlaywrightBrowserManager.sleepSeconds(2);
                        Locator titleEl = card.locator("a.job-card-list__title, .artdeco-entity-lockup__title a, a.job-card-container__link, a[data-control-id]");
                        if (titleEl.count() == 0) continue;

                        String title = titleEl.first().innerText().trim();
                        String href = titleEl.first().getAttribute("href");
                        if (href == null || href.isBlank()) continue;
                        if (href.startsWith("/")) href = "https://www.linkedin.com" + href;
                        if (href.contains("?")) href = href.substring(0, href.indexOf('?'));

                        if (jobApplicationService.isAlreadySeen(href)) continue;
                        count++;

                        Locator compEl = card.locator(".job-card-container__primary-description, .artdeco-entity-lockup__subtitle, .job-card-container__company-name");
                        String company = compEl.count() > 0 ? compEl.first().innerText().trim().split("\\R")[0] : "Unknown Company";

                        Page descPage = context.newPage();
                        try {
                            browserManager.gotoWithRetry(descPage, href, 2);
                            PlaywrightBrowserManager.sleepSeconds(3);
                            Locator descEl = descPage.locator(".jobs-description__content, .jobs-box__html-content, #job-details, .jobs-description, div[class*='description']");
                            String descText = descEl.count() > 0 ? descEl.first().innerText() : "";
                            extractFullPageContacts(descPage, company, title, "LinkedIn", href);
                            processJobEvaluation(title, company, href, descText, "LinkedIn", descPage, context);
                        } finally {
                            descPage.close();
                        }
                    } catch (Exception e) {
                        botLogService.warn("LINKEDIN", "Card processing error: " + e.getMessage());
                    }
                    browserManager.sleepWhileRunning(ThreadLocalRandom.current().nextInt(3, 6));
                }
            }
        }
    }

    public void runInternetScannerLoop(BrowserContext context) {
        botLogService.info("WEBSCAN", "Initializing Rapid Web Career Page Scanner...");
        SearchSettings settings = configurationService.getOrCreateSettings();

        for (String query : settings.getQueries()) {
            checkPause();
            if (!stateHolder.isBotRunning()) return;

            List<JobScraperService.ScrapedJobResult> scraped = jobScraperService.fastScrapeJobs(query, "India", 10);
            for (JobScraperService.ScrapedJobResult item : scraped) {
                checkPause();
                if (!stateHolder.isBotRunning()) return;
                if (jobApplicationService.isAlreadySeen(item.url())) continue;

                Page webPage = context.newPage();
                try {
                    processJobEvaluation(item.title(), item.company(), item.url(), item.description(), "Web Search", webPage, context);
                } catch (Exception e) {
                    botLogService.warn("WEBSCAN", "Evaluation notice: " + e.getMessage());
                } finally {
                    webPage.close();
                }
                humanDelay();
            }
        }
    }

    private void extractFullPageContacts(Page page, String company, String title, String platform, String href) {
        try {
            String bodyText = page.innerText("body");
            contactExtractorService.extractAndSave(company, title, platform, href, bodyText);
        } catch (Exception ignored) {
        }
    }

    private void waitForManualSubmission(Page page, boolean hasDoubts) {
        int waitSeconds = hasDoubts ? 120 : 60;
        botLogService.info("AUTOFILL", "Waiting up to " + waitSeconds + "s for form completion...");
        int checks = waitSeconds / 3;
        for (int i = 0; i < checks; i++) {
            checkPause();
            if (!stateHolder.isBotRunning() || page.isClosed()) break;
            try {
                if (page.locator("button:has-text('Submit'), button:has-text('Send application')").count() == 0) {
                    break;
                }
            } catch (Exception ignored) {
            }
            browserManager.sleepWhileRunning(3);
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
