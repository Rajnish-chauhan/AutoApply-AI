package com.autoapply.automation;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
