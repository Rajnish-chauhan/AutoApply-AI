import { useCallback, useEffect, useRef, useState } from 'react';
import { dashboardApi } from '../api/client';

const DEFAULT_METRICS = {
  applied: 0,
  skipped: 0,
  suggested: 0,
  approvalNeeded: 0,
  totalEvaluated: 0,
  successRate: 0,
  evaluatedToday: 0,
  matchesToday: 0,
  appliedToday: 0,
  dailyApplyCap: 25,
  safeMode: true,
  botRunning: false,
  botPaused: false,
  botStopping: false,
  currentStatus: 'Idle',
  lastStopReason: '',
  lastStopCategory: '',
  platforms: { Indeed: 0, Naukri: 0, LinkedIn: 0, 'Web Search': 0 },
};

export function useBotStream(onApplicationEvent) {
  const [metrics, setMetrics] = useState(DEFAULT_METRICS);
  const [aiStatus, setAiStatus] = useState({ statusText: 'Checking AI...', online: false });
  const [logs, setLogs] = useState([]);
  const onApplicationRef = useRef(onApplicationEvent);

  useEffect(() => {
    onApplicationRef.current = onApplicationEvent;
  }, [onApplicationEvent]);

  const refreshRuntime = useCallback(async () => {
    try {
      const [m, recentLogs] = await Promise.all([
        dashboardApi.getMetrics(),
        dashboardApi.getLogs(),
      ]);
      setMetrics(m);
      setLogs(recentLogs);
    } catch {
      // Backend might still be starting up
    }
  }, []);

  const refreshAll = useCallback(async () => {
    try {
      const [m, ai, recentLogs] = await Promise.all([
        dashboardApi.getMetrics(),
        dashboardApi.getAiStatus(),
        dashboardApi.getLogs(),
      ]);
      setMetrics(m);
      setAiStatus(ai);
      setLogs(recentLogs);
    } catch {
      // Backend might still be starting up
    }
  }, []);

  const patchMetrics = useCallback((patch) => {
    setMetrics((prev) => ({ ...prev, ...patch }));
  }, []);

  useEffect(() => {
    let active = true;
    const syncNow = async () => {
      try {
        const [m, ai, recentLogs] = await Promise.all([
          dashboardApi.getMetrics(),
          dashboardApi.getAiStatus(),
          dashboardApi.getLogs(),
        ]);
        if (!active) return;
        setMetrics(m);
        setAiStatus(ai);
        setLogs(recentLogs);
      } catch {
        // Backend might still be starting up
      }
    };

    void syncNow();
    const timer = setInterval(syncNow, 5000);

    const sse = new EventSource('/api/dashboard/stream');
    sse.addEventListener('log', (event) => {
      setLogs((prev) => [...prev.slice(-499), event.data]);
    });
    sse.addEventListener('status', (event) => {
      try {
        const parsed = JSON.parse(event.data);
        setMetrics((prev) => ({
          ...prev,
          botRunning: parsed.running ?? prev.botRunning,
          botPaused: parsed.paused ?? prev.botPaused,
          botStopping: parsed.stopping ?? false,
          currentStatus: parsed.status ?? prev.currentStatus,
          lastStopReason: parsed.lastStopReason !== undefined ? parsed.lastStopReason : prev.lastStopReason,
          lastStopCategory: parsed.lastStopCategory !== undefined ? parsed.lastStopCategory : prev.lastStopCategory,
        }));
      } catch {
        // Ignore malformed SSE status frame
      }
    });
    sse.addEventListener('application', (event) => {
      try {
        const parsed = JSON.parse(event.data);
        onApplicationRef.current?.(parsed);
        void refreshRuntime();
      } catch {
        // Ignore malformed SSE application frame
      }
    });

    return () => {
      active = false;
      clearInterval(timer);
      sse.close();
    };
  }, [refreshRuntime]);

  return { metrics, aiStatus, logs, refreshAll, refreshRuntime, patchMetrics };
}
