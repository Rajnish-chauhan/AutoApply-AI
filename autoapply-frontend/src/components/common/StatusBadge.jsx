const STATUS_STYLES = {
  Applied: 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30',
  'Manual Approval Apply': 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  Interviewing: 'bg-cyan-500/15 text-cyan-300 border-cyan-500/30',
  'Offer Received': 'bg-indigo-500/20 text-indigo-300 border-indigo-500/40',
  Suggested: 'bg-blue-500/15 text-blue-400 border-blue-500/30',
  'Approval Needed': 'bg-amber-500/15 text-amber-400 border-amber-500/30',
  Skipped: 'bg-slate-700/40 text-slate-300 border-slate-600/40',
  Rejected: 'bg-rose-500/15 text-rose-400 border-rose-500/30',
  'Not Selected': 'bg-rose-500/15 text-rose-400 border-rose-500/30',
  'Manual User Disapproval': 'bg-rose-500/15 text-rose-400 border-rose-500/30',
};

export function StatusBadge({ status }) {
  const cls = STATUS_STYLES[status] || 'bg-slate-800 text-slate-300 border-slate-700';
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold border ${cls}`}>
      {status}
    </span>
  );
}
