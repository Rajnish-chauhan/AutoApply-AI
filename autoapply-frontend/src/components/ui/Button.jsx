import { Loader2 } from 'lucide-react';

const VARIANTS = {
  default: 'bg-zinc-50 text-zinc-950 hover:bg-zinc-200 border border-transparent shadow-xs',
  secondary: 'bg-zinc-800 text-zinc-100 hover:bg-zinc-700 border border-zinc-700/80',
  outline: 'bg-transparent text-zinc-200 border border-zinc-800 hover:bg-zinc-900 hover:text-zinc-50',
  ghost: 'bg-transparent text-zinc-400 border border-transparent hover:bg-zinc-900 hover:text-zinc-100',
  destructive: 'bg-rose-500/10 text-rose-300 border border-rose-500/25 hover:bg-rose-500/20 hover:text-rose-200',
  success: 'bg-emerald-500/10 text-emerald-300 border border-emerald-500/25 hover:bg-emerald-500/20 hover:text-emerald-200',
};

const SIZES = {
  sm: 'h-8 px-3 text-xs rounded-md',
  md: 'h-9 px-4 text-sm rounded-md',
  lg: 'h-10 px-5 text-sm rounded-md',
  icon: 'h-9 w-9 rounded-md',
};

export function Button({
  children,
  variant = 'default',
  size = 'md',
  loading = false,
  disabled = false,
  className = '',
  type = 'button',
  ...props
}) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      className={`inline-flex items-center justify-center gap-2 font-medium whitespace-nowrap transition-colors duration-150 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 disabled:pointer-events-none disabled:opacity-50 cursor-pointer ${
        VARIANTS[variant] || VARIANTS.default
      } ${SIZES[size] || SIZES.md} ${className}`}
      {...props}
    >
      {loading && <Loader2 className="w-3.5 h-3.5 animate-spin shrink-0" />}
      {children}
    </button>
  );
}
