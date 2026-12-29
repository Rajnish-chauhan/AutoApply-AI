import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Play,
  Square,
  Pause,
  Send,
  Search,
  CheckCircle2,
  Trash2,
  Activity,
  Ban,
  TrendingUp,
  ArrowDownToLine,
  LayoutGrid,
  Terminal,
  BarChart3,
  Sparkles,
  Info,
  AlertCircle,
  X,
} from 'lucide-react';
import {
  PieChart,
  Pie,
  Cell,
  Tooltip,
  ResponsiveContainer,
} from 'recharts';
import { aiApi, dashboardApi } from '../api/client';
import { useTheme } from '../components/ui/themeContext';
import { MetricCard } from '../components/common/MetricCard';
import { MarkdownMessage } from '../components/common/MarkdownMessage';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardHeader, CardTitle } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { Input } from '../components/ui/Input';
import { useToast } from '../components/ui/toastContext';

const STARTER_PROMPTS = [
  'Who are you and who developed you?',
  'Summarize my uploaded resume skills',
  'Search Spring Boot Developer jobs in India',
];

export function DashboardPage({ metrics, logs, refreshAll, refreshRuntime, patchMetrics }) {
  const navigate = useNavigate();
  const toast = useToast();
  const { resolvedTheme } = useTheme();
  const [dismissedStopReason, setDismissedStopReason] = useState('');
  const isDark = resolvedTheme === 'dark';
  const [logSearch, setLogSearch] = useState('');
  const [autoScrollLogs, setAutoScrollLogs] = useState(true);
  const [pendingAction, setPendingAction] = useState(null);
  const [clearingLogs, setClearingLogs] = useState(false);
  const [clearingChat, setClearingChat] = useState(false);
  const [chatInput, setChatInput] = useState('');
  const [chatMessages, setChatMessages] = useState([]);
  const [chatLoading, setChatLoading] = useState(false);

  const logContainerRef = useRef(null);
  const chatContainerRef = useRef(null);

  useEffect(() => {
    let active = true;
    aiApi
      .getChatHistory()
      .then((history) => {
        if (active && Array.isArray(history) && history.length > 0) {
          setChatMessages(history);
        }
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (autoScrollLogs && logContainerRef.current) {
      logContainerRef.current.scrollTop = logContainerRef.current.scrollHeight;
    }
  }, [logs.length, autoScrollLogs]);

  useEffect(() => {
    if (chatContainerRef.current) {
      chatContainerRef.current.scrollTop = chatContainerRef.current.scrollHeight;
    }
  }, [chatMessages.length, chatLoading]);

  const syncRuntime = refreshRuntime || refreshAll;

  const handleStartBot = async () => {
    if (metrics.botRunning || metrics.botStopping || pendingAction) return;
    setPendingAction('start');
    try {
      const res = await dashboardApi.startBot();
      if (res?.started === false) {
        toast.info('Previous session still closing', 'Wait a moment and try starting again.');
      } else {
        patchMetrics?.({
          botRunning: true,
          botPaused: false,
          botStopping: false,
          currentStatus: res?.status || 'Searching Jobs...',
          lastStopReason: '',
          lastStopCategory: '',
        });
        setDismissedStopReason('');
        toast.success('Job search started');
      }
      await syncRuntime();
    } catch (err) {
      toast.error('Start failed', err.response?.data?.detail || err.message);
    } finally {
      setPendingAction(null);
    }
  };

  const handleStopBot = async () => {
    if (!metrics.botRunning || metrics.botStopping || pendingAction === 'stop') return;
    setPendingAction('stop');
    patchMetrics?.({
      botRunning: false,
      botPaused: false,
      botStopping: true,
      currentStatus: 'Stopping...',
    });
    try {
      await dashboardApi.stopBot();
      toast.info('Stopping search...');
      await syncRuntime();
    } catch (err) {
      toast.error('Stop failed', err.response?.data?.detail || err.message);
    } finally {
      setPendingAction(null);
    }
  };

  const handlePauseBot = async () => {
    if (!metrics.botRunning || metrics.botStopping || pendingAction) return;
    setPendingAction('pause');
    const nextPaused = !metrics.botPaused;
    patchMetrics?.({
      botPaused: nextPaused,
      currentStatus: nextPaused ? 'Paused' : 'Searching Jobs...',
    });
    try {
      const res = await dashboardApi.pauseBot();
      patchMetrics?.({
        botPaused: Boolean(res?.paused),
        currentStatus: res?.status || (res?.paused ? 'Paused' : 'Searching Jobs...'),
      });
      toast.info(res?.paused ? 'Search paused' : 'Search resumed');
      await syncRuntime();
    } catch (err) {
      patchMetrics?.({ botPaused: metrics.botPaused });
      toast.error('Pause toggle failed', err.response?.data?.detail || err.message);
    } finally {
      setPendingAction(null);
    }
  };

  const handleClearLogs = async () => {
    setClearingLogs(true);
    try {
      await dashboardApi.clearLogs();
      await refreshAll();
      toast.success('Operation logs cleared');
    } catch (err) {
      toast.error('Could not clear logs', err.response?.data?.detail || err.message);
    } finally {
      setClearingLogs(false);
    }
  };

  const submitChatMessage = async (text) => {
    const trimmed = text.trim();
    if (!trimmed || chatLoading) return;

    setChatMessages((prev) => [...prev, { role: 'user', content: trimmed }]);
    setChatInput('');
    setChatLoading(true);

    try {
      const res = await aiApi.chat(trimmed);
      setChatMessages((prev) => [
        ...prev,
        {
          role: 'assistant',
          content: res.reply,
          executedCommands: res.executedCommands || [],
        },
      ]);
      if (res.executedCommands?.length > 0) {
        await refreshAll();
      }
    } catch (err) {
      const msg = err.response?.data?.detail || err.message;
      setChatMessages((prev) => [
        ...prev,
        { role: 'assistant', content: `Unable to reach AI provider: ${msg}` },
      ]);
      toast.error('AI request failed', msg);
    } finally {
      setChatLoading(false);
    }
  };

  const handleSendChat = async (e) => {
    e.preventDefault();
    await submitChatMessage(chatInput);
  };

  const handleClearChat = async () => {
    setClearingChat(true);
    try {
      await aiApi.clearChatHistory('default');
      setChatMessages([]);
      toast.success('Conversation history cleared');
    } catch (err) {
      toast.error('Failed to clear chat', err.response?.data?.detail || err.message);
    } finally {
      setClearingChat(false);
    }
  };

  const filteredLogs = logSearch.trim()
    ? logs.filter((l) => l.toLowerCase().includes(logSearch.trim().toLowerCase()))
    : logs;

  const outcomeTotal = (metrics.applied || 0) + (metrics.suggested || 0) + (metrics.skipped || 0);
  const outcomeRows = [
    { name: 'Applied', value: metrics.applied || 0, color: '#10b981', dotClass: 'bg-emerald-500' },
    { name: 'Outreach', value: metrics.suggested || 0, color: '#38bdf8', dotClass: 'bg-sky-400' },
    { name: 'Skipped', value: metrics.skipped || 0, color: isDark ? '#52525b' : '#a1a1aa', dotClass: 'bg-zinc-400 dark:bg-zinc-600' },
  ];
  const pieData = outcomeRows.filter((d) => d.value > 0);

  const platformRows = [
    { name: 'Indeed', count: metrics.platforms?.Indeed ?? 0 },
    { name: 'Naukri', count: metrics.platforms?.Naukri ?? 0 },
    { name: 'LinkedIn', count: metrics.platforms?.LinkedIn ?? 0 },
    { name: 'Web Search', count: metrics.platforms?.['Web Search'] ?? 0 },
  ];
  const platformTotal = platformRows.reduce((sum, r) => sum + r.count, 0);
  const maxPlatformCount = Math.max(1, ...platformRows.map((r) => r.count));

  const getLogTone = (line) => {
    const lower = line.toLowerCase();
    if (lower.includes('error') || lower.includes('failed') || lower.includes('exception')) {
      return 'text-rose-600 dark:text-rose-400';
    }
    if (
      lower.includes('safety limit') ||
      lower.includes('warn') ||
      lower.includes('paused') ||
      lower.includes('doubt') ||
      lower.includes('skipped for human review') ||
      lower.includes('manual intervention') ||
      lower.includes('verification')
    ) {
      return 'text-sky-700 dark:text-sky-300';
    }
    if ((lower.includes('applied') && !lower.includes('already applied') && !lower.includes('skipped')) || lower.includes('successfully') || lower.includes('completed')) {
      return 'text-emerald-600 dark:text-emerald-400/90';
    }
    return 'text-zinc-700 dark:text-zinc-300';
  };

  const tooltipStyle = {
    backgroundColor: isDark ? '#18181b' : '#ffffff',
    borderColor: isDark ? '#27272a' : '#e4e4e7',
    borderRadius: '6px',
    fontSize: '12px',
    color: isDark ? '#fafafa' : '#09090b',
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
            <LayoutGrid className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />
            <span>Dashboard</span>
          </h1>
          <p className="text-xs text-zinc-500 dark:text-zinc-400 mt-0.5 tabular-nums">
            Today: {metrics.evaluatedToday ?? 0} jobs evaluated · {metrics.matchesToday ?? 0} matched
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <div className="inline-flex items-center gap-2 rounded-md border border-zinc-200 bg-white px-3 py-1.5 text-xs font-medium text-zinc-700 dark:border-zinc-800 dark:bg-zinc-900/70 dark:text-zinc-200">
            <span
              className={`w-2 h-2 rounded-full shrink-0 transition-colors duration-150 ${
                metrics.botStopping
                  ? 'bg-rose-500 animate-pulse'
                  : metrics.botPaused
                    ? 'bg-sky-500'
                    : metrics.botRunning
                      ? 'bg-emerald-500 animate-pulse'
                      : 'bg-emerald-500'
              }`}
            />
            <span className="max-w-[260px] truncate">
              {metrics.botStopping
                ? 'Stopping...'
                : metrics.botPaused
                  ? 'Paused'
                  : metrics.botRunning
                    ? metrics.currentStatus || 'Searching Jobs...'
                    : 'Ready'}
            </span>
          </div>

          {metrics.botStopping ? (
            <Button variant="destructive" loading disabled>
              Stopping...
            </Button>
          ) : metrics.botRunning ? (
            <>
              <Button
                variant={metrics.botPaused ? 'success' : 'outline'}
                loading={pendingAction === 'pause'}
                disabled={pendingAction === 'stop'}
                onClick={handlePauseBot}
              >
                {pendingAction !== 'pause' &&
                  (metrics.botPaused ? <Play className="w-3.5 h-3.5" /> : <Pause className="w-3.5 h-3.5" />)}
                {metrics.botPaused ? 'Resume' : 'Pause'}
              </Button>

              <Button
                variant="destructive"
                loading={pendingAction === 'stop'}
                disabled={pendingAction === 'pause'}
                onClick={handleStopBot}
              >
                {pendingAction !== 'stop' && <Square className="w-3.5 h-3.5" />}
                Stop Search
              </Button>
            </>
          ) : (
            <Button
              variant="default"
              icon={Search}
              loading={pendingAction === 'start'}
              onClick={handleStartBot}
            >
              {pendingAction === 'start' ? 'Starting...' : 'Search Jobs'}
            </Button>
          )}
        </div>
      </div>

      {!metrics.botRunning &&
        !metrics.botStopping &&
        metrics.lastStopReason &&
        metrics.lastStopReason !== dismissedStopReason && (
          <div
            role="status"
            className={`flex items-start justify-between gap-3 rounded-lg border px-3.5 py-2.5 text-xs ${
              metrics.lastStopCategory === 'error'
                ? 'border-rose-200 bg-rose-50/70 text-rose-900 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-200'
                : metrics.lastStopCategory === 'auth_required' || metrics.lastStopCategory === 'daily_cap'
                  ? 'border-sky-200 bg-sky-50/70 text-sky-900 dark:border-sky-900/60 dark:bg-sky-950/30 dark:text-sky-200'
                  : 'border-zinc-200 bg-zinc-50 text-zinc-700 dark:border-zinc-800 dark:bg-zinc-900/70 dark:text-zinc-200'
            }`}
          >
            <div className="flex items-start gap-2.5 min-w-0">
              {metrics.lastStopCategory === 'error' ? (
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5 text-rose-600 dark:text-rose-400" />
              ) : (
                <Info className="w-4 h-4 shrink-0 mt-0.5 text-sky-600 dark:text-sky-400" />
              )}
              <div className="min-w-0 space-y-0.5">
                <p className="font-medium leading-relaxed">{metrics.lastStopReason}</p>
                {(metrics.lastStopCategory === 'no_jobs' ||
                  metrics.lastStopCategory === 'no_queries' ||
                  metrics.lastStopCategory === 'daily_cap' ||
                  metrics.lastStopCategory === 'auth_required') && (
                  <button
                    type="button"
                    onClick={() => navigate('/settings')}
                    className="text-[11px] font-medium underline underline-offset-2 opacity-85 hover:opacity-100 cursor-pointer"
                  >
                    Open AI &amp; Preferences
                  </button>
                )}
              </div>
            </div>
            <button
              type="button"
              aria-label="Dismiss stop notice"
              onClick={() => setDismissedStopReason(metrics.lastStopReason)}
              className="p-0.5 rounded hover:bg-black/5 dark:hover:bg-white/10 shrink-0 cursor-pointer"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        )}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
        <MetricCard
          label="Applications Sent"
          value={metrics.applied ?? 0}
          helper={`${metrics.appliedToday ?? 0} today`}
          icon={CheckCircle2}
          valueClassName="text-zinc-950 dark:text-zinc-50"
        />
        <MetricCard
          label="Skipped"
          value={metrics.skipped ?? 0}
          icon={Ban}
          valueClassName="text-zinc-700 dark:text-zinc-300"
        />
        <MetricCard
          label="Total Evaluated"
          value={metrics.totalEvaluated ?? 0}
          icon={Activity}
          valueClassName="text-zinc-950 dark:text-zinc-50"
        />
        <MetricCard
          label="Match Rate"
          value={`${metrics.successRate?.toFixed(1) ?? '0.0'}%`}
          icon={TrendingUp}
          valueClassName="text-emerald-600 dark:text-emerald-400"
        />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <div className="lg:col-span-6 space-y-4">
          <Card className="flex flex-col min-h-[284px] lg:h-[284px]">
            <CardHeader className="pb-2.5 flex-row items-center justify-between space-y-0 gap-2">
              <CardTitle icon={Terminal}>Activity Log</CardTitle>
              <div className="flex items-center gap-1.5">
                <div className="relative w-36 sm:w-44">
                  <Search className="w-3.5 h-3.5 text-zinc-500 absolute left-2.5 top-2.5" />
                  <Input
                    type="text"
                    value={logSearch}
                    onChange={(e) => setLogSearch(e.target.value)}
                    placeholder="Filter logs..."
                    className="h-8 pl-8 text-xs"
                  />
                </div>
                <Button
                  variant={autoScrollLogs ? 'secondary' : 'ghost'}
                  size="sm"
                  onClick={() => setAutoScrollLogs((prev) => !prev)}
                  title="Toggle auto-scroll"
                >
                  <ArrowDownToLine className="w-3.5 h-3.5" />
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  loading={clearingLogs}
                  onClick={handleClearLogs}
                  title="Clear logs"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </Button>
              </div>
            </CardHeader>

            <CardContent className="flex-1 min-h-0 flex flex-col">
              <div
                ref={logContainerRef}
                className="flex-1 rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950 p-3 overflow-y-auto font-mono text-xs space-y-1"
              >
                {filteredLogs.length === 0 ? (
                  <p className="text-zinc-500 py-4 text-center">No activity logs</p>
                ) : (
                  filteredLogs.map((entry, idx) => (
                    <div key={idx} className={`leading-relaxed break-words ${getLogTone(entry)}`}>
                      {entry}
                    </div>
                  ))
                )}
              </div>
            </CardContent>
          </Card>

          <Card className="flex flex-col min-h-[284px] lg:h-[284px]">
            <CardHeader className="pb-2 flex-row items-center justify-between space-y-0">
              <CardTitle icon={BarChart3}>Analytics</CardTitle>
              <span className="text-xs text-zinc-500 dark:text-zinc-400 tabular-nums">
                {outcomeTotal} evaluated
              </span>
            </CardHeader>
            <CardContent className="flex-1 min-h-0 grid grid-cols-1 sm:grid-cols-12 gap-4 items-center pt-1">
              <div className="sm:col-span-5 flex flex-col justify-between gap-2 h-full py-1">
                <div className="relative w-24 h-24 mx-auto shrink-0 flex items-center justify-center">
                  {pieData.length === 0 ? (
                    <div className="w-20 h-20 rounded-full border-2 border-dashed border-zinc-200 dark:border-zinc-800 flex items-center justify-center text-[11px] text-zinc-500">
                      0
                    </div>
                  ) : (
                    <>
                      <ResponsiveContainer width="100%" height="100%">
                        <PieChart>
                          <Pie
                            data={pieData}
                            dataKey="value"
                            nameKey="name"
                            innerRadius={28}
                            outerRadius={42}
                            paddingAngle={2}
                            stroke="none"
                          >
                            {pieData.map((entry) => (
                              <Cell key={entry.name} fill={entry.color} />
                            ))}
                          </Pie>
                          <Tooltip contentStyle={tooltipStyle} />
                        </PieChart>
                      </ResponsiveContainer>
                      <span className="pointer-events-none absolute text-xs font-semibold text-zinc-900 dark:text-zinc-100 tabular-nums">
                        {outcomeTotal}
                      </span>
                    </>
                  )}
                </div>

                <div className="w-full space-y-1.5">
                  {outcomeRows.map((row) => (
                    <div key={row.name} className="flex items-center justify-between gap-3 text-xs">
                      <span className="inline-flex items-center gap-1.5 text-zinc-600 dark:text-zinc-400">
                        <span className={`w-2 h-2 rounded-full shrink-0 ${row.dotClass}`} />
                        {row.name}
                      </span>
                      <span className="font-medium text-zinc-900 dark:text-zinc-100 tabular-nums">
                        {row.value}
                      </span>
                    </div>
                  ))}
                </div>
              </div>

              <div className="sm:col-span-7 sm:border-l sm:border-zinc-200 dark:sm:border-zinc-800/80 sm:pl-4 space-y-2.5">
                <div className="flex items-center justify-between text-[11px] font-medium text-zinc-500 dark:text-zinc-400">
                  <span>Jobs by Platform</span>
                  <span className="tabular-nums">{platformTotal} total</span>
                </div>
                <div className="space-y-2">
                  {platformRows.map((plat) => {
                    const widthPct = plat.count > 0 ? Math.max(6, Math.round((plat.count / maxPlatformCount) * 100)) : 0;
                    const sharePct = platformTotal > 0 ? Math.round((plat.count / platformTotal) * 100) : 0;
                    return (
                      <div key={plat.name} className="space-y-1">
                        <div className="flex items-center justify-between text-xs">
                          <span className="font-medium text-zinc-700 dark:text-zinc-300">{plat.name}</span>
                          <span className="text-zinc-500 dark:text-zinc-400 tabular-nums">
                            <span className="font-medium text-zinc-900 dark:text-zinc-100">{plat.count}</span>
                            {platformTotal > 0 && <span className="ml-1 text-[11px]">({sharePct}%)</span>}
                          </span>
                        </div>
                        <div className="h-1.5 w-full rounded-full bg-zinc-100 dark:bg-zinc-800/80 overflow-hidden">
                          <div
                            className="h-full rounded-full bg-zinc-900 dark:bg-zinc-200 transition-all duration-300"
                            style={{ width: `${widthPct}%` }}
                          />
                        </div>
                      </div>
                    );
                  })}
                </div>
              </div>
            </CardContent>
          </Card>
        </div>

        <div className="lg:col-span-6">
          <Card className="flex flex-col h-[584px]">
            <CardHeader className="pb-3 flex-row items-center justify-between space-y-0 border-b border-zinc-200 dark:border-zinc-800/80 mb-3">
              <CardTitle icon={Sparkles}>AutoApply AI</CardTitle>
              {chatMessages.length > 0 && (
                <Button
                  variant="ghost"
                  size="sm"
                  loading={clearingChat}
                  onClick={handleClearChat}
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  Clear
                </Button>
              )}
            </CardHeader>

            <CardContent className="flex-1 min-h-0 flex flex-col">
              <div
                ref={chatContainerRef}
                className="flex-1 rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950 p-3.5 overflow-y-auto space-y-3 mb-3"
              >
                {chatMessages.length === 0 && (
                  <div className="space-y-2.5 py-1">
                    <p className="text-xs text-zinc-500">Suggested prompts</p>
                    <div className="flex flex-wrap gap-2">
                      {STARTER_PROMPTS.map((prompt) => (
                        <button
                          key={prompt}
                          type="button"
                          onClick={() => submitChatMessage(prompt)}
                          className="rounded-md border border-zinc-200 bg-white px-2.5 py-1.5 text-xs text-zinc-700 hover:bg-zinc-100 hover:text-zinc-950 dark:border-zinc-800 dark:bg-zinc-900/70 dark:text-zinc-300 dark:hover:bg-zinc-800 dark:hover:text-zinc-100 transition-colors cursor-pointer text-left"
                        >
                          {prompt}
                        </button>
                      ))}
                    </div>
                  </div>
                )}

                {chatMessages.map((m, idx) => (
                  <div
                    key={idx}
                    className={`rounded-lg px-3.5 py-2.5 text-sm ${
                      m.role === 'user'
                        ? 'bg-zinc-100 text-zinc-900 border border-zinc-200 dark:bg-zinc-800 dark:text-zinc-100 dark:border-zinc-700/80 ml-8 whitespace-pre-wrap'
                        : 'bg-white border border-zinc-200 text-zinc-800 dark:bg-[#111114] dark:border-zinc-800 dark:text-zinc-200 mr-4'
                    }`}
                  >
                    <p className="text-[11px] font-medium mb-1 text-zinc-500 dark:text-zinc-400">
                      {m.role === 'user' ? 'You' : 'AutoApply AI'}
                    </p>
                    {m.role === 'user' ? (
                      <p className="leading-relaxed">{m.content}</p>
                    ) : (
                      <MarkdownMessage content={m.content} />
                    )}
                    {m.executedCommands?.length > 0 && (
                      <div className="mt-2 flex flex-wrap gap-1.5">
                        {m.executedCommands.map((cmd, cIdx) => (
                          <Badge key={cIdx} variant="success">
                            <CheckCircle2 className="w-3 h-3" />
                            {cmd}
                          </Badge>
                        ))}
                      </div>
                    )}
                  </div>
                ))}

                {chatLoading && (
                  <div className="rounded-lg border border-zinc-200 bg-white dark:border-zinc-800 dark:bg-[#111114] px-3.5 py-2.5 mr-4 text-xs text-zinc-500 dark:text-zinc-400">
                    Thinking...
                  </div>
                )}
              </div>

              <form onSubmit={handleSendChat} className="flex gap-2">
                <Input
                  type="text"
                  value={chatInput}
                  onChange={(e) => setChatInput(e.target.value)}
                  placeholder="Ask AutoApply AI..."
                  className="flex-1"
                />
                <Button type="submit" loading={chatLoading} disabled={!chatInput.trim()}>
                  <Send className="w-3.5 h-3.5" />
                  Send
                </Button>
              </form>
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  );
}
