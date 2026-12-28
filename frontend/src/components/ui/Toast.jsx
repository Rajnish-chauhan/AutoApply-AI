import { useCallback, useMemo, useState } from 'react';
import { CheckCircle2, AlertCircle, AlertTriangle, Info, X } from 'lucide-react';
import { ToastContext } from './toastContext';

const STYLES = {
  success: {
    wrap: 'border-emerald-200 bg-white/95 text-zinc-900 dark:border-emerald-500/25 dark:bg-zinc-950/95 dark:text-zinc-100',
    icon: CheckCircle2,
    iconClass: 'text-emerald-600 dark:text-emerald-400',
  },
  warning: {
    wrap: 'border-indigo-200 bg-white/95 text-zinc-900 dark:border-indigo-500/30 dark:bg-zinc-950/95 dark:text-zinc-100',
    icon: AlertTriangle,
    iconClass: 'text-indigo-600 dark:text-indigo-400',
  },
  error: {
    wrap: 'border-rose-200 bg-white/95 text-zinc-900 dark:border-rose-500/25 dark:bg-zinc-950/95 dark:text-zinc-100',
    icon: AlertCircle,
    iconClass: 'text-rose-600 dark:text-rose-400',
  },
  info: {
    wrap: 'border-zinc-200 bg-white/95 text-zinc-900 dark:border-zinc-700 dark:bg-zinc-950/95 dark:text-zinc-100',
    icon: Info,
    iconClass: 'text-zinc-600 dark:text-zinc-300',
  },
};

export function ToastProvider({ children }) {
  const [items, setItems] = useState([]);

  const dismiss = useCallback((id) => {
    setItems((prev) => prev.filter((item) => item.id !== id));
  }, []);

  const push = useCallback((type, title, description = '') => {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    setItems((prev) => [...prev.slice(-4), { id, type, title, description }]);
    setTimeout(() => {
      setItems((prev) => prev.filter((item) => item.id !== id));
    }, 4200);
  }, []);

  const toast = useMemo(
    () => ({
      success: (title, description) => push('success', title, description),
      warning: (title, description) => push('warning', title, description),
      error: (title, description) => push('error', title, description),
      info: (title, description) => push('info', title, description),
    }),
    [push],
  );

  return (
    <ToastContext.Provider value={{ toast }}>
      {children}
      <div
        aria-live="polite"
        className="fixed bottom-4 right-4 z-50 flex flex-col gap-2 w-full max-w-sm pointer-events-none px-4 sm:px-0"
      >
        {items.map((item) => {
          const style = STYLES[item.type] || STYLES.info;
          const Icon = style.icon;
          return (
            <div
              key={item.id}
              className={`pointer-events-auto flex items-start gap-3 rounded-lg border px-4 py-3 shadow-lg backdrop-blur-sm transition-all duration-150 ${style.wrap}`}
            >
              <Icon className={`w-4 h-4 shrink-0 mt-0.5 ${style.iconClass}`} />
              <div className="flex-1 min-w-0">
                <p className="text-xs font-semibold text-zinc-900 dark:text-zinc-100 leading-snug">{item.title}</p>
                {item.description && (
                  <p className="text-xs text-zinc-500 dark:text-zinc-400 mt-0.5 leading-snug break-words">{item.description}</p>
                )}
              </div>
              <button
                type="button"
                onClick={() => dismiss(item.id)}
                className="text-zinc-400 hover:text-zinc-700 dark:text-zinc-500 dark:hover:text-zinc-200 transition-colors cursor-pointer"
                aria-label="Dismiss notification"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
          );
        })}
      </div>
    </ToastContext.Provider>
  );
}
