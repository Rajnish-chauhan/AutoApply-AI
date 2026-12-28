import { useEffect, useState } from 'react';
import { Check, X } from 'lucide-react';
import { jobsApi } from '../api/client';

export function ApprovalsPage({ refreshAll }) {
  const [queue, setQueue] = useState([]);
  const [selected, setSelected] = useState(null);
  const [notice, setNotice] = useState('');

  const loadQueue = async () => {
    const data = await jobsApi.getApprovals();
    setQueue(data);
  };

  useEffect(() => {
    let active = true;
    jobsApi.getApprovals().then((data) => {
      if (active) setQueue(data);
    });
    return () => {
      active = false;
    };
  }, []);

  const handleApprove = async () => {
    if (!selected) return;
    await jobsApi.approveJob(selected.id);
    setNotice(`Approved "${selected.title}" at ${selected.company} — applying in background.`);
    setSelected(null);
    await loadQueue();
    await refreshAll();
  };

  const handleReject = async () => {
    if (!selected) return;
    await jobsApi.rejectJob(selected.id);
    setNotice(`Rejected "${selected.title}" and marked as Manual User Disapproval.`);
    setSelected(null);
    await loadQueue();
    await refreshAll();
  };

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold text-slate-100">Doubt Queue Approvals</h1>
        {notice && (
          <span className="text-xs font-medium text-indigo-200 bg-indigo-950/60 border border-indigo-500/30 px-3 py-1.5 rounded-lg">
            {notice}
          </span>
        )}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="bg-[#111827] border border-slate-800/80 rounded-xl overflow-hidden h-[580px] overflow-y-auto">
          <table className="w-full text-left border-collapse">
            <thead className="sticky top-0 bg-[#0c1220] border-b border-slate-800 text-xs font-semibold text-slate-400">
              <tr>
                <th className="py-3 px-4">Company</th>
                <th className="py-3 px-4">Role</th>
                <th className="py-3 px-4">Score</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70 text-sm">
              {queue.length === 0 ? (
                <tr>
                  <td colSpan={3} className="py-10 text-center text-slate-500">
                    No borderline jobs or ATS form doubts waiting for approval.
                  </td>
                </tr>
              ) : (
                queue.map((job) => (
                  <tr
                    key={job.id}
                    onClick={() => setSelected(job)}
                    className={`cursor-pointer transition ${
                      selected?.id === job.id ? 'bg-indigo-600/20' : 'hover:bg-[#1a2340]/60'
                    }`}
                  >
                    <td className="py-3 px-4 font-semibold text-slate-200">{job.company}</td>
                    <td className="py-3 px-4 text-slate-200">{job.title}</td>
                    <td className="py-3 px-4 text-amber-400 font-bold">
                      {job.matchScore != null ? `${job.matchScore}%` : '—'}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-4 flex flex-col h-[580px]">
          <h2 className="text-sm font-bold text-slate-100 mb-3">Job Details Preview</h2>
          <div className="flex-1 bg-[#0c1220] border border-slate-800 rounded-xl p-4 overflow-y-auto text-sm text-slate-200 whitespace-pre-wrap mb-4">
            {selected ? (
              <>
                <p><strong className="text-slate-400">COMPANY:</strong> {selected.company}</p>
                <p><strong className="text-slate-400">ROLE:</strong> {selected.title}</p>
                <p><strong className="text-slate-400">MATCH SCORE:</strong> {selected.matchScore ?? '—'}%</p>
                <p><strong className="text-slate-400">SOURCE:</strong> {selected.platform}</p>
                <p className="break-all"><strong className="text-slate-400">URL:</strong> {selected.url}</p>
                <p className="mt-2 text-amber-300"><strong className="text-slate-400">REASON:</strong> {selected.aiReason}</p>
                <hr className="my-3 border-slate-800" />
                <p className="text-xs text-slate-300 leading-relaxed">{selected.detail}</p>
              </>
            ) : (
              <span className="text-slate-500">Select a job from the Doubt Queue to inspect AI reasoning.</span>
            )}
          </div>

          <div className="flex gap-3">
            <button
              onClick={handleApprove}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-sm font-semibold cursor-pointer disabled:opacity-40"
            >
              <Check className="w-4 h-4" /> Approve &amp; Apply
            </button>
            <button
              onClick={handleReject}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-sm font-semibold cursor-pointer disabled:opacity-40"
            >
              <X className="w-4 h-4" /> Reject &amp; Skip
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
