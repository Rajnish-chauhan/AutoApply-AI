import { useEffect, useState } from 'react';
import { Copy, FileText, ExternalLink, Check, Mail, Sparkles } from 'lucide-react';
import { aiApi, contactsApi, jobsApi } from '../api/client';

export function SuggestionsPage({ refreshAll }) {
  const [items, setItems] = useState([]);
  const [selected, setSelected] = useState(null);
  const [draft, setDraft] = useState('');
  const [generating, setGenerating] = useState(false);
  const [statusMsg, setStatusMsg] = useState('');

  const loadSuggestions = async () => {
    const data = await jobsApi.getSuggestions();
    setItems(data);
  };

  useEffect(() => {
    let active = true;
    jobsApi.getSuggestions().then((data) => {
      if (active) setItems(data);
    });
    return () => {
      active = false;
    };
  }, []);

  const handleSelect = async (job) => {
    setSelected(job);
    setStatusMsg('');
    setGenerating(true);
    setDraft('Generating customized cover letter draft...');
    try {
      const res = await aiApi.generateCoverLetter(job.title, job.company);
      setDraft(res.coverLetter);
    } catch (err) {
      setDraft(`Error generating cover letter: ${err.message}`);
    } finally {
      setGenerating(false);
    }
  };

  const handleCopy = async () => {
    await navigator.clipboard.writeText(draft);
    setStatusMsg('Cover letter draft copied to clipboard.');
  };

  const handleTailorPdf = async () => {
    if (!selected) return;
    setStatusMsg('Generating tailored resume PDF...');
    try {
      const res = await aiApi.tailorResume(selected.title, selected.company, selected.detail || '');
      setStatusMsg(`Tailored PDF created: ${res.fileName}`);
      window.open(res.downloadUrl, '_blank');
    } catch (err) {
      setStatusMsg(`PDF error: ${err.response?.data?.detail || err.message}`);
    }
  };

  const handleOpenTarget = () => {
    if (!selected) return;
    const detail = selected.detail || '';
    if (detail.includes('Email resume to:')) {
      const email = detail.replace('Email resume to:', '').trim();
      window.open(`mailto:${email}`, '_blank');
    } else if (detail.includes('Career Page:')) {
      window.open(detail.replace('Career Page:', '').trim(), '_blank');
    } else {
      window.open(selected.url, '_blank');
    }
  };

  const handleMarkDone = async () => {
    if (!selected) return;
    await jobsApi.markSuggestionApplied(selected.id);
    setSelected(null);
    setDraft('');
    setStatusMsg('Marked as Applied and moved to History.');
    await loadSuggestions();
    await refreshAll();
  };

  const handleSendSmtp = async () => {
    if (!selected) return;
    const match = (selected.detail || '').match(/[\w.-]+@[\w.-]+\.\w+/);
    if (!match) {
      setStatusMsg('No email recipient address found in target detail.');
      return;
    }
    const toEmail = match[0];
    setStatusMsg(`Sending SMTP email to ${toEmail}...`);
    try {
      await contactsApi.sendEmail({
        toEmail,
        company: selected.company,
        role: selected.title,
        subject: `Application for ${selected.title}`,
        body: draft,
        suggestionId: selected.id,
      });
      setSelected(null);
      setDraft('');
      setStatusMsg(`Email sent to ${toEmail} and moved to Applied History.`);
      await loadSuggestions();
      await refreshAll();
    } catch (err) {
      setStatusMsg(`SMTP failed: ${err.response?.data?.detail || err.message}`);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold text-slate-100">Career Suggestions</h1>
        {statusMsg && (
          <span className="text-xs font-medium text-emerald-300 bg-emerald-950/50 border border-emerald-500/30 px-3 py-1.5 rounded-lg">
            {statusMsg}
          </span>
        )}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="bg-[#111827] border border-slate-800/80 rounded-xl overflow-hidden h-[600px] overflow-y-auto">
          <table className="w-full text-left border-collapse">
            <thead className="sticky top-0 bg-[#0c1220] border-b border-slate-800 text-xs font-semibold text-slate-400">
              <tr>
                <th className="py-3 px-4">Company</th>
                <th className="py-3 px-4">Role</th>
                <th className="py-3 px-4">Target Email / URL</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70 text-sm">
              {items.length === 0 ? (
                <tr>
                  <td colSpan={3} className="py-10 text-center text-slate-500">
                    No suggested jobs pending.
                  </td>
                </tr>
              ) : (
                items.map((job) => (
                  <tr
                    key={job.id}
                    onClick={() => handleSelect(job)}
                    className={`cursor-pointer transition ${
                      selected?.id === job.id ? 'bg-indigo-600/20' : 'hover:bg-[#1a2340]/60'
                    }`}
                  >
                    <td className="py-3 px-4 font-semibold text-slate-200">{job.company}</td>
                    <td className="py-3 px-4 text-slate-200">{job.title}</td>
                    <td className="py-3 px-4 text-xs text-slate-400 max-w-[220px] truncate">{job.detail}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-4 flex flex-col h-[600px]">
          <div className="flex items-center gap-2 mb-3">
            <Sparkles className="w-4 h-4 text-purple-400" />
            <h2 className="text-sm font-bold text-slate-100">AI Cover Letter Draft</h2>
            <span className="px-2 py-0.5 text-[10px] font-bold rounded-md bg-purple-600 text-white">AUTO</span>
          </div>

          <textarea
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="Select a suggested job from the list to generate an AI cover letter..."
            className="flex-1 w-full bg-[#0c1220] border border-slate-800 rounded-xl p-3.5 text-sm text-slate-100 placeholder-slate-500 resize-none focus:outline-none focus:border-indigo-500 mb-3"
          />

          <div className="flex flex-wrap gap-2">
            <button
              onClick={handleCopy}
              disabled={!draft || generating}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-40"
            >
              <Copy className="w-3.5 h-3.5" /> Copy Draft
            </button>
            <button
              onClick={handleTailorPdf}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-amber-600 hover:bg-amber-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-40"
            >
              <FileText className="w-3.5 h-3.5" /> Tailor Resume PDF
            </button>
            <button
              onClick={handleOpenTarget}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-40"
            >
              <ExternalLink className="w-3.5 h-3.5" /> Open URL
            </button>
            <button
              onClick={handleMarkDone}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-indigo-500 text-indigo-300 hover:bg-indigo-500/20 text-xs font-semibold cursor-pointer disabled:opacity-40"
            >
              <Check className="w-3.5 h-3.5" /> Mark Done
            </button>
            <button
              onClick={handleSendSmtp}
              disabled={!selected}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-blue-600 hover:bg-blue-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-40"
            >
              <Mail className="w-3.5 h-3.5" /> Send Email
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
