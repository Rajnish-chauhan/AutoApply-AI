package com.autoapply.automation;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlaywrightBrowserManagerTest {

    @Mock
    private ConfigurationService configurationService;
    @Mock
    private BotLogService botLogService;

    private BotStateHolder stateHolder;
    private PlaywrightBrowserManager browserManager;

    @BeforeEach
    void setUp() {
        stateHolder = new BotStateHolder();
        stateHolder.setBotRunning(true);
        browserManager = new PlaywrightBrowserManager(
                configurationService,
                botLogService,
                stateHolder,
                "target/test-browser-profile");
    }

    @Test
    void verifyIndeedAuthReturnsFalseImmediatelyWhenSignInRequired() {
        Page page = mockPage("https://secure.indeed.com/auth", "Please sign in to Indeed", 1);

        boolean ready = browserManager.verifyIndeedAuth(page);

        assertFalse(ready, "Signed-out Indeed should immediately return false without blocking");
        verify(botLogService).warn(eq("AUTH"), contains("skipping Indeed"));
    }

    @Test
    void verifyNaukriAuthReturnsFalseWithoutBlockingWhenLoginRequiredAndNoCredentials() {
        when(configurationService.getCredential(ConfigurationService.CRED_NAUKRI))
                .thenReturn(new ConfigurationService.DecryptedCredential(ConfigurationService.CRED_NAUKRI, "", "", "", null, false));
        Page page = mockPage("https://www.naukri.com/nlogin/login", "Login to Naukri", 1);

        boolean ready = browserManager.verifyNaukriAuth(page);

        assertFalse(ready, "Signed-out Naukri without credentials should return false immediately");
        verify(botLogService).warn(eq("AUTH"), contains("skipping Naukri"));
    }

    @Test
    void verifyLinkedInAuthReturnsTrueWhenFeedIsLoadedCleanly() {
        Page page = mockPage("https://www.linkedin.com/feed/", "Welcome back to your professional feed", 0);

        boolean ready = browserManager.verifyLinkedInAuth(page);

        assertTrue(ready, "Authenticated LinkedIn feed without gates should return true");
    }

    @Test
    void detectsCheckpointAndHumanVerificationGatesSafely() {
        Page checkpointPage = mockPage("https://www.linkedin.com/checkpoint/challenge/123", "Security Verification", 0);
        Page normalPage = mockPage("https://www.naukri.com/java-developer-jobs", "Java Developer Openings", 0);

        assertTrue(PlaywrightBrowserManager.isHumanGatePresent(checkpointPage));
        assertFalse(PlaywrightBrowserManager.isHumanGatePresent(normalPage));
    }

    @Test
    void detectsAccountCreationRequirementSeparatelyFromOpenForms() {
        Page signupPage = mockPage("https://careers.acme.com/signup", "Create an account to apply", 0);
        Page openFormPage = mockPage("https://boards.greenhouse.io/acme/jobs/123", "Apply for Java Developer", 0);

        assertTrue(PlaywrightBrowserManager.isAccountCreationOrLoginRequired(signupPage));
        assertFalse(PlaywrightBrowserManager.isAccountCreationOrLoginRequired(openFormPage));
    }

    @Test
    void enforceMaxTabsClosesExcessTabsWhilePreservingPrimaryTabs() {
        BrowserContext ctx = mock(BrowserContext.class);
        Page tab1 = mockPage("https://linkedin.com/jobs", "Search", 0);
        Page tab2 = mockPage("https://linkedin.com/jobs/view/1", "Job", 0);
        Page stray1 = mockPage("https://example.com/ad", "Ad", 0);
        Page stray2 = mockPage("https://example.com/popup", "Popup", 0);

        List<Page> active = new ArrayList<>(List.of(tab1, tab2, stray1, stray2));
        when(ctx.pages()).thenAnswer(inv -> active);
        doAnswer(inv -> {
            active.remove(stray1);
            return null;
        }).when(stray1).close();
        doAnswer(inv -> {
            active.remove(stray2);
            return null;
        }).when(stray2).close();

        browserManager.enforceMaxTabs(ctx, 2, tab1, tab2);

        verify(stray1).close();
        verify(stray2).close();
        verify(tab1, never()).close();
        verify(tab2, never()).close();
    }

    @Test
    void profileLockPreventsConcurrentEdgeProfileCollisionsAcrossThreads() throws Exception {
        assertTrue(browserManager.tryAcquireProfileLock());
        java.util.concurrent.atomic.AtomicBoolean secondThreadAcquired = new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread t = new Thread(() -> secondThreadAcquired.set(browserManager.tryAcquireProfileLock()));
        t.start();
        t.join();
        assertFalse(secondThreadAcquired.get(), "Second thread must not acquire Edge profile lock while held");

        browserManager.releaseProfileLock();
        java.util.concurrent.atomic.AtomicBoolean reacquired = new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread t2 = new Thread(() -> {
            if (browserManager.tryAcquireProfileLock()) {
                reacquired.set(true);
                browserManager.releaseProfileLock();
            }
        });
        t2.start();
        t2.join();
        assertTrue(reacquired.get(), "Released Edge profile lock should be cleanly acquirable");
    }

    @Test
    void persistentLaunchOptionsExcludeUnsupportedBlinkFlagAndSandboxDisabledArgs() {
        var withDebug = browserManager.buildPersistentContextOptions(true);
        var withoutDebug = browserManager.buildPersistentContextOptions(false);

        assertNotNull(withDebug.args);
        assertTrue(withDebug.args.contains("--remote-debugging-port=9222"));
        assertFalse(withDebug.args.stream().anyMatch(a -> a.contains("disable-blink-features")));
        assertFalse(withDebug.args.stream().anyMatch(a -> a.contains("no-sandbox")));
        assertTrue(Boolean.TRUE.equals(withDebug.chromiumSandbox));
        assertNotNull(withDebug.ignoreDefaultArgs);
        assertTrue(withDebug.ignoreDefaultArgs.contains("--enable-automation"));

        assertTrue(withoutDebug.args == null || withoutDebug.args.isEmpty());
    }

    @Test
    void gotoWithRetryDoesNotReloadWhenRedirectSettledOnTargetHost() {
        Page page = mock(Page.class);
        when(page.isClosed()).thenReturn(false);
        when(page.url()).thenReturn("https://in.indeed.com/jobs?q=java");
        when(page.navigate(anyString(), any()))
                .thenThrow(new RuntimeException("net::ERR_ABORTED at https://in.indeed.com/jobs?q=java"));

        browserManager.gotoWithRetry(page, "https://in.indeed.com/jobs?q=java", 2);

        verify(page, times(1)).navigate(anyString(), any());
    }

    private Page mockPage(String url, String bodyText, int locatorCount) {
        Page page = mock(Page.class);
        Locator emptyOrPopulated = mock(Locator.class);
        lenient().when(emptyOrPopulated.count()).thenReturn(locatorCount);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn(url);
        lenient().when(page.innerText("body")).thenReturn(bodyText);
        lenient().when(page.locator(anyString())).thenAnswer(inv -> {
            String sel = inv.getArgument(0, String.class);
            if (sel.contains("recaptcha") || sel.contains("turnstile") || sel.contains("hcaptcha") || sel.contains("captcha")) {
                Locator zero = mock(Locator.class);
                lenient().when(zero.count()).thenReturn(0);
                return zero;
            }
            return emptyOrPopulated;
        });
        lenient().when(page.navigate(anyString(), any())).thenReturn(null);
        return page;
    }
}
