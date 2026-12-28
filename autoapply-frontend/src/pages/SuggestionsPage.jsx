import { useEffect, useState } from 'react';
import { Copy, FileText, ExternalLink, Check, Mail, RotateCcw, Paperclip } from 'lucide-react';
import { aiApi, contactsApi, jobsApi } from '../api/client';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Textarea } from '../components/ui/Input';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

export function SuggestionsPage({ refreshAll }) {
  const toast = useToast();
  const [items, setItems] = useState([]);
  const [selected, setSelected] = useState(null);
  const [draft, setDraft] = useState('');
  const [recipientEmail, setRecipientEmail] = useState('');
  const [tailoredPdf, setTailoredPdf] = useState(null);
  const [generating, setGenerating] = useState(false);
  const [tailoringPdf, setTailoringPdf] = useState(false);
  const [sendingEmail, setSendingEmail] = useState(false);
  const [markingDone, setMarkingDone] = useState(false);

  const reloadSuggestions = async () => {
    const data = await jobsApi.getSuggestions();
    setItems(data);
  };

  useEffect(() => {
    let active = true;
    jobsApi
      .getSuggestions()
      .then((data) => {
        if (active) setItems(data);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const generateDraft = async (job) => {
    setGenerating(true);
    try {
      const res = await aiApi.generateCoverLetter(job.title, job.company);
      setDraft(res.coverLetter || '');
    } catch (err) {
      toast.error('Draft generation failed', err.response?.data?.detail || err.message);
      setDraft('');
    } finally {
      setGenerating(false);
    }
  };

  const extractEmailFromJob = (job) => {
    if (job?.suggestedEmail) return job.suggestedEmail;
    const match = (job?.detail || '').match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/);
    return match ? match[0] : '';
  };

  const handleSelect = async (job) => {
    setSelected(job);
    setTailoredPdf(null);
    setRecipientEmail(extractEmailFromJob(job));
    setDraft('Drafting tailored cover letter...');
    await generateDraft(job);
  };

  const handleCopy = async () => {
    await navigator.clipboard.writeText(draft);
    toast.success('Copied draft to clipboard');
  };

  const handleTailorPdf = async () => {
    if (!selected) return;
    setTailoringPdf(true);
    try {
      const res = await aiApi.tailorResume(selected.title, selected.company, selected.detail || '');
      setTailoredPdf(res);
      toast.success('Tailored resume ready', `${res.fileName} will be attached if you send via email.`);
    } catch (err) {
      toast.error('PDF tailoring failed', err.response?.data?.detail || err.message);
    } finally {
      setTailoringPdf(false);
    }
  };

  const handleOpenTarget = () => {
    if (!selected) return;
    if (selected.careerUrl) {
      window.open(selected.careerUrl, '_blank');
      return;
    }
    const detail = selected.detail || '';
    if (detail.includes('Email resume to:')) {
      const email = detail.replace('Email resume to:', '').trim();
      window.open(`mailto:${email}`, '_blank');
    } else if (detail.includes('Career Page:')) {
      window.open(detail.replace('Career Page:', '').trim(), '_blank');
    } else if (detail.includes('Career Link:')) {
      window.open(detail.replace('Career Link:', '').trim(), '_blank');
    } else if (selected.url) {
      window.open(selected.url, '_blank');
    }
  };

  const handleMarkDone = async () => {
    if (!selected) return;
    setMarkingDone(true);
    try {
      await jobsApi.markSuggestionApplied(selected.id);
      setSelected(null);
      setDraft('');
      setRecipientEmail('');
      setTailoredPdf(null);
      toast.success('Marked as applied', 'Moved to Applications history.');
      await reloadSuggestions();
      await refreshAll();
    } catch (err) {
      toast.error('Update failed', err.response?.data?.detail || err.message);
    } finally {
      setMarkingDone(false);
    }
  };

  const handleSendSmtp = async () => {
    if (!selected) return;
    const email = recipientEmail.trim();
    if (!email || !email.includes('@')) {
      toast.error('Recipient email required', 'Enter a valid email address above before sending.');
      return;
    }
    setSendingEmail(true);
    try {
      await contactsApi.sendEmail({
        toEmail: email,
        company: selected.company,
        role: selected.title,
        subject: `Application for ${selected.title}`,
        body: draft,
        attachmentPath: tailoredPdf?.filePath || null,
        suggestionId: selected.id,
      });
      setSelected(null);
      setDraft('');
      setRecipientEmail('');
      setTailoredPdf(null);
      toast.success(`Email sent to ${email}`, 'Application logged in History.');
      await reloadSuggestions();
      await refreshAll();
    } catch (err) {
      toast.error('Email delivery failed', err.response?.data?.detail || err.message);
    } finally {
      setSendingEmail(false);
    }
  };

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold tracking-tight text-zinc-50">Outreach Queue</h1>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <Card className="lg:col-span-6 overflow-hidden flex flex-col h-[620px]">
          <CardHeader className="border-b border-zinc-800/80 pb-3">
            <CardTitle>Pending ({items.length})</CardTitle>
          </CardHeader>
          <div className="flex-1 overflow-y-auto">
            <table className="w-full text-left border-collapse">
              <thead className="sticky top-0 bg-zinc-950 border-b border-zinc-800 text-xs font-medium text-zinc-400">
                <tr>
                  <th className="py-2.5 px-4">Company</th>
                  <th className="py-2.5 px-4">Role</th>
                  <th className="py-2.5 px-4">Target</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-zinc-800/70 text-sm">
                {items.length === 0 ? (
                  <tr>
                    <td colSpan={3} className="py-12 text-center text-zinc-500 text-xs">
                      Queue is empty
                    </td>
                  </tr>
                ) : (
                  items.map((job) => (
                    <tr
                      key={job.id}
                      onClick={() => handleSelect(job)}
                      className={`cursor-pointer transition-colors ${
                        selected?.id === job.id ? 'bg-zinc-800/90' : 'hover:bg-zinc-900/70'
                      }`}
                    >
                      <td className="py-3 px-4 font-medium text-zinc-100">{job.company}</td>
                      <td className="py-3 px-4 text-zinc-300">{job.title}</td>
                      <td className="py-3 px-4 text-xs text-zinc-400 max-w-[190px] truncate">{job.detail}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </Card>

        <Card className="lg:col-span-6 flex flex-col h-[620px]">
          <CardHeader className="border-b border-zinc-800/80 pb-3 flex-row items-center justify-between space-y-0">
            <CardTitle>{selected ? `${selected.title} · ${selected.company}` : 'Composer'}</CardTitle>
            {selected && (
              <Button variant="ghost" size="sm" loading={generating} onClick={() => generateDraft(selected)}>
                <RotateCcw className="w-3.5 h-3.5" />
                Regenerate
              </Button>
            )}
          </CardHeader>

          <CardContent className="flex-1 min-h-0 flex flex-col gap-3 pt-4">
            <Field
              label="Recipient Email"
              hint={
                selected
                  ? extractEmailFromJob(selected)
                    ? 'Auto-detected recruiter email from listing'
                    : 'No HR email found on job post — use Open URL to apply on their portal, or type an HR email manually'
                  : undefined
              }
            >
              <Input
                type="email"
                disabled={!selected}
                value={recipientEmail}
                onChange={(e) => setRecipientEmail(e.target.value)}
                placeholder={selected && !extractEmailFromJob(selected) ? 'No email listed — enter manually or click Open URL' : 'hiring@company.com'}
              />
            </Field>

            <div className="flex-1 min-h-0 flex flex-col gap-1.5">
              <span className="text-xs font-medium text-zinc-300">Cover Letter</span>
              <Textarea
                value={draft}
                disabled={!selected}
                onChange={(e) => setDraft(e.target.value)}
                placeholder="Select a job to generate a draft..."
                className="flex-1 resize-none leading-relaxed"
              />
            </div>

            {tailoredPdf && (
              <div className="flex items-center justify-between gap-2 rounded-md border border-zinc-800 bg-zinc-950 px-3 py-2 text-xs">
                <div className="flex items-center gap-2 min-w-0">
                  <Paperclip className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                  <span className="truncate text-zinc-200">{tailoredPdf.fileName}</span>
                  <Badge variant="success">Attached</Badge>
                </div>
                <a
                  href={tailoredPdf.downloadUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="text-zinc-300 hover:text-zinc-50 underline shrink-0"
                >
                  Download PDF
                </a>
              </div>
            )}

            <div className="flex flex-wrap gap-2 pt-1">
              <Button variant="secondary" size="sm" disabled={!draft || generating} onClick={handleCopy}>
                <Copy className="w-3.5 h-3.5" />
                Copy Draft
              </Button>
              <Button variant="outline" size="sm" loading={tailoringPdf} disabled={!selected} onClick={handleTailorPdf}>
                <FileText className="w-3.5 h-3.5" />
                Tailor Resume PDF
              </Button>
              <Button variant="outline" size="sm" disabled={!selected} onClick={handleOpenTarget}>
                <ExternalLink className="w-3.5 h-3.5" />
                Open URL
              </Button>
              <Button variant="outline" size="sm" loading={markingDone} disabled={!selected} onClick={handleMarkDone}>
                <Check className="w-3.5 h-3.5" />
                Mark Applied
              </Button>
              <Button size="sm" loading={sendingEmail} disabled={!selected || !recipientEmail.trim()} onClick={handleSendSmtp}>
                <Mail className="w-3.5 h-3.5" />
                Send Email
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
