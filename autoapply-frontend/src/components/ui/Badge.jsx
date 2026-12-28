const BADGE_VARIANTS = {
  default: 'bg-zinc-800 text-zinc-200 border-zinc-700',
  secondary: 'bg-zinc-900 text-zinc-400 border-zinc-800',
  success: 'bg-emerald-950/70 text-emerald-300 border-emerald-800/60',
  warning: 'bg-amber-950/70 text-amber-300 border-amber-800/60',
  destructive: 'bg-red-950/70 text-red-300 border-red-800/60',
  info: 'bg-sky-950/70 text-sky-300 border-sky-800/60',
};

export function Badge({ children, variant = 'default', className = '' }) {
  return (
    <span
      className={`inline-flex items-center gap-1 rounded-md border px-2 py-0.5 text-xs font-medium leading-4 ${
        BADGE_VARIANTS[variant] || BADGE_VARIANTS.default
      } ${className}`}
    >
      {children}
    </span>
  );
}
