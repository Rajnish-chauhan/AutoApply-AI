export function MetricCard({ label, value, accentClass, barClass }) {
  return (
    <div className="bg-[#111827] border border-slate-800/80 rounded-xl overflow-hidden shadow-sm">
      <div className={`h-1 w-full ${barClass}`} />
      <div className="p-4">
        <p className="text-xs font-semibold text-slate-400 mb-1">{label}</p>
        <p className={`text-2xl font-bold tracking-tight ${accentClass}`}>{value}</p>
      </div>
    </div>
  );
}
