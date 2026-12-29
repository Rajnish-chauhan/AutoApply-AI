package com.autoapply.automation;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Manages persistent Microsoft Edge / Chromium Playwright contexts,
 * resilient navigation retries, and platform login verification.
 */
@Component
public class PlaywrightBrowserManager {

    private final ConfigurationService configurationService;
    private final BotLogService botLogService;
    private final BotStateHolder stateHolder;
    private final Path browserProfileDir;
    private final ReentrantLock profileLock = new ReentrantLock(true);

    public PlaywrightBrowserManager(
            ConfigurationService configurationService,
            BotLogService botLogService,
            BotStateHolder stateHolder,
            @Value("${autoapply.storage.browser-profile-dir:${user.home}/edge-debug-profile}") String browserProfileDir) {
        this.configurationService = configurationService;
        this.botLogService = botLogService;
        this.stateHolder = stateHolder;
        this.browserProfileDir = Paths.get(browserProfileDir).toAbsolutePath().normalize();
    }

    public BrowserContext launchPersistentContext(Playwright playwright, boolean withRemoteDebug) {
        try {
            Files.createDirectories(browserProfileDir);
        } catch (Exception ignored) {
        }

        BrowserType.LaunchPersistentContextOptions opts = buildPersistentContextOptions(withRemoteDebug);

        BrowserContext ctx = playwright.chromium().launchPersistentContext(browserProfileDir, opts);
        try {
            ctx.addInitScript(
                    "try { const np = Object.getPrototypeOf(navigator); if (np) { Object.defineProperty(np, 'webdriver', { get: () => undefined, configurable: true }); } } catch (e) {}" +
                            "try { Object.defineProperty(navigator, 'webdriver', { get: () => undefined, configurable: true }); } catch (e) {}" +
                            "window.chrome = window.chrome || { runtime: {} };"
            );
        } catch (Exception ignored) {
        }
        return ctx;
    }

    BrowserType.LaunchPersistentContextOptions buildPersistentContextOptions(boolean withRemoteDebug) {
        BrowserType.LaunchPersistentContextOptions opts = new BrowserType.LaunchPersistentContextOptions()
                .setHeadless(false)
                .setChromiumSandbox(true)
                .setIgnoreDefaultArgs(List.of("--enable-automation", "--no-sandbox"));

        if (withRemoteDebug) {
            opts.setArgs(List.of("--remote-debugging-port=9222"));
        }

        Path edgePath = resolveEdgeExecutablePath();
        if (edgePath != null) {
            opts.setExecutablePath(edgePath);
        }
        return opts;
    }

    public boolean tryAcquireProfileLock() {
        return profileLock.tryLock();
    }

    public void acquireProfileLockInterruptibly() throws InterruptedException {
        profileLock.lockInterruptibly();
    }

    public void releaseProfileLock() {
        if (profileLock.isHeldByCurrentThread()) {
            profileLock.unlock();
        }
    }

    public boolean isRealBrowserPage(Page page) {
        if (page == null || page.isClosed()) {
            return false;
        }
        try {
            return page.context() != null;
        } catch (Exception e) {
            return false;
        }
    }

