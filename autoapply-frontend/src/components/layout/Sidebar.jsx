import { NavLink } from 'react-router-dom';
import {
  LayoutGrid,
  ListChecks,
  Mail,
  Flag,
  Contact,
  Settings,
  UserCircle,
  Lock,
  Sparkles,
} from 'lucide-react';

export function Sidebar({ metrics }) {
  const navItems = [
    { to: '/', label: 'Dashboard', icon: LayoutGrid },
    { to: '/history', label: 'Applied History', icon: ListChecks },
    {
      to: '/suggestions',
      label: 'Suggestions',
      icon: Mail,
      badge: metrics.suggested,
      badgeColor: 'bg-blue-500/20 text-blue-400 border-blue-500/30',
    },
    {
      to: '/approvals',
      label: 'Approvals',
      icon: Flag,
      badge: metrics.approvalNeeded,
      badgeColor: 'bg-rose-500/20 text-rose-400 border-rose-500/30',
    },
    { to: '/contacts', label: 'Recruiter Contacts', icon: Contact },
    { to: '/settings', label: 'AI & Search', icon: Settings },
    { to: '/profile', label: 'My Profile', icon: UserCircle },
    { to: '/credentials', label: 'Credentials', icon: Lock },
  ];

  const statusDotColor = metrics.botPaused
    ? 'bg-amber-400'
    : metrics.botRunning
      ? 'bg-emerald-400 animate-pulse'
      : 'bg-slate-500';

  const statusLabel = metrics.botPaused
    ? 'Status: Paused'
    : metrics.botRunning
      ? `Status: ${metrics.currentStatus}`
      : 'Status: Idle';

  return (
    <aside className="w-64 shrink-0 bg-[#080c16] border-r border-slate-800/80 flex flex-col justify-between min-h-screen select-none">
      <div>
        <div className="flex items-center gap-2.5 px-6 pt-6 pb-4">
          <div className="h-8 w-8 rounded-lg bg-indigo-500/20 border border-indigo-500/40 flex items-center justify-center text-indigo-400">
            <Sparkles className="w-4 h-4" />
          </div>
          <div>
            <span className="text-lg font-bold tracking-tight text-slate-100">AutoApplyJOB</span>
            <p className="text-[10px] uppercase tracking-widest text-indigo-400/90 font-semibold">
              Spring AI • Multi-DB
            </p>
          </div>
        </div>

        <div className="mx-5 my-2 h-px bg-slate-800" />

        <nav className="px-3 py-2 space-y-1">
          {navItems.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.to === '/'}
                className={({ isActive }) =>
                  `flex items-center justify-between px-3.5 py-2.5 rounded-xl text-sm font-medium transition-all ${
                    isActive
                      ? 'bg-[#1a2340] text-slate-100 shadow-sm border border-indigo-500/20'
                      : 'text-slate-400 hover:bg-[#111827] hover:text-slate-200'
                  }`
                }
              >
                <span className="flex items-center gap-3">
                  <Icon className="w-4 h-4 shrink-0" />
                  <span>{item.label}</span>
                </span>
                {item.badge > 0 && (
                  <span className={`px-2 py-0.5 text-[11px] font-bold rounded-full border ${item.badgeColor}`}>
                    {item.badge}
                  </span>
                )}
              </NavLink>
            );
          })}
        </nav>
      </div>

      <div className="p-4">
        <div className="bg-[#111827] border border-slate-800 rounded-xl px-4 py-3 flex items-center gap-2.5">
          <span className={`w-2.5 h-2.5 rounded-full shrink-0 ${statusDotColor}`} />
          <span className="text-xs font-semibold text-slate-300 truncate">{statusLabel}</span>
        </div>
      </div>
    </aside>
  );
}
