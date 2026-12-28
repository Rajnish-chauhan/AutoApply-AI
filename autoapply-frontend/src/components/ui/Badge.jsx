const BADGE_VARIANTS = {
  default: 'bg-zinc-800/80 text-zinc-200 border-zinc-700/80',
  secondary: 'bg-zinc-900 text-zinc-400 border-zinc-800',
  success: 'bg-emerald-500/10 text-emerald-300 border-emerald-500/20',
  warning: 'bg-amber-500/10 text-amber-200 border-amber-500/20',
  destructive: 'bg-rose-500/10 text-rose-300 border-rose-500/20',
  info: 'bg-sky-500/10 text-sky-300 border-sky-500/20',
};

const DOT_TONES = {
  success: 'bg-emerald-400',
  warning: 'bg-amber-400',
  destructive: 'bg-rose-400',
  neutral: 'bg-zinc-500',
};

export function Badge({ children, variant = 'default', dot, className = '' }) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-xs font-medium leading-4 ${
        BADGE_VARIANTS[variant] || BADGE_VARIANTS.default
      } ${className}`}
    >
      {dot && <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${DOT_TONES[dot] || DOT_TONES.neutral}`} />}
      {children}
    </span>
  );
}
