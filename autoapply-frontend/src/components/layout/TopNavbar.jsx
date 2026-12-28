import { useNavigate } from 'react-router-dom';
import { Bot, Database, Globe } from 'lucide-react';

export function TopNavbar({ aiStatus, metrics }) {
  const navigate = useNavigate();

  return (
    <header className="bg-[#111827] border border-slate-800/80 rounded-xl px-5 py-3 mb-5 flex flex-wrap items-center justify-between gap-3">
      <div className="flex flex-wrap items-center gap-5 text-xs font-semibold">
        <button
          onClick={() => navigate('/settings')}
          className={`flex items-center gap-2 cursor-pointer transition hover:opacity-80 ${
            aiStatus.online ? 'text-emerald-400' : 'text-rose-400'
          }`}
          title="Configure AI Provider"
        >
          <span className={`w-2 h-2 rounded-full ${aiStatus.online ? 'bg-emerald-400' : 'bg-rose-400'}`} />
          <Bot className="w-3.5 h-3.5" />
          <span>{aiStatus.statusText}</span>
        </button>

        <div
          className={`flex items-center gap-2 ${
            metrics.botPaused
              ? 'text-amber-400'
              : metrics.botRunning
                ? 'text-emerald-400'
                : 'text-slate-400'
          }`}
        >
          <span
            className={`w-2 h-2 rounded-full ${
              metrics.botPaused ? 'bg-amber-400' : metrics.botRunning ? 'bg-emerald-400' : 'bg-slate-500'
            }`}
          />
          <Globe className="w-3.5 h-3.5" />
          <span>
            Playwright: {metrics.botPaused ? 'Paused' : metrics.botRunning ? 'Active' : 'Idle'}
          </span>
        </div>

        <div className="flex items-center gap-2 text-blue-400">
          <span className="w-2 h-2 rounded-full bg-blue-400" />
          <Database className="w-3.5 h-3.5" />
          <span>PG • MySQL • Mongo • Redis</span>
        </div>
      </div>

      <div className="text-xs text-slate-400 font-medium">
        Daily Safety Cap:{' '}
        <span className="text-slate-200 font-bold">
          {metrics.appliedToday ?? 0} / {metrics.dailyApplyCap ?? 25}
        </span>
      </div>
    </header>
  );
}
