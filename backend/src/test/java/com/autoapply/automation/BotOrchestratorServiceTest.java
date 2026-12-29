package com.autoapply.automation;

import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BotOrchestratorServiceTest {

    @Mock
    private ConfigurationService configurationService;
    @Mock
    private JobApplicationService jobApplicationService;
    @Mock
    private PlaywrightBrowserManager browserManager;
    @Mock
    private PlatformCrawlerService crawlerService;
    @Mock
    private FormAutofillerService autofillerService;
    @Mock
    private BotLogService botLogService;

    private BotStateHolder stateHolder;
    private BotOrchestratorService orchestrator;

    @BeforeEach
    void setUp() {
        stateHolder = new BotStateHolder();
        stateHolder.setBotRunning(true);
        orchestrator = new BotOrchestratorService(
                stateHolder,
                configurationService,
                jobApplicationService,
                browserManager,
                crawlerService,
                autofillerService,
                botLogService);
    }

    @Test
    void preparePlatformPagesSkipsUnauthenticatedPortalsAndKeepsReadyOnes() {
        BrowserContext context = mock(BrowserContext.class);
        Page p1 = mock(Page.class);
        Page p2 = mock(Page.class);
        Page p3 = mock(Page.class);
        when(context.pages()).thenReturn(List.of(p1));
        when(context.newPage()).thenReturn(p2, p3);

        when(browserManager.verifyIndeedAuth(p1)).thenReturn(false);
        when(browserManager.verifyNaukriAuth(p1)).thenReturn(true);
        when(browserManager.verifyLinkedInAuth(p2)).thenReturn(true);

        Map<String, Page> ready = orchestrator.preparePlatformPages(context, List.of("Indeed", "Naukri", "LinkedIn"));

        assertEquals(List.of("Naukri", "LinkedIn"), List.copyOf(ready.keySet()));
        assertFalse(ready.containsKey("Indeed"));
    }

    @Test
    void runsPortalsSequentiallyWithoutTabPingPongAndSkipsBlockedPortal() {
        BrowserContext context = mock(BrowserContext.class);
        Page indeedPage = mock(Page.class);
        Page naukriPage = mock(Page.class);
        Page linkedInPage = mock(Page.class);

        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("Indeed", indeedPage);
        platformPages.put("Naukri", naukriPage);
        platformPages.put("LinkedIn", linkedInPage);

        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("Indeed", "Naukri", "LinkedIn", "Web Search"));
        settings.setQueries(List.of("Java Developer", "Backend Engineer"));
        settings.setMaxJobsPerQuery(4);

        // Indeed hits human gate on first query -> skipped cleanly, immediately moves to Naukri for ALL queries
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(1, 0, true, false));
        when(crawlerService.crawlPlatformQuerySlice("Naukri", naukriPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(4, 4, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Naukri", naukriPage, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(4, 4, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(5, 4, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(3, 3, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 1, 1))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        InOrder order = inOrder(crawlerService);
        order.verify(crawlerService).crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Backend Engineer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Web Search", null, context, "Backend Engineer", 0, 4);

        // Verify Indeed was NOT retried on Query 2 after hitting a human gate
        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("Indeed"), any(), any(), eq("Backend Engineer"), anyInt(), anyInt());
    }

    @Test
    void doesNotStopAfterPageOneWhenListingsWereAlreadySeen() {
        BrowserContext context = mock(BrowserContext.class);
        Page linkedInPage = mock(Page.class);
        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("LinkedIn", linkedInPage);

        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("LinkedIn", "Web Search"));
        settings.setQueries(List.of("Java Developer"));
        settings.setMaxJobsPerQuery(10);

        // Pass 0 (Page 1): 8 listings found, all 8 previously seen -> unseenProcessed = 0
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(8, 0, false, false));
        // Pass 1 (Page 2): fresh unseen Easy Apply listings appear!
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 1, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(5, 2, false, false));
        // Pass 2 (Page 3): 0 listings -> finishes cleanly
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 2, 8))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 10);
        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 1, 10);
        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 2, 8);
    }

    @Test
    void staysOnSamePageUntilAllUnseenCardsAreProcessedBeforeAdvancingPage() {
        BrowserContext context = mock(BrowserContext.class);
        Page linkedInPage = mock(Page.class);
        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("LinkedIn", linkedInPage);

        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("LinkedIn", "Web Search"));
        settings.setQueries(List.of("Java Developer"));
        settings.setMaxJobsPerQuery(4);

        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(50, 2, false, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 2))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(50, 2, false, false, true));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false, true));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4);
        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 2);
        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("LinkedIn"), any(), any(), any(), eq(1), anyInt());
    }

    @Test
    void pauseAndResumeRestoresActiveStatusCleanly() {
        stateHolder.setBotRunning(true);
        stateHolder.setCurrentStatus("Scanning LinkedIn (Java Developer)");

        assertTrue(orchestrator.togglePause());
        assertEquals("Paused", stateHolder.getCurrentStatus());

        assertFalse(orchestrator.togglePause());
        assertEquals("Scanning LinkedIn (Java Developer)", stateHolder.getCurrentStatus());
    }

    @Test
    void resolvesClearStopReasonsForNoJobsAuthGateDailyCapAndCompletion() {
        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("Indeed", "Naukri", "LinkedIn"));
        settings.setDailyApplyCap(25);
        settings.setMaxJobsPerQuery(10);

        Map<String, Page> readyPages = new LinkedHashMap<>();
        readyPages.put("LinkedIn", mock(Page.class));

        BotOrchestratorService.StopOutcome noNewJobs = BotOrchestratorService.resolveStopOutcome(
                settings,
                readyPages,
                new BotOrchestratorService.RunSummary(false, false, false, 18, 0, java.util.Set.of()),
                0);
        assertEquals("no_jobs", noNewJobs.category());
        assertTrue(noNewJobs.reason().contains("18 listings, all were already seen"));
        assertTrue(noNewJobs.reason().contains("Indeed, Naukri"));

        BotOrchestratorService.StopOutcome allAuthBlocked = BotOrchestratorService.resolveStopOutcome(
                settings,
                Map.of(),
                new BotOrchestratorService.RunSummary(false, false, false, 0, 0, java.util.Set.of("LinkedIn")),
                0);
        assertEquals("auth_required", allAuthBlocked.category());
        assertTrue(allAuthBlocked.reason().contains("require sign-in"));

        BotOrchestratorService.StopOutcome capHit = BotOrchestratorService.resolveStopOutcome(
                settings,
                readyPages,
                new BotOrchestratorService.RunSummary(false, true, false, 10, 4, java.util.Set.of()),
                2);
        assertEquals("daily_cap", capHit.category());
        assertTrue(capHit.reason().contains("daily application cap (25)"));

        BotOrchestratorService.StopOutcome completed = BotOrchestratorService.resolveStopOutcome(
                settings,
                readyPages,
                new BotOrchestratorService.RunSummary(false, false, true, 22, 10, java.util.Set.of()),
                3);
        assertEquals("completed", completed.category());
        assertTrue(completed.reason().contains("3 applied"));
        assertTrue(completed.reason().contains("Max Jobs / Query (10)"));
    }

    @Test
    void excludesWebSearchWhenNotSelectedInTargetPlatforms() {
        BrowserContext context = mock(BrowserContext.class);
        Page linkedInPage = mock(Page.class);
        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("LinkedIn", linkedInPage);

        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("LinkedIn"));
        settings.setQueries(List.of("Java Developer"));
        settings.setMaxJobsPerQuery(2);

        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 2))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(2, 2, false, false));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 2);
        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("Web Search"), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void stopsReloadingWhenPaginationRepeatsOrTwoConsecutivePagesYieldZeroNewListings() {
        BrowserContext context = mock(BrowserContext.class);
        Page indeedPage = mock(Page.class);
        Page naukriPage = mock(Page.class);
        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("Indeed", indeedPage);
        platformPages.put("Naukri", naukriPage);

        SearchSettings settings = new SearchSettings();
        settings.setTargetPlatforms(List.of("Indeed", "Naukri"));
        settings.setQueries(List.of("Full Stack Developer", "Java Developer"));
        settings.setMaxJobsPerQuery(10);

        // Query 1 on Indeed: Page 1 finds 15 cards (1 unseen), Page 2 returns repeated 15 cards -> endOfResults=true
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Full Stack Developer", 0, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(15, 1, false, false, true, false));
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Full Stack Developer", 1, 9))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(15, 0, false, false, true, true));

        // Query 2 on Indeed: two consecutive unseen=0 pages -> stops immediately instead of spinning to Page 25
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 0, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(15, 0, false, false, true, false));
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 1, 10))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(15, 0, false, false, true, false));

        when(crawlerService.crawlPlatformQuerySlice(eq("Naukri"), eq(naukriPage), eq(context), anyString(), eq(0), anyInt()))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false, true, true));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("Indeed"), any(), any(), eq("Full Stack Developer"), eq(2), anyInt());
        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("Indeed"), any(), any(), eq("Java Developer"), eq(2), anyInt());
        verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Full Stack Developer", 0, 10);
        verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Java Developer", 0, 10);
    }
}
