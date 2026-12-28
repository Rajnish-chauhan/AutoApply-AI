export function Card({ children, className = '', ...props }) {
  return (
    <div
      className={`rounded-lg border border-zinc-200 bg-white text-zinc-950 shadow-xs dark:border-zinc-800 dark:bg-[#111114] dark:text-zinc-50 ${className}`}
      {...props}
    >
      {children}
    </div>
  );
}

export function CardHeader({ children, className = '' }) {
  return <div className={`flex flex-col gap-1 px-5 pt-5 pb-3 ${className}`}>{children}</div>;
}

export function CardTitle({ children, icon: Icon, className = '' }) {
  return (
    <h3 className={`inline-flex items-center gap-2 text-sm font-semibold tracking-tight text-zinc-900 dark:text-zinc-100 ${className}`}>
      {Icon && <Icon className="w-4 h-4 text-zinc-500 dark:text-zinc-400 shrink-0" />}
      <span>{children}</span>
    </h3>
  );
}

export function CardDescription({ children, className = '' }) {
  return <p className={`text-xs text-zinc-500 dark:text-zinc-400 leading-relaxed ${className}`}>{children}</p>;
}

export function CardContent({ children, className = '' }) {
  return <div className={`px-5 pb-5 ${className}`}>{children}</div>;
}
