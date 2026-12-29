import { useEffect, useState } from 'react';
import { RefreshCw, Radar, Search, ExternalLink, ClipboardList, FileText, Play } from 'lucide-react';
import { jobsApi } from '../api/client';
import { StatusBadge } from '../components/common/StatusBadge';
import { Button } from '../components/ui/Button';
import { Card, CardContent } from '../components/ui/Card';
import { Input } from '../components/ui/Input';
import { useToast } from '../components/ui/toastContext';

const STATUS_FILTERS = ['All', 'Applied', 'Applying', 'Interviewing', 'Suggested', 'Approval Needed', 'Skipped', 'Rejected'];

export function HistoryPage({ metrics }) {
  const toast = useToast();
  const [rows, setRows] = useState([]);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('All');
  const [selectedIds, setSelectedIds] = useState([]);
  const [loading, setLoading] = useState(false);
  const [scanning, setScanning] = useState(false);
  const [applyingSelected, setApplyingSelected] = useState(false);

  const metricsSyncKey = `${metrics?.applied ?? 0}:${metrics?.skipped ?? 0}:${metrics?.approvalNeeded ?? 0}:${metrics?.suggested ?? 0}:${metrics?.evaluatedToday ?? 0}`;

  const loadHistory = async () => {
    setLoading(true);
    try {
      const data = await jobsApi.getHistory();
      setRows(data);
      setSelectedIds((prev) => prev.filter((id) => data.some((r) => r.id === id && r.status !== 'Applied')));
    } catch (err) {
      toast.error('Failed to load history', err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let active = true;
    jobsApi
      .getHistory()
      .then((data) => {
        if (!active) return;
        setRows(data);
        setSelectedIds((prev) => prev.filter((id) => data.some((r) => r.id === id && r.status !== 'Applied')));
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [metricsSyncKey]);

  const handleScanStatuses = async () => {
    setScanning(true);
    try {
      const res = await jobsApi.scanStatuses();
      toast.info(
        res.started ? 'Status scan started' : 'Status scan already active',
        res.started ? 'Portal updates will sync in the background.' : undefined,
      );
    } catch (err) {
      toast.error('Scan failed', err.response?.data?.detail || err.message);
    } finally {
      setScanning(false);
    }
  };

  const filtered = rows.filter((r) => {
    if (statusFilter !== 'All') {
      const s = (r.status || '').toLowerCase();
      if (!s.includes(statusFilter.toLowerCase())) return false;
    }
    if (!search.trim()) return true;
    const q = search.trim().toLowerCase();
    return [r.company, r.title, r.platform, r.status, r.detail]
      .filter(Boolean)
      .some((v) => v.toLowerCase().includes(q));
  });

  const selectableFiltered = filtered.filter((r) => r.status !== 'Applied' && r.status !== 'Applying');
  const allFilteredSelected =
    selectableFiltered.length > 0 && selectableFiltered.every((r) => selectedIds.includes(r.id));

  const toggleRowSelection = (id) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  };

  const toggleSelectAllFiltered = () => {
    if (allFilteredSelected) {
      const visibleSet = new Set(selectableFiltered.map((r) => r.id));
      setSelectedIds((prev) => prev.filter((id) => !visibleSet.has(id)));
    } else {
      setSelectedIds((prev) => {
        const merged = new Set(prev);
        selectableFiltered.forEach((r) => merged.add(r.id));
        return Array.from(merged);
      });
    }
  };

  const handleApplySelected = async () => {
    if (selectedIds.length === 0) return;
    setApplyingSelected(true);
    try {
      const res = await jobsApi.applySelected(selectedIds);
      toast.success(`Applying ${res.queued || selectedIds.length} selected job(s)`, res.message);
      setSelectedIds([]);
      await loadHistory();
    } catch (err) {
      toast.error('Apply selected failed', err.response?.data?.detail || err.message);
    } finally {
      setApplyingSelected(false);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
            <ClipboardList className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />
            <span>Applications</span>
          </h1>
          <p className="text-xs text-zinc-500 dark:text-zinc-400 mt-0.5 tabular-nums">
            {filtered.length} / {rows.length}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="relative w-56">
            <Search className="w-3.5 h-3.5 text-zinc-400 dark:text-zinc-500 absolute left-3 top-2.5" />
            <Input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Filter company, role..."
              className="pl-8 h-9 text-xs"
            />
          </div>
          <Button variant="outline" size="sm" loading={loading} onClick={loadHistory}>
            <RefreshCw className="w-3.5 h-3.5" />
            Refresh
          </Button>
          <Button variant="secondary" size="sm" loading={scanning} onClick={handleScanStatuses}>
            <Radar className="w-3.5 h-3.5" />
            Scan Statuses
          </Button>
          {selectedIds.length > 0 && (
            <Button variant="success" size="sm" loading={applyingSelected} onClick={handleApplySelected}>
              <Play className="w-3.5 h-3.5" />
              Apply Selected ({selectedIds.length})
            </Button>
          )}
          <a
            href={jobsApi.getExportPdfUrl(statusFilter, search)}
            className="inline-flex items-center justify-center gap-1.5 h-8 px-3 rounded-md bg-zinc-900 text-zinc-50 hover:bg-zinc-800 dark:bg-zinc-50 dark:text-zinc-950 dark:hover:bg-zinc-200 text-xs font-medium transition-colors"
          >
            <FileText className="w-3.5 h-3.5" />
            Export PDF
          </a>
        </div>
      </div>

      <div className="flex flex-wrap gap-1.5">
        {STATUS_FILTERS.map((filter) => (
          <button
            key={filter}
            type="button"
            onClick={() => setStatusFilter(filter)}
            className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors cursor-pointer border ${
              statusFilter === filter
                ? 'bg-zinc-900 text-zinc-50 border-zinc-900 dark:bg-zinc-800 dark:text-zinc-50 dark:border-zinc-600'
                : 'bg-white text-zinc-600 border-zinc-200 hover:text-zinc-950 dark:bg-zinc-950 dark:text-zinc-400 dark:border-zinc-800 dark:hover:text-zinc-200'
            }`}
          >
            {filter}
          </button>
        ))}
      </div>

      <Card className="overflow-hidden">
        <CardContent className="p-0">
          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="border-b border-zinc-200 text-xs font-medium text-zinc-500 bg-zinc-50 dark:border-zinc-800 dark:text-zinc-400 dark:bg-zinc-950">
                  <th className="py-2.5 pl-3 pr-1.5 w-8">
                    <input
                      type="checkbox"
                      aria-label="Select all pending applications"
                      checked={allFilteredSelected}
                      disabled={selectableFiltered.length === 0}
                      onChange={toggleSelectAllFiltered}
                      className="rounded border-zinc-300 dark:border-zinc-700 cursor-pointer"
                    />
                  </th>
                  <th className="py-2.5 px-2.5">Company</th>
                  <th className="py-2.5 px-2.5">Role</th>
                  <th className="py-2.5 px-2.5">Platform</th>
                  <th className="py-2.5 px-2.5">Status</th>
                  <th className="py-2.5 px-2.5">Detail</th>
                  <th className="py-2.5 px-2.5">URL</th>
                  <th className="py-2.5 px-2.5">Date</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70 text-sm">
                {filtered.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="py-12 text-center text-zinc-500 text-xs">
                      No applications yet
                    </td>
                  </tr>
                ) : (
                  filtered.map((row) => {
                    const careerMatch = row.detail?.match(/Career (?:Page|Link):\s*(https?:\/\/\S+)/i);
                    const applyUrl = careerMatch ? careerMatch[1] : row.url;
                    const canSelect = row.status !== 'Applied' && row.status !== 'Applying';
                    let urlLabel = '—';
                    if (applyUrl) {
                      try {
                        const parsed = new URL(applyUrl);
                        urlLabel = parsed.hostname.replace(/^www\./, '');
                      } catch {
                        urlLabel = applyUrl.slice(0, 20);
                      }
                    }
                    const formattedDate = row.createdAt
                      ? new Date(row.createdAt).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })
                      : '—';
                    const fullDateTooltip = row.createdAt ? new Date(row.createdAt).toLocaleString() : undefined;
                    return (
                      <tr key={row.id} className="hover:bg-zinc-50 dark:hover:bg-zinc-900/60 transition-colors">
                        <td className="py-2.5 pl-3 pr-1.5">
                          <input
                            type="checkbox"
                            aria-label={`Select ${row.title} at ${row.company}`}
                            disabled={!canSelect}
                            checked={selectedIds.includes(row.id)}
                            onChange={() => toggleRowSelection(row.id)}
                            className="rounded border-zinc-300 dark:border-zinc-700 cursor-pointer disabled:opacity-35 disabled:cursor-not-allowed"
                          />
                        </td>
                        <td className="py-2.5 px-2.5 font-medium text-zinc-900 dark:text-zinc-100 max-w-[100px] truncate" title={row.company}>
                          {row.company}
                        </td>
                        <td className="py-2.5 px-2.5 text-zinc-700 dark:text-zinc-300 max-w-[125px]">
                          {row.url ? (
                            <a
                              href={row.url}
                              target="_blank"
                              rel="noreferrer"
                              title={row.title}
                              className="inline-flex items-center gap-1 max-w-full hover:text-zinc-950 dark:hover:text-zinc-50 hover:underline"
                            >
                              <span className="truncate">{row.title}</span>
                              <ExternalLink className="w-3 h-3 shrink-0 text-zinc-400 dark:text-zinc-500" />
                            </a>
                          ) : (
                            <span className="block truncate" title={row.title}>{row.title}</span>
                          )}
                        </td>
                        <td className="py-2.5 px-2.5 text-xs text-zinc-500 dark:text-zinc-400 max-w-[75px] truncate">{row.platform}</td>
                        <td className="py-2.5 px-2.5 max-w-[125px] truncate">
                          <StatusBadge status={row.status} />
                        </td>
                        <td className="py-2.5 px-2.5 text-xs text-zinc-500 dark:text-zinc-400 max-w-[105px] truncate" title={row.detail}>
                          {row.detail || '—'}
                        </td>
                        <td className="py-2.5 px-2.5 text-xs max-w-[105px] whitespace-nowrap">
                          {applyUrl ? (
                            <a
                              href={applyUrl}
                              target="_blank"
                              rel="noreferrer"
                              title={applyUrl}
                              className="inline-flex items-center gap-1 max-w-full text-indigo-600 hover:text-indigo-700 dark:text-indigo-400 dark:hover:text-indigo-300 hover:underline font-mono"
                            >
                              <span className="truncate">{urlLabel}</span>
                              <ExternalLink className="w-3 h-3 shrink-0" />
                            </a>
                          ) : (
                            <span className="text-zinc-400">—</span>
                          )}
                        </td>
                        <td className="py-2.5 px-2.5 text-xs text-zinc-500 dark:text-zinc-400 whitespace-nowrap tabular-nums" title={fullDateTooltip}>
                          {formattedDate}
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
