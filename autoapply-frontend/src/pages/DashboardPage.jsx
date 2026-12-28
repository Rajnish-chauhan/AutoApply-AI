import { useEffect, useRef, useState } from 'react';
import {
  Play,
  Square,
  Pause,
  Send,
  Search,
  Sparkles,
  CheckCircle2,
} from 'lucide-react';
import {
  PieChart,
  Pie,
  Cell,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  Tooltip,
  ResponsiveContainer,
} from 'recharts';
import { aiApi, dashboardApi } from '../api/client';
import { MetricCard } from '../components/common/MetricCard';

export function DashboardPage({ metrics, logs, refreshAll }) {
  const [logSearch, setLogSearch] = useState('');
  const [chatInput, setChatInput] = useState('');
  const [chatMessages, setChatMessages] = useState([]);
  const [chatLoading, setChatLoading] = useState(false);

  const logEndRef = useRef(null);
  const chatEndRef = useRef(null);

  useEffect(() => {
    aiApi.getChatHistory()
      .then((history) => {
        if (Array.isArray(history) && history.length > 0) {
          setChatMessages(history);
        }
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    logEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [logs.length]);

  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [chatMessages.length]);

  const handleToggleBot = async () => {
    if (metrics.botRunning) {
      await dashboardApi.stopBot();
    } else {
      await dashboardApi.startBot();
    }
    await refreshAll();
  };

  const handlePauseBot = async () => {
    await dashboardApi.pauseBot();
    await refreshAll();
  };

  const handleSendChat = async (e) => {
    e.preventDefault();
    const trimmed = chatInput.trim();
    if (!trimmed || chatLoading) return;

    const userMsg = { role: 'user', content: trimmed };
    setChatMessages((prev) => [...prev, userMsg]);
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
        refreshAll();
      }
    } catch (err) {
      setChatMessages((prev) => [
        ...prev,
        { role: 'assistant', content: `Error: ${err.response?.data?.detail || err.message}` },
      ]);
    } finally {
      setChatLoading(false);
    }
  };

  const filteredLogs = logSearch.trim()
    ? logs.filter((l) => l.toLowerCase().includes(logSearch.trim().toLowerCase()))
    : logs;

  const pieData = [
    { name: 'Applied', value: metrics.applied || 0, color: '#10b981' },
    { name: 'Suggested', value: metrics.suggested || 0, color: '#3b82f6' },
    { name: 'Skipped', value: metrics.skipped || 0, color: '#ef4444' },
  ].filter((d) => d.value > 0);

  const barData = [
    { name: 'Indeed', count: metrics.platforms?.Indeed ?? 0, fill: '#3b82f6' },
    { name: 'Naukri', count: metrics.platforms?.Naukri ?? 0, fill: '#f59e0b' },
    { name: 'LinkedIn', count: metrics.platforms?.LinkedIn ?? 0, fill: '#0ea5e9' },
    { name: 'Web', count: metrics.platforms?.['Web Search'] ?? 0, fill: '#a855f7' },
  ];

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-100">Control Dashboard</h1>
          <p className="text-xs text-slate-400 mt-0.5">
            Today: <span className="text-slate-200 font-semibold">{metrics.evaluatedToday}</span> evaluated,{' '}
            <span className="text-emerald-400 font-semibold">{metrics.matchesToday}</span> matches
          </p>
        </div>

        <div className="flex items-center gap-2.5">
          <button
            onClick={handleToggleBot}
            className={`inline-flex items-center gap-2 px-4 py-2 rounded-xl text-sm font-semibold text-white transition cursor-pointer ${
              metrics.botRunning
                ? 'bg-rose-600 hover:bg-rose-500'
                : 'bg-indigo-600 hover:bg-indigo-500'
            }`}
          >
            {metrics.botRunning ? <Square className="w-4 h-4" /> : <Play className="w-4 h-4" />}
            {metrics.botRunning ? 'Stop Bot' : 'Start Bot'}
          </button>

          <button
            onClick={handlePauseBot}
            disabled={!metrics.botRunning}
            className={`inline-flex items-center gap-2 px-4 py-2 rounded-xl text-sm font-semibold transition cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed ${
              metrics.botPaused
                ? 'bg-emerald-600 hover:bg-emerald-500 text-white'
                : 'bg-amber-600 hover:bg-amber-500 text-white'
            }`}
          >
            {metrics.botPaused ? <Play className="w-4 h-4" /> : <Pause className="w-4 h-4" />}
            {metrics.botPaused ? 'Resume' : 'Pause'}
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
        <MetricCard
          label="Applications Sent"
          value={metrics.applied}
          accentClass="text-emerald-400"
          barClass="bg-emerald-500"
        />
        <MetricCard
          label="Jobs Skipped"
          value={metrics.skipped}
          accentClass="text-rose-400"
          barClass="bg-rose-500"
        />
        <MetricCard
          label="Total Evaluated"
          value={metrics.totalEvaluated}
          accentClass="text-blue-400"
          barClass="bg-blue-500"
        />
        <MetricCard
          label="Success Rate"
          value={`${metrics.successRate?.toFixed(1) ?? '0.0'}%`}
          accentClass="text-purple-400"
          barClass="bg-purple-500"
        />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="space-y-4">
          {/* Operation Logs */}
          <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-4 flex flex-col h-72">
            <div className="flex items-center justify-between gap-3 mb-3">
              <h2 className="text-sm font-bold text-slate-100">Operation Logs</h2>
              <div className="relative">
                <Search className="w-3.5 h-3.5 text-slate-500 absolute left-2.5 top-2.5" />
                <input
                  type="text"
                  value={logSearch}
                  onChange={(e) => setLogSearch(e.target.value)}
                  placeholder="Search logs..."
                  className="bg-[#0c1220] border border-slate-800 rounded-lg pl-8 pr-3 py-1.5 text-xs text-slate-200 placeholder-slate-500 focus:outline-none focus:border-indigo-500 w-44"
                />
              </div>
            </div>

            <div className="flex-1 bg-[#0c1220] border border-slate-800/70 rounded-lg p-3 overflow-y-auto font-mono text-xs text-cyan-300 space-y-1">
              {filteredLogs.length === 0 ? (
                <p className="text-slate-500 italic">No operation logs yet. Start the bot or save settings to see live events.</p>
              ) : (
                filteredLogs.map((entry, idx) => (
                  <div key={idx} className="leading-relaxed break-words">
                    {entry}
                  </div>
                ))
              )}
              <div ref={logEndRef} />
            </div>
          </div>

          {/* Pipeline Analytics */}
          <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-4 h-72 flex flex-col">
            <h2 className="text-sm font-bold text-slate-100 mb-3">Pipeline Analytics</h2>
            <div className="flex-1 grid grid-cols-2 gap-3 min-h-0">
              <div className="flex flex-col items-center justify-center">
                {pieData.length === 0 ? (
                  <div className="w-28 h-28 rounded-full border-4 border-slate-800 flex items-center justify-center text-xs text-slate-500">
                    No Data
                  </div>
                ) : (
                  <ResponsiveContainer width="100%" height={180}>
                    <PieChart>
                      <Pie
                        data={pieData}
                        dataKey="value"
                        nameKey="name"
                        innerRadius={38}
                        outerRadius={62}
                        paddingAngle={3}
                      >
                        {pieData.map((entry) => (
                          <Cell key={entry.name} fill={entry.color} />
                        ))}
                      </Pie>
                      <Tooltip
                        contentStyle={{ backgroundColor: '#0c1220', borderColor: '#1e293b', borderRadius: '8px' }}
                      />
                    </PieChart>
                  </ResponsiveContainer>
                )}
                <span className="text-[11px] text-slate-400">Status Split ({metrics.totalEvaluated} total)</span>
              </div>

              <div className="flex flex-col justify-center">
                <ResponsiveContainer width="100%" height={180}>
                  <BarChart data={barData}>
                    <XAxis dataKey="name" stroke="#94a3b8" fontSize={11} tickLine={false} />
                    <YAxis stroke="#94a3b8" fontSize={11} tickLine={false} allowDecimals={false} />
                    <Tooltip
                      contentStyle={{ backgroundColor: '#0c1220', borderColor: '#1e293b', borderRadius: '8px' }}
                    />
                    <Bar dataKey="count" radius={[6, 6, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
                <span className="text-[11px] text-slate-400 text-center">Platform Breakdown</span>
              </div>
            </div>
          </div>
        </div>

        {/* RAG AI Assistant Chat */}
        <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-4 flex flex-col h-[592px]">
          <div className="flex items-center gap-2 mb-3">
            <Sparkles className="w-4 h-4 text-indigo-400" />
            <h2 className="text-sm font-bold text-slate-100">AI Assistant Chat</h2>
            <span className="px-2 py-0.5 text-[10px] font-bold rounded-md bg-indigo-600 text-white">
              SPRING AI RAG
            </span>
          </div>

          <div className="flex-1 bg-[#0c1220] border border-slate-800/70 rounded-lg p-3.5 overflow-y-auto space-y-3 mb-3">
            {chatMessages.length === 0 && (
              <div className="text-xs text-slate-400 leading-relaxed">
                Ask me anything about your uploaded PDF resume, past job applications, live job market openings,
                or tell me to update your search queries or expected CTC (e.g.,{' '}
                <span className="text-indigo-400 font-medium">&quot;Look for Spring Boot Developer jobs&quot;</span>).
              </div>
            )}
            {chatMessages.map((m, idx) => (
              <div
                key={idx}
                className={`rounded-xl px-3.5 py-2.5 text-sm whitespace-pre-wrap ${
                  m.role === 'user'
                    ? 'bg-indigo-600/20 border border-indigo-500/30 text-indigo-100 ml-8'
                    : 'bg-[#111827] border border-slate-800 text-slate-200 mr-6'
                }`}
              >
                <p className="text-[11px] font-bold mb-1 uppercase tracking-wide text-slate-400">
                  {m.role === 'user' ? 'You' : 'AutoApply AI'}
                </p>
                <p className="leading-relaxed">{m.content}</p>
                {m.executedCommands?.length > 0 && (
                  <div className="mt-2 flex flex-wrap gap-1.5">
                    {m.executedCommands.map((cmd, cIdx) => (
                      <span
                        key={cIdx}
                        className="inline-flex items-center gap-1 px-2 py-0.5 text-[11px] font-semibold rounded-md bg-emerald-500/15 text-emerald-300 border border-emerald-500/30"
                      >
                        <CheckCircle2 className="w-3 h-3" />
                        {cmd}
                      </span>
                    ))}
                  </div>
                )}
              </div>
            ))}
            {chatLoading && (
              <div className="text-xs italic text-slate-400 px-2">AutoApply AI is thinking...</div>
            )}
            <div ref={chatEndRef} />
          </div>

          <form onSubmit={handleSendChat} className="flex gap-2">
            <input
              type="text"
              value={chatInput}
              onChange={(e) => setChatInput(e.target.value)}
              placeholder="Ask about resume, jobs, or settings..."
              className="flex-1 bg-[#0c1220] border border-slate-800 rounded-xl px-3.5 py-2.5 text-sm text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500"
            />
            <button
              type="submit"
              disabled={chatLoading}
              className="inline-flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold transition cursor-pointer disabled:opacity-50"
            >
              <Send className="w-4 h-4" />
              Send
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
