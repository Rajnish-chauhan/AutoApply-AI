package com.autoapply.automation;

import com.microsoft.playwright.BrowserContext;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe runtime state holder for bot execution lifecycle.
 */
@Component
public class BotStateHolder {

    private final AtomicBoolean botRunning = new AtomicBoolean(false);
    private final AtomicBoolean botPaused = new AtomicBoolean(false);
    private final AtomicBoolean botStopping = new AtomicBoolean(false);
    private final AtomicBoolean trackerRunning = new AtomicBoolean(false);
    private final AtomicReference<String> currentStatus = new AtomicReference<>("Idle");
    private final AtomicReference<String> pausedFromStatus = new AtomicReference<>("Running");
    private final AtomicReference<String> lastStopReason = new AtomicReference<>("");
    private final AtomicReference<String> lastStopCategory = new AtomicReference<>("");
    private final AtomicReference<BrowserContext> activeBrowserContext = new AtomicReference<>();
    private volatile Thread botThread;

    public Thread getBotThread() {
        return botThread;
    }

    public boolean isBotRunning() {
        return botRunning.get();
    }

    public boolean compareAndSetRunning(boolean expect, boolean update) {
        return botRunning.compareAndSet(expect, update);
    }

    public void setBotRunning(boolean running) {
        botRunning.set(running);
    }

    public boolean isBotPaused() {
        return botPaused.get();
    }

    public void setBotPaused(boolean paused) {
        botPaused.set(paused);
    }

    public boolean isBotStopping() {
        return botStopping.get();
    }

    public void setBotStopping(boolean stopping) {
        botStopping.set(stopping);
    }

    public void setBotThread(Thread thread) {
        this.botThread = thread;
    }

    public void interruptBotThread() {
        Thread t = this.botThread;
        if (t != null) {
            t.interrupt();
        }
    }

    public String getCurrentStatus() {
        return currentStatus.get();
    }

    public void setCurrentStatus(String status) {
        currentStatus.set(status);
    }

    public String getPausedFromStatus() {
        return pausedFromStatus.get();
    }

    public void setPausedFromStatus(String status) {
        pausedFromStatus.set(status);
    }

    public String getLastStopReason() {
        return lastStopReason.get();
    }

    public String getLastStopCategory() {
        return lastStopCategory.get();
    }

    public void setLastStop(String category, String reason) {
        this.lastStopCategory.set(category != null ? category : "");
        this.lastStopReason.set(reason != null ? reason : "");
    }

    public void clearLastStop() {
        this.lastStopCategory.set("");
        this.lastStopReason.set("");
    }

    public BrowserContext getActiveBrowserContext() {
        return activeBrowserContext.get();
    }

    public void setActiveBrowserContext(BrowserContext context) {
        activeBrowserContext.set(context);
    }

    public boolean tryStartTracker() {
        return trackerRunning.compareAndSet(false, true);
    }

    public void finishTracker() {
        trackerRunning.set(false);
    }

    public boolean isTrackerRunning() {
        return trackerRunning.get();
    }
}
