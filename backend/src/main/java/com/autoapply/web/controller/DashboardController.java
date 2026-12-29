package com.autoapply.web.controller;

import com.autoapply.ai.AiStatusService;
import com.autoapply.automation.BotOrchestratorService;
import com.autoapply.automation.BotStateHolder;
import com.autoapply.service.BotLogService;
import com.autoapply.service.DashboardAnalyticsService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardAnalyticsService analyticsService;
    private final AiStatusService aiStatusService;
    private final BotLogService botLogService;
    private final BotOrchestratorService botOrchestratorService;
    private final BotStateHolder stateHolder;

    public DashboardController(
            DashboardAnalyticsService analyticsService,
            AiStatusService aiStatusService,
            BotLogService botLogService,
            BotOrchestratorService botOrchestratorService,
            BotStateHolder stateHolder) {
        this.analyticsService = analyticsService;
        this.aiStatusService = aiStatusService;
        this.botLogService = botLogService;
        this.botOrchestratorService = botOrchestratorService;
        this.stateHolder = stateHolder;
    }

    @GetMapping("/metrics")
    public DashboardAnalyticsService.DashboardMetrics getMetrics() {
        return analyticsService.getMetrics(
                stateHolder.isBotRunning(),
                stateHolder.isBotPaused(),
                stateHolder.isBotStopping(),
                stateHolder.getCurrentStatus(),
                stateHolder.getLastStopReason(),
                stateHolder.getLastStopCategory());
    }

    @GetMapping("/ai-status")
    public AiStatusService.AiStatusResult getAiStatus() {
        return aiStatusService.checkLiveAiStatus();
    }

    @GetMapping("/logs")
    public List<String> getLogs(@RequestParam(required = false) String search) {
        return botLogService.getRecentLogs(search);
    }

    @PostMapping("/logs/clear")
    public Map<String, Object> clearLogs() {
        botLogService.clearLogs();
        return Map.of("cleared", true);
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamLogs() {
        return botLogService.registerEmitter();
    }

    @PostMapping("/bot/start")
    public Map<String, Object> startBot() {
        boolean started = botOrchestratorService.startBot();
        return Map.of(
                "started", started,
                "running", stateHolder.isBotRunning(),
                "paused", stateHolder.isBotPaused(),
                "stopping", stateHolder.isBotStopping(),
                "status", stateHolder.getCurrentStatus());
    }

    @PostMapping("/bot/pause")
    public Map<String, Object> pauseBot() {
        boolean paused = botOrchestratorService.togglePause();
        return Map.of(
                "paused", paused,
                "running", stateHolder.isBotRunning(),
                "stopping", stateHolder.isBotStopping(),
                "status", stateHolder.getCurrentStatus());
    }

    @PostMapping("/bot/stop")
    public Map<String, Object> stopBot() {
        botOrchestratorService.stopBot();
        return Map.of(
                "stopped", true,
                "running", stateHolder.isBotRunning(),
                "paused", stateHolder.isBotPaused(),
                "stopping", stateHolder.isBotStopping(),
                "status", stateHolder.getCurrentStatus());
    }
}
