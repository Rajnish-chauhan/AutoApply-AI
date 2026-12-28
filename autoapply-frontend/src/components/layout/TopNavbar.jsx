import { useNavigate } from 'react-router-dom';
import { Bot, Globe, Menu } from 'lucide-react';

export function TopNavbar({ aiStatus, metrics, onOpenMobileNav }) {
  const navigate = useNavigate();

  const appliedToday = metrics.appliedToday ?? 0;
  const dailyCap = metrics.dailyApplyCap ?? 25;
  const progressPct = dailyCap > 0 ? Math.min(100, Math.round((appliedToday / dailyCap) * 100)) : 0;

  const browserStateLabel = metrics.botStopping
    ? 'Stopping...'
    : metrics.botPaused
      ? 'Paused'
      : metrics.botRunning
        ? 'Active'
        : 'Idle';

  const cleanAiLabel = (aiStatus?.statusText || 'Checking AI...')
    .replace(/\u2022/g, '·')
    .trim();

  return (
    <header className="border-b border-zinc-800 bg-[#09090b]/95 backdrop-blur-sm px-4 md:px-6 h-14 flex items-center justify-between gap-4 sticky top-0 z-20">
      <div className="flex items-center gap-3 min-w-0">
        <button
          type="button"
          onClick={onOpenMobileNav}
          className="lg:hidden inline-flex items-center justify-center h-8 w-8 rounded-md border border-zinc-800 text-zinc-400 hover:bg-zinc-900 hover:text-zinc-100 cursor-pointer"
          aria-label="Open menu"
        >
          <Menu className="w-4 h-4" />
        </button>

        <button
          type="button"
          onClick={() => navigate('/settings')}
          title="Configure AI provider and model"
          className="inline-flex items-center gap-2 rounded-md border border-zinc-800 bg-zinc-900/70 px-2.5 py-1 text-xs font-medium text-zinc-200 hover:bg-zinc-800 hover:border-zinc-700 transition-colors cursor-pointer max-w-[260px] sm:max-w-none"
        >
          <span
            className={`w-1.5 h-1.5 rounded-full shrink-0 ${
              aiStatus?.online ? 'bg-emerald-400' : 'bg-red-400'
            }`}
          />
          <Bot className="w-3.5 h-3.5 text-zinc-400 shrink-0" />
          <span className="truncate">{cleanAiLabel}</span>
        </button>

        <div className="hidden sm:inline-flex items-center gap-2 rounded-md border border-zinc-800/80 bg-zinc-900/40 px-2.5 py-1 text-xs text-zinc-400">
          <span
            className={`w-1.5 h-1.5 rounded-full shrink-0 ${
              metrics.botStopping
                ? 'bg-amber-400 animate-pulse'
                : metrics.botPaused
                  ? 'bg-amber-400'
                  : metrics.botRunning
                    ? 'bg-emerald-400 animate-pulse'
                    : 'bg-zinc-400'
            }`}
          />
          <Globe className="w-3.5 h-3.5 text-zinc-500" />
          <span>Browser: {browserStateLabel}</span>
        </div>
      </div>

      <div className="flex items-center gap-3 shrink-0">
        <div className="hidden sm:flex items-center gap-2.5 text-xs text-zinc-400">
          <span>Daily limit</span>
          <div className="w-20 h-1.5 rounded-full bg-zinc-800 overflow-hidden">
            <div
              className="h-full bg-zinc-200 transition-all duration-300"
              style={{ width: `${progressPct}%` }}
            />
          </div>
          <span className="font-medium text-zinc-200 tabular-nums">
            {appliedToday} / {dailyCap}
          </span>
        </div>
        <span className="sm:hidden text-xs font-medium text-zinc-300 tabular-nums">
          {appliedToday}/{dailyCap}
        </span>
      </div>
    </header>
  );
}
