export function MetricCard({
  label,
  value,
  helper,
  icon: Icon,
  valueClassName = 'text-zinc-950 dark:text-zinc-50',
}) {
  return (
    <div className="rounded-lg border border-zinc-200 bg-white px-4 py-4 transition-colors duration-150 hover:border-zinc-300 dark:border-zinc-800 dark:bg-[#111114] dark:hover:border-zinc-700">
      <div className="flex items-center justify-between gap-2 mb-2">
        <span className="text-xs font-medium text-zinc-500 dark:text-zinc-400">{label}</span>
        {Icon && <Icon className="w-4 h-4 text-zinc-400 dark:text-zinc-500" />}
      </div>
      <div className={`text-2xl font-semibold tracking-tight tabular-nums ${valueClassName}`}>{value}</div>
      {helper && <p className="mt-1 text-[11px] text-zinc-500">{helper}</p>}
    </div>
  );
}