    public void humanReadAndScroll(Page page) {
        if (!isRealBrowserPage(page)) {
            return;
        }
        try {
            int steps = ThreadLocalRandom.current().nextInt(1, 3);
            for (int i = 0; i < steps; i++) {
                if (page.isClosed() || !stateHolder.isBotRunning()) {
                    return;
                }
                int deltaY = ThreadLocalRandom.current().nextInt(180, 380);
                page.evaluate("dy => window.scrollBy({ top: dy, behavior: 'smooth' })", deltaY);
                Thread.sleep(ThreadLocalRandom.current().nextInt(900, 1700));
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
        }
    }

    public void humanMicroPause(Page page, int minMs, int maxMs) {
        if (!isRealBrowserPage(page)) {
            return;
        }
        try {
            int lo = Math.max(50, minMs);
            int hi = Math.max(lo + 1, maxMs);
            Thread.sleep(ThreadLocalRandom.current().nextInt(lo, hi));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    public Path resolveEdgeExecutablePath() {
        List<String> candidates = List.of(
                "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
                "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
                System.getenv("LOCALAPPDATA") != null
                        ? System.getenv("LOCALAPPDATA") + "\\Microsoft\\Edge\\Application\\msedge.exe"
                        : "",
                "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
                "/usr/bin/microsoft-edge"
        );
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                Path p = Paths.get(c);
                if (Files.exists(p)) {
                    return p;
                }
            }
        }
        return null;
    }

    public Page ensureLivePage(BrowserContext context, Page candidate) {
        if (candidate != null && !candidate.isClosed()) {
            return candidate;
        }
        if (context == null) {
            throw new IllegalStateException("Browser context is null");
        }
        for (Page existing : context.pages()) {
            if (existing != null && !existing.isClosed()) {
                return existing;
            }
        }
        return context.newPage();
    }

    public void gotoWithRetry(Page page, String url, int retries) {
        for (int attempt = 0; attempt <= retries; attempt++) {
            try {
                if (page == null || page.isClosed()) {
                    throw new IllegalStateException("Target page is closed before navigation");
                }
                page.navigate(url, new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                        .setTimeout(30000));
                return;
            } catch (Exception e) {
                if (page == null || page.isClosed()) {
                    throw e;
                }
                if (isNavigationSettledOnTarget(page, url, e)) {
                    try {
                        page.waitForLoadState(com.microsoft.playwright.options.LoadState.DOMCONTENTLOADED);
                    } catch (Exception ignored) {
                    }
                    return;
                }
                if (attempt < retries) {
                    botLogService.warn("BROWSER", "Navigation to " + url + " failed: " + e.getMessage() + ". Retrying...");
                    sleepSeconds(3);
                } else {
                    botLogService.error("BROWSER", "Navigation to " + url + " failed after retries: " + e.getMessage());
                    throw e;
                }
            }
        }
    }

    private boolean isNavigationSettledOnTarget(Page page, String targetUrl, Exception e) {
        if (page == null || page.isClosed() || targetUrl == null || e == null) {
            return false;
        }
        String msg = e.getMessage() != null ? e.getMessage() : "";
        if (!msg.contains("ERR_ABORTED") && !msg.contains("Timeout")) {
            return false;
        }
        String currentUrl = safeUrl(page);
        if (!currentUrl.startsWith("http")) {
            return false;
        }
        try {
            java.net.URI targetUri = java.net.URI.create(targetUrl);
            java.net.URI currentUri = java.net.URI.create(currentUrl);
            String targetHost = targetUri.getHost() != null ? targetUri.getHost().toLowerCase() : "";
            String currentHost = currentUri.getHost() != null ? currentUri.getHost().toLowerCase() : "";
            if (targetHost.isBlank() || currentHost.isBlank()) {
                return false;
            }
            return currentHost.equals(targetHost) || currentHost.endsWith("." + targetHost) || targetHost.endsWith("." + currentHost);
        } catch (Exception ignored) {
            return false;
        }
    }

    public boolean verifyIndeedAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking Indeed login status...");
            gotoWithRetry(page, "https://in.indeed.com/", 2);
            sleepSeconds(3);

            if (hasHumanVerificationGate(page) || isPlatformSignedOut(page, "Indeed")) {
                botLogService.warn("AUTH", "Indeed requires manual sign-in or verification — skipping Indeed and continuing with other platforms.");
                return false;
            }
            botLogService.info("AUTH", "Already logged in to Indeed.");
            return true;
        } catch (Exception e) {
            botLogService.warn("AUTH", "Indeed auth verification failed (" + e.getMessage() + ") — skipping Indeed.");
            return false;
        }
    }

    public boolean verifyNaukriAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking Naukri login status...");
            gotoWithRetry(page, "https://www.naukri.com/", 2);
            sleepSeconds(3);

            if (isPlatformSignedOut(page, "Naukri") && !hasHumanVerificationGate(page)) {
                ConfigurationService.DecryptedCredential cred = configurationService.getCredential(ConfigurationService.CRED_NAUKRI);
                if (!cred.username().isBlank() && !cred.secret().isBlank()) {
                    botLogService.info("AUTH", "Attempting automatic login to Naukri...");
                    try {
                        Locator loginBtn = page.locator("a#login_Layer");
                        if (loginBtn != null && loginBtn.count() > 0) {
                            loginBtn.first().click();
                            sleepSeconds(2);
                            page.locator("input[placeholder='Enter your active Email ID / Username']").fill(cred.username());
                            page.locator("input[placeholder='Enter your password']").fill(cred.secret());
                            page.locator("button[type='submit']").click();
                            sleepSeconds(5);
                        }
                    } catch (Exception e) {
                        botLogService.warn("AUTH", "Naukri auto-login failed: " + e.getMessage());
                    }
                }
            }

            if (hasHumanVerificationGate(page) || isPlatformSignedOut(page, "Naukri")) {
                botLogService.warn("AUTH", "Naukri requires manual sign-in or verification — skipping Naukri and continuing with other platforms.");
                return false;
            }
            botLogService.info("AUTH", "Already logged in to Naukri.");
            return true;
        } catch (Exception e) {
            botLogService.warn("AUTH", "Naukri auth verification failed (" + e.getMessage() + ") — skipping Naukri.");
            return false;
        }
    }

    public boolean verifyLinkedInAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking LinkedIn login status...");
            gotoWithRetry(page, "https://www.linkedin.com/feed/", 2);
            sleepSeconds(3);

            if (isPlatformSignedOut(page, "LinkedIn") && !hasHumanVerificationGate(page)) {
                ConfigurationService.DecryptedCredential cred = configurationService.getCredential(ConfigurationService.CRED_LINKEDIN);
                if (!cred.username().isBlank() && !cred.secret().isBlank()) {
                    botLogService.info("AUTH", "Attempting automatic login to LinkedIn...");
                    try {
                        gotoWithRetry(page, "https://www.linkedin.com/login", 2);
                        sleepSeconds(2);

                        Locator userInput = hasAnyLocator(page, "#username")
                                ? page.locator("#username")
                                : page.locator("#session_key");
                        Locator passInput = hasAnyLocator(page, "#password")
                                ? page.locator("#password")
                                : page.locator("#session_password");

                        if (userInput != null && passInput != null && userInput.count() > 0 && passInput.count() > 0) {
                            userInput.first().fill(cred.username());
                            passInput.first().fill(cred.secret());
                            page.locator("button[type='submit'], button:has-text('Sign in')").first().click();
                            sleepSeconds(5);
                        }
                    } catch (Exception e) {
                        botLogService.warn("AUTH", "LinkedIn auto-login failed: " + e.getMessage());
                    }
                }
            }

            if (hasHumanVerificationGate(page) || isPlatformSignedOut(page, "LinkedIn")) {
                botLogService.warn("AUTH", "LinkedIn requires manual sign-in or verification — skipping LinkedIn and continuing with other platforms.");
                return false;
            }
            botLogService.info("AUTH", "Already logged in to LinkedIn.");
            return true;
        } catch (Exception e) {
            botLogService.warn("AUTH", "LinkedIn auth verification failed (" + e.getMessage() + ") — skipping LinkedIn.");
            return false;
        }
    }

    public boolean hasHumanVerificationGate(Page page) {
        return isHumanGatePresent(page);
    }

    public static boolean isHumanGatePresent(Page page) {
        if (page == null || page.isClosed()) {
            return false;
        }
        String url = safeUrl(page);
        if (url.contains("checkpoint")
                || url.contains("challenge")
                || url.contains("/captcha")
                || url.contains("authwall")
                || url.contains("/uas/login")
                || url.contains("secure.indeed.com/auth")
                || url.contains("/account/login")) {
            return true;
        }
        if (hasAnyLocator(page,
                "iframe[src*='recaptcha'], iframe[src*='hcaptcha'], iframe[src*='turnstile'], "
                        + "iframe[src*='arkoselabs'], #challenge-running, [data-testid*='captcha']")) {
            return true;
        }
        try {
            String body = page.innerText("body");
            if (body != null) {
                String sample = body.substring(0, Math.min(body.length(), 2500)).toLowerCase();
                return sample.contains("verify you are human")
                        || sample.contains("security verification")
                        || sample.contains("complete the security check")
                        || sample.contains("additional verification required")
                        || sample.contains("enter verification code")
                        || sample.contains("enter otp")
                        || sample.contains("two-step verification")
                        || sample.contains("unusual traffic");
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static boolean isPlatformSignedOut(Page page, String platform) {
        if (page == null || page.isClosed() || platform == null) {
            return false;
        }
        String url = safeUrl(page);
        if ("Indeed".equalsIgnoreCase(platform)) {
            return url.contains("secure.indeed.com")
                    || url.contains("/account/login")
                    || hasAnyLocator(page, "a:has-text('Sign in'), button:has-text('Sign in')");
        }
        if ("Naukri".equalsIgnoreCase(platform)) {
            return url.contains("nlogin/login")
                    || hasAnyLocator(page, "a#login_Layer");
        }
        if ("LinkedIn".equalsIgnoreCase(platform)) {
            return url.contains("/login")
                    || url.contains("/checkpoint")
                    || url.contains("authwall")
                    || hasAnyLocator(page, "#username:visible, #session_key:visible")
                    || (!url.contains("/feed") && !url.contains("/jobs"));
        }
        return false;
    }

    public static boolean isAccountCreationOrLoginRequired(Page page) {
        if (page == null || page.isClosed()) {
            return false;
        }
        String url = safeUrl(page);
        if (url.contains("/login")
                || url.contains("/signin")
                || url.contains("/sign-in")
                || url.contains("/signup")
                || url.contains("/sign-up")
                || url.contains("/register")
                || url.contains("/create-account")
                || url.contains("/account/login")) {
            return true;
        }
        try {
            // If direct anonymous application inputs, Apply-now submit controls, or Guest Apply actions exist,
            // it does not force account creation.
            boolean hasDirectOrGuestPath = hasAnyLocator(page,
                    "main form input[type='email']:visible, form input[type='file'], " +
                            "button:visible:has-text('Submit application'), button:visible:has-text('Submit Application'), " +
                            "a:visible:has-text('Continue as Guest'), button:visible:has-text('Continue as Guest'), " +
                            "a:visible:has-text('Apply as Guest'), button:visible:has-text('Apply as Guest'), " +
                            "a:visible:has-text('Continue without signing in'), button:visible:has-text('Continue without signing in'), " +
                            "a:visible:has-text('Apply Manually'), button:visible:has-text('Apply Manually')");
            if (hasDirectOrGuestPath) {
                return false;
            }
            if (hasAnyLocator(page, "input[type='password']:visible")) {
                return true;
            }
            Locator scope = page.locator("main:visible, [role='dialog']:visible, dialog:visible");
            String body = scope.count() > 0 ? scope.first().innerText() : page.innerText("body");
            if (body != null) {
                String sample = body.substring(0, Math.min(body.length(), 3000)).toLowerCase();
                return sample.contains("create an account")
                        || sample.contains("create your account")
                        || sample.contains("sign in to apply")
                        || sample.contains("log in to apply")
                        || sample.contains("register to apply")
                        || sample.contains("sign up to apply")
                        || sample.contains("already have an account")
                        || sample.contains("new user? register");
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public void enforceMaxTabs(BrowserContext context, int maxTabs, Page... preferredKeep) {
        if (context == null) {
            return;
        }
        try {
            java.util.Set<Page> keepSet = new java.util.HashSet<>();
            if (preferredKeep != null) {
                for (Page p : preferredKeep) {
                    if (p != null && !p.isClosed()) {
                        keepSet.add(p);
                    }
                }
            }
            List<Page> openPages = new ArrayList<>(context.pages());
            if (openPages.size() <= Math.max(1, maxTabs)) {
                return;
            }
            // First close pages not explicitly in preferredKeep from newest/stray backwards
            for (int i = openPages.size() - 1; i >= 0 && countOpenPages(context) > Math.max(1, maxTabs); i--) {
                Page candidate = openPages.get(i);
                if (candidate != null && !candidate.isClosed() && !keepSet.contains(candidate)) {
                    try {
                        candidate.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    public void closeAllTabsCleanly(BrowserContext context) {
        if (context == null) {
            return;
        }
        try {
            List<Page> pages = new ArrayList<>(context.pages());
            for (int i = pages.size() - 1; i >= 0; i--) {
                Page p = pages.get(i);
                if (p != null && !p.isClosed()) {
                    try {
                        p.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private int countOpenPages(BrowserContext context) {
        int count = 0;
        for (Page p : context.pages()) {
            if (p != null && !p.isClosed()) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasAnyLocator(Page page, String selector) {
        try {
            Locator loc = page.locator(selector);
            return loc != null && loc.count() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static String safeUrl(Page page) {
        try {
            String url = page.url();
            return url != null ? url.toLowerCase() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public void sleepWhileRunning(int seconds) {
        long deadline = System.currentTimeMillis() + Math.max(0, seconds) * 1000L;
        while (stateHolder.isBotRunning()) {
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
            if (!stateHolder.isBotRunning() || System.currentTimeMillis() >= deadline) {
                return;
            }
            try {
                Thread.sleep(Math.min(250L, Math.max(1L, deadline - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                Thread.interrupted();
                if (!stateHolder.isBotRunning()) {
                    return;
                }
            }
        }
    }

    public void sleepPauseAware(int seconds) {
        if (stateHolder.isBotRunning()) {
            sleepWhileRunning(seconds);
        } else {
            sleepSeconds(seconds);
        }
    }

    public static void sleepSeconds(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
