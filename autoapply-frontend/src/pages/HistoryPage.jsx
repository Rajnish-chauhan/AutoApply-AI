import { useEffect, useState } from 'react';
import { RefreshCw, Radar, Download, Search, ExternalLink } from 'lucide-react';
import { jobsApi } from '../api/client';
import { StatusBadge } from '../components/common/StatusBadge';

export function HistoryPage() {
  const [rows, setRows] = useState([]);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(false);
  const [notice, setNotice] = useState('');

  const loadHistory = async () => {
    setLoading(true);
    try {
      const data = await jobsApi.getHistory();
      setRows(data);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let active = true;
    jobsApi.getHistory().then((data) => {
      if (active) setRows(data);
    });
    return () => {
      active = false;
    };
  }, []);

  const handleScanStatuses = async () => {
    try {
      const res = await jobsApi.scanStatuses();
      setNotice(
        res.started
          ? 'Status tracker started in background — portal statuses will sync shortly.'
          : 'Status tracker is already running.'
      );
    } catch (err) {
      setNotice(`Tracker error: ${err.message}`);
    }
  };

  const filtered = search.trim()
    ? rows.filter((r) =>
        [r.company, r.title, r.platform, r.status, r.detail]
          .filter(Boolean)
          .some((v) => v.toLowerCase().includes(search.trim().toLowerCase()))
      )
    : rows;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-xl font-bold text-slate-100">Application History</h1>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="w-3.5 h-3.5 text-slate-500 absolute left-3 top-2.5" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Filter history..."
              className="bg-[#0c1220] border border-slate-800 rounded-xl pl-8 pr-3 py-1.5 text-sm text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500"
            />
          </div>
          <button
            onClick={loadHistory}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#111827] border border-slate-800 hover:bg-[#1a2340] text-slate-300 text-xs font-semibold cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            Refresh
          </button>
          <button
            onClick={handleScanStatuses}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
          >
            <Radar className="w-3.5 h-3.5" />
            Scan Statuses
          </button>
          <a
            href={jobsApi.exportCsvUrl}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold"
          >
            <Download className="w-3.5 h-3.5" />
            Export CSV
          </a>
        </div>
      </div>

      {notice && (
        <div className="bg-indigo-950/60 border border-indigo-500/40 text-indigo-200 px-4 py-2.5 rounded-xl text-xs font-medium">
          {notice}
        </div>
      )}

      <div className="bg-[#111827] border border-slate-800/80 rounded-xl overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse">
            <thead>
              <tr className="border-b border-slate-800 text-xs font-semibold text-slate-400 bg-[#0c1220]">
                <th className="py-3 px-4">Company</th>
                <th className="py-3 px-4">Role</th>
                <th className="py-3 px-4">Platform</th>
                <th className="py-3 px-4">Status</th>
                <th className="py-3 px-4">Detail</th>
                <th className="py-3 px-4">Applied Date</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70 text-sm">
              {filtered.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-10 text-center text-slate-500 text-sm">
                    No job application history recorded yet.
                  </td>
                </tr>
              ) : (
                filtered.map((row) => (
                  <tr key={row.id} className="hover:bg-[#1a2340]/50 transition">
                    <td className="py-3 px-4 font-semibold text-slate-200">{row.company}</td>
                    <td className="py-3 px-4 text-slate-200">
                      <a
                        href={row.url}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1 hover:text-indigo-400"
                      >
                        <span>{row.title}</span>
                        <ExternalLink className="w-3 h-3 opacity-60" />
                      </a>
                    </td>
                    <td className="py-3 px-4 text-slate-300">{row.platform}</td>
                    <td className="py-3 px-4">
                      <StatusBadge status={row.status} />
                    </td>
                    <td className="py-3 px-4 text-slate-400 max-w-xs truncate" title={row.detail}>
                      {row.detail}
                    </td>
                    <td className="py-3 px-4 text-xs text-slate-400 whitespace-nowrap">
                      {row.createdAt ? new Date(row.createdAt).toLocaleString() : '—'}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
