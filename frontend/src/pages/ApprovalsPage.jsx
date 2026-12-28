import { useEffect, useState } from 'react';
import { Check, X, ExternalLink, ShieldAlert, Clock, FileText } from 'lucide-react';
import { jobsApi } from '../api/client';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardHeader, CardTitle } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

export function ApprovalsPage({ refreshAll }) {
  const toast = useToast();
  const [queue, setQueue] = useState([]);
  const [selected, setSelected] = useState(null);
  const [approving, setApproving] = useState(false);
  const [rejecting, setRejecting] = useState(false);

  const reloadQueue = async () => {
    const data = await jobsApi.getApprovals();
    setQueue(data);
  };

  useEffect(() => {
    let active = true;
    jobsApi
      .getApprovals()
      .then((data) => {
        if (active) setQueue(data);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const handleApprove = async () => {
    if (!selected) return;
    setApproving(true);
    try {
      await jobsApi.approveJob(selected.id);
      toast.success(`Approved ${selected.title}`, `Applying to ${selected.company} in background.`);
      setSelected(null);
      await reloadQueue();
      await refreshAll();
    } catch (err) {
      toast.error('Approval failed', err.response?.data?.detail || err.message);
    } finally {
      setApproving(false);
    }
  };

  const handleReject = async () => {
    if (!selected) return;
    setRejecting(true);
    try {
      await jobsApi.rejectJob(selected.id);
      toast.info(`Skipped ${selected.title}`, 'Recorded as manually rejected.');
      setSelected(null);
      await reloadQueue();
      await refreshAll();
    } catch (err) {
      toast.error('Reject failed', err.response?.data?.detail || err.message);
    } finally {
      setRejecting(false);
    }
  };

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
        <ShieldAlert className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />
        <span>Review Queue</span>
      </h1>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <Card className="lg:col-span-6 overflow-hidden flex flex-col h-[580px]">
          <CardHeader className="border-b border-zinc-200 dark:border-zinc-800/80 pb-3">
            <CardTitle icon={Clock}>Pending ({queue.length})</CardTitle>
          </CardHeader>
          <div className="flex-1 overflow-y-auto">
            <table className="w-full text-left border-collapse">
              <thead className="sticky top-0 bg-zinc-50 border-b border-zinc-200 text-xs font-medium text-zinc-500 dark:bg-zinc-950 dark:border-zinc-800 dark:text-zinc-400">
                <tr>
                  <th className="py-2.5 px-4">Company</th>
                  <th className="py-2.5 px-4">Role</th>
                  <th className="py-2.5 px-4">Match</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70 text-sm">
                {queue.length === 0 ? (
                  <tr>
                    <td colSpan={3} className="py-12 text-center text-zinc-500 text-xs">
                      No pending reviews
                    </td>
                  </tr>
                ) : (
                  queue.map((job) => (
                    <tr
                      key={job.id}
                      onClick={() => setSelected(job)}
                      className={`cursor-pointer transition-colors ${
                        selected?.id === job.id
                          ? 'bg-zinc-100 dark:bg-zinc-800/90'
                          : 'hover:bg-zinc-50 dark:hover:bg-zinc-900/70'
                      }`}
                    >
                      <td className="py-3 px-4 font-medium text-zinc-900 dark:text-zinc-100">{job.company}</td>
                      <td className="py-3 px-4 text-zinc-700 dark:text-zinc-300">{job.title}</td>
                      <td className="py-3 px-4">
                        <Badge variant="warning">
                          {job.matchScore != null ? `${job.matchScore}%` : '—'}
                        </Badge>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </Card>

        <Card className="lg:col-span-6 flex flex-col h-[580px]">
          <CardHeader className="border-b border-zinc-200 dark:border-zinc-800/80 pb-3">
            <CardTitle icon={FileText}>
              {selected ? `${selected.title} · ${selected.company}` : 'Application Details'}
            </CardTitle>
          </CardHeader>

          <CardContent className="flex-1 min-h-0 flex flex-col pt-4 gap-4">
            <div className="flex-1 rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950 p-4 overflow-y-auto text-sm space-y-3">
              {selected ? (
                <>
                  <div className="grid grid-cols-2 gap-3 text-xs">
                    <div>
                      <span className="text-zinc-500 block">Company</span>
                      <span className="text-zinc-900 dark:text-zinc-100 font-medium">{selected.company}</span>
                    </div>
                    <div>
                      <span className="text-zinc-500 block">Platform</span>
                      <span className="text-zinc-900 dark:text-zinc-100 font-medium">{selected.platform}</span>
                    </div>
                    <div>
                      <span className="text-zinc-500 block">Match Score</span>
                      <span className="text-zinc-900 dark:text-zinc-100 font-medium">{selected.matchScore ?? '—'}%</span>
                    </div>
                    <div>
                      <span className="text-zinc-500 block">Listing URL</span>
                      {selected.url ? (
                        <a
                          href={selected.url}
                          target="_blank"
                          rel="noreferrer"
                          className="inline-flex items-center gap-1 text-zinc-700 underline hover:text-zinc-950 dark:text-zinc-200 dark:hover:text-zinc-50"
                        >
                          Open <ExternalLink className="w-3 h-3" />
                        </a>
                      ) : (
                        <span className="text-zinc-500">—</span>
                      )}
                    </div>
                  </div>

                  <div className="border-t border-zinc-200 dark:border-zinc-800 pt-3">
                    <span className="text-xs font-medium text-zinc-500 dark:text-zinc-400 block mb-1">Evaluation Reason</span>
                    <p className="text-xs text-zinc-700 dark:text-zinc-200 leading-relaxed">{selected.aiReason || 'N/A'}</p>
                  </div>

                  {selected.detail && (
                    <div className="border-t border-zinc-200 dark:border-zinc-800 pt-3">
                      <span className="text-xs font-medium text-zinc-500 dark:text-zinc-400 block mb-1">Details</span>
                      <p className="text-xs text-zinc-700 dark:text-zinc-300 whitespace-pre-wrap leading-relaxed">{selected.detail}</p>
                    </div>
                  )}
                </>
              ) : (
                <p className="text-xs text-zinc-500 py-6 text-center">Select an item to preview</p>
              )}
            </div>

            <div className="flex items-center gap-2">
              <Button
                variant="success"
                loading={approving}
                disabled={!selected || rejecting}
                onClick={handleApprove}
              >
                <Check className="w-3.5 h-3.5" />
                Approve &amp; Apply
              </Button>
              <Button
                variant="destructive"
                loading={rejecting}
                disabled={!selected || approving}
                onClick={handleReject}
              >
                <X className="w-3.5 h-3.5" />
                Reject &amp; Skip
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
