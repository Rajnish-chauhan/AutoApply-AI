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
import java.util.List;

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

        BrowserType.LaunchPersistentContextOptions opts = new BrowserType.LaunchPersistentContextOptions()
                .setHeadless(false)
                .setIgnoreDefaultArgs(List.of("--enable-automation"));

        if (withRemoteDebug) {
            opts.setArgs(List.of(
                    "--remote-debugging-port=9222",
                    "--disable-blink-features=AutomationControlled"
            ));
        } else {
            opts.setArgs(List.of("--disable-blink-features=AutomationControlled"));
        }

        Path edgePath = resolveEdgeExecutablePath();
        if (edgePath != null) {
            opts.setExecutablePath(edgePath);
        }

        return playwright.chromium().launchPersistentContext(browserProfileDir, opts);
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

    public void gotoWithRetry(Page page, String url, int retries) {
        for (int attempt = 0; attempt <= retries; attempt++) {
            try {
                page.navigate(url, new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                        .setTimeout(30000));
                return;
            } catch (Exception e) {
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

    public void verifyIndeedAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking Indeed login status...");
            gotoWithRetry(page, "https://in.indeed.com/", 2);
            sleepSeconds(3);

            Locator signinBtn = page.locator("a:has-text('Sign in')");
            if (signinBtn.count() > 0) {
                botLogService.warn("AUTH", "ACTION REQUIRED: Please sign in to Indeed in the browser window.");
                while (stateHolder.isBotRunning() && !page.isClosed()) {
                    if (page.url().contains("secure.indeed.com") || page.locator("a:has-text('Sign in')").count() > 0) {
                        sleepWhileRunning(2);
                        continue;
                    }
                    break;
                }
                if (stateHolder.isBotRunning()) {
                    botLogService.info("AUTH", "Indeed login detected! Continuing...");
                }
            } else {
                botLogService.info("AUTH", "Already logged in to Indeed.");
            }
        } catch (Exception e) {
            botLogService.warn("AUTH", "Indeed auth verification failed: " + e.getMessage());
        }
    }

    public void verifyNaukriAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking Naukri login status...");
            gotoWithRetry(page, "https://www.naukri.com/", 2);
            sleepSeconds(3);

            Locator loginBtn = page.locator("a#login_Layer");
            if (loginBtn.count() > 0) {
                ConfigurationService.DecryptedCredential cred = configurationService.getCredential(ConfigurationService.CRED_NAUKRI);
                if (!cred.username().isBlank() && !cred.secret().isBlank()) {
                    botLogService.info("AUTH", "Attempting automatic login to Naukri...");
                    try {
                        loginBtn.click();
                        sleepSeconds(2);
                        page.locator("input[placeholder='Enter your active Email ID / Username']").fill(cred.username());
                        page.locator("input[placeholder='Enter your password']").fill(cred.secret());
                        page.locator("button[type='submit']").click();
                        sleepSeconds(5);
                    } catch (Exception e) {
                        botLogService.warn("AUTH", "Naukri auto-login failed: " + e.getMessage());
                    }
                }

                if (page.locator("a#login_Layer").count() > 0) {
                    botLogService.warn("AUTH", "ACTION REQUIRED: Please log in to Naukri in the browser window.");
                    while (stateHolder.isBotRunning() && !page.isClosed()) {
                        if (page.url().contains("nlogin/login") || page.locator("a#login_Layer").count() > 0) {
                            sleepWhileRunning(2);
                            continue;
                        }
                        break;
                    }
                    if (stateHolder.isBotRunning()) {
                        botLogService.info("AUTH", "Naukri login detected! Continuing...");
                    }
                }
            } else {
                botLogService.info("AUTH", "Already logged in to Naukri.");
            }
        } catch (Exception e) {
            botLogService.warn("AUTH", "Naukri auth verification failed: " + e.getMessage());
        }
    }

    public void verifyLinkedInAuth(Page page) {
        try {
            botLogService.info("AUTH", "Checking LinkedIn login status...");
            gotoWithRetry(page, "https://www.linkedin.com/feed/", 2);
            sleepSeconds(3);

            if (!page.url().contains("feed")) {
                ConfigurationService.DecryptedCredential cred = configurationService.getCredential(ConfigurationService.CRED_LINKEDIN);
                if (!cred.username().isBlank() && !cred.secret().isBlank()) {
                    botLogService.info("AUTH", "Attempting automatic login to LinkedIn...");
                    try {
                        gotoWithRetry(page, "https://www.linkedin.com/login", 2);
                        sleepSeconds(2);

                        Locator userInput = page.locator("#username").count() > 0
                                ? page.locator("#username")
                                : page.locator("#session_key");
                        Locator passInput = page.locator("#password").count() > 0
                                ? page.locator("#password")
                                : page.locator("#session_password");

                        if (userInput.count() > 0 && passInput.count() > 0) {
                            userInput.fill(cred.username());
                            passInput.fill(cred.secret());
                            page.locator("button[type='submit'], button:has-text('Sign in')").first().click();
                            sleepSeconds(5);
                        }
                    } catch (Exception e) {
                        botLogService.warn("AUTH", "LinkedIn auto-login failed: " + e.getMessage());
                    }
                }

                if (!page.url().contains("feed")) {
                    botLogService.warn("AUTH", "ACTION REQUIRED: Please log in to LinkedIn in the browser window.");
                    while (stateHolder.isBotRunning() && !page.isClosed()) {
                        if (!page.url().contains("feed")) {
                            sleepWhileRunning(2);
                        } else {
                            break;
                        }
                    }
                    if (stateHolder.isBotRunning()) {
                        botLogService.info("AUTH", "LinkedIn login detected! Continuing...");
                    }
                }
            } else {
                botLogService.info("AUTH", "Already logged in to LinkedIn.");
            }
        } catch (Exception e) {
            botLogService.warn("AUTH", "LinkedIn auth verification failed: " + e.getMessage());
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

    public static void sleepSeconds(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
