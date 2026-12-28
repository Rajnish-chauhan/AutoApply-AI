import { Loader2 } from 'lucide-react';

const VARIANTS = {
  default: 'bg-zinc-50 text-zinc-950 hover:bg-zinc-200 border border-transparent shadow-xs',
  secondary: 'bg-zinc-800 text-zinc-100 hover:bg-zinc-700 border border-zinc-700/80',
  outline: 'bg-transparent text-zinc-200 border border-zinc-800 hover:bg-zinc-900 hover:text-zinc-50',
  ghost: 'bg-transparent text-zinc-400 border border-transparent hover:bg-zinc-900 hover:text-zinc-100',
  destructive: 'bg-red-950/70 text-red-200 border border-red-900/70 hover:bg-red-900/80',
  success: 'bg-emerald-950/70 text-emerald-200 border border-emerald-800/70 hover:bg-emerald-900/80',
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
