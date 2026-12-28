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
    void runRoundRobinCrawlSwitchesPlatformsAndSkipsBlockedPortalAcrossQueries() {
        BrowserContext context = mock(BrowserContext.class);
        Page indeedPage = mock(Page.class);
        Page naukriPage = mock(Page.class);
        Page linkedInPage = mock(Page.class);

        Map<String, Page> platformPages = new LinkedHashMap<>();
        platformPages.put("Indeed", indeedPage);
        platformPages.put("Naukri", naukriPage);
        platformPages.put("LinkedIn", linkedInPage);

        SearchSettings settings = new SearchSettings();
        settings.setQueries(List.of("Java Developer", "Backend Engineer"));
        settings.setMaxJobsPerQuery(4);

        // Query 1: Indeed blocked by human gate -> switches immediately to Naukri (0 listings) -> LinkedIn (3) -> Web Search (1)
        when(crawlerService.crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(1, 0, true, false));
        when(crawlerService.crawlPlatformQuerySlice("Naukri", naukriPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(5, 3, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(2, 1, false, false));

        // Query 2: Indeed stays skipped because it hit a human gate; Naukri, LinkedIn, Web Search continue cleanly
        when(crawlerService.crawlPlatformQuerySlice("Naukri", naukriPage, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(4, 4, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(3, 2, false, false));
        when(crawlerService.crawlPlatformQuerySlice("Web Search", null, context, "Backend Engineer", 0, 4))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));

        // Pass 1 (page 1) stops because remaining active queries are either exhausted or return no unseen jobs
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 1, 1))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));
        when(crawlerService.crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 1, 2))
                .thenReturn(new PlatformCrawlerService.CrawlSliceResult(0, 0, false, false));

        orchestrator.runRoundRobinCrawl(context, settings, platformPages);

        InOrder order = inOrder(crawlerService);
        order.verify(crawlerService).crawlPlatformQuerySlice("Indeed", indeedPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Web Search", null, context, "Java Developer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Naukri", naukriPage, context, "Backend Engineer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("LinkedIn", linkedInPage, context, "Backend Engineer", 0, 4);
        order.verify(crawlerService).crawlPlatformQuerySlice("Web Search", null, context, "Backend Engineer", 0, 4);

        // Verify Indeed was NOT retried on Query 2 after hitting a human gate
        verify(crawlerService, never()).crawlPlatformQuerySlice(eq("Indeed"), any(), any(), eq("Backend Engineer"), anyInt(), anyInt());
    }
}
