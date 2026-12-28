import { NavLink } from 'react-router-dom';
import {
  LayoutGrid,
  ClipboardList,
  Send,
  ShieldAlert,
  Users,
  SlidersHorizontal,
  UserCircle,
  Link2,
  Briefcase,
  ExternalLink,
  X,
} from 'lucide-react';

export function Sidebar({ metrics, mobileOpen = false, onClose }) {
  const navGroups = [
    {
      label: 'Workspace',
      items: [
        { to: '/', label: 'Dashboard', icon: LayoutGrid },
        { to: '/history', label: 'Applications', icon: ClipboardList },
        {
          to: '/suggestions',
          label: 'Email Outreach',
          icon: Send,
          badge: metrics.suggested,
        },
        {
          to: '/approvals',
          label: 'Review Queue',
          icon: ShieldAlert,
          badge: metrics.approvalNeeded,
          badgeTone: 'warning',
        },
        { to: '/contacts', label: 'Contacts', icon: Users },
      ],
    },
    {
      label: 'Configuration',
      items: [
        { to: '/settings', label: 'AI & Preferences', icon: SlidersHorizontal },
        { to: '/profile', label: 'Resume & Profile', icon: UserCircle },
        { to: '/credentials', label: 'Connected Accounts', icon: Link2 },
      ],
    },
  ];

  const dotClass = metrics.botStopping
    ? 'bg-amber-500 dark:bg-amber-400 animate-pulse'
    : metrics.botPaused
      ? 'bg-amber-500 dark:bg-amber-400'
      : metrics.botRunning
        ? 'bg-emerald-500 dark:bg-emerald-400 animate-pulse'
        : 'bg-emerald-500';

  const statusText = metrics.botStopping
    ? 'Stopping...'
    : metrics.botPaused
      ? 'Paused'
      : metrics.botRunning
        ? metrics.currentStatus || 'Running'
        : 'Ready';

  const content = (
    <div className="flex flex-col justify-between h-full">
      <div>
        <div className="flex items-center justify-between px-4 pt-5 pb-4">
          <div className="flex items-center gap-2.5">
            <div className="h-8 w-8 rounded-md bg-zinc-900 text-zinc-50 dark:bg-zinc-50 dark:text-zinc-950 flex items-center justify-center shrink-0">
              <Briefcase className="w-4 h-4" />
            </div>
            <span className="text-sm font-semibold tracking-tight text-zinc-900 dark:text-zinc-100">
              AutoApply AI
            </span>
          </div>
          {onClose && (
            <button
              type="button"
              onClick={onClose}
              className="lg:hidden p-1.5 rounded-md text-zinc-500 hover:bg-zinc-100 hover:text-zinc-950 dark:text-zinc-400 dark:hover:bg-zinc-900 dark:hover:text-zinc-100 cursor-pointer"
              aria-label="Close navigation"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>

        <div className="mx-4 h-px bg-zinc-200 dark:bg-zinc-800/80" />

        <nav className="px-3 py-4 space-y-5">
          {navGroups.map((group) => (
            <div key={group.label} className="space-y-1">
              <p className="px-3 pb-1 text-[11px] font-medium text-zinc-500">{group.label}</p>
              {group.items.map((item) => {
                const Icon = item.icon;
                return (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.to === '/'}
                    onClick={() => onClose && onClose()}
                    className={({ isActive }) =>
                      `flex items-center justify-between px-3 py-2 rounded-md text-sm transition-colors duration-150 ${
                        isActive
                          ? 'bg-zinc-200/80 text-zinc-950 font-medium dark:bg-zinc-800/90 dark:text-zinc-50'
                          : 'text-zinc-600 hover:bg-zinc-100 hover:text-zinc-950 dark:text-zinc-400 dark:hover:bg-zinc-900 dark:hover:text-zinc-100 font-normal'
                      }`
                    }
                  >
                    <span className="flex items-center gap-2.5 min-w-0">
                      <Icon className="w-4 h-4 shrink-0" />
                      <span className="truncate">{item.label}</span>
                    </span>
                    {item.badge > 0 && (
                      <span
                        className={`px-1.5 py-0.5 text-[11px] font-medium rounded-md tabular-nums ${
                          item.badgeTone === 'warning'
                            ? 'bg-amber-50 text-amber-700 border border-amber-200 dark:bg-amber-500/10 dark:text-amber-200 dark:border-amber-500/20'
                            : 'bg-zinc-100 text-zinc-700 border border-zinc-200 dark:bg-zinc-800 dark:text-zinc-200 dark:border-zinc-700'
                        }`}
                      >
                        {item.badge}
                      </span>
                    )}
                  </NavLink>
                );
              })}
            </div>
          ))}
        </nav>
      </div>

      <div className="p-3 space-y-2.5 border-t border-zinc-200 dark:border-zinc-800/80">
        <div className="rounded-md border border-zinc-200 bg-zinc-100/80 dark:border-zinc-800 dark:bg-zinc-900/60 px-3 py-2.5 flex items-center gap-2.5">
          <span className={`w-2 h-2 rounded-full shrink-0 ${dotClass}`} />
          <span className="text-xs text-zinc-700 dark:text-zinc-300 truncate">{statusText}</span>
        </div>

        <a
          href="https://rajnishsystems.in"
          target="_blank"
          rel="noreferrer"
          className="flex items-center justify-between px-2 py-1.5 rounded-md text-[11px] text-zinc-500 hover:text-zinc-800 dark:hover:text-zinc-300 transition-colors"
        >
          <span>By Rajnish Chauhan</span>
          <ExternalLink className="w-3 h-3" />
        </a>
      </div>
    </div>
  );

  return (
    <>
      <aside className="hidden lg:flex w-60 shrink-0 bg-white border-r border-zinc-200 dark:bg-[#09090b] dark:border-zinc-800 flex-col min-h-screen select-none">
        {content}
      </aside>

      {mobileOpen && (
        <div className="fixed inset-0 z-40 lg:hidden flex">
          <div className="fixed inset-0 bg-black/40 dark:bg-black/70" onClick={onClose} />
          <aside className="relative z-50 w-64 bg-white border-r border-zinc-200 dark:bg-[#09090b] dark:border-zinc-800 flex flex-col min-h-screen select-none">
            {content}
          </aside>
        </div>
      )}
    </>
  );
}
