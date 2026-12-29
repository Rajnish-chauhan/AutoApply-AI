import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Copy,
  FileText,
  ExternalLink,
  Check,
  Mail,
  RotateCcw,
  Paperclip,
  PenSquare,
  Save,
  Trash2,
  Sparkles,
  Send,
} from 'lucide-react';
import { aiApi, contactsApi, jobsApi } from '../api/client';
import { splitEmailSubjectAndBody } from '../utils/emailDraft';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Textarea } from '../components/ui/Input';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

export function SuggestionsPage({ refreshAll }) {
  const toast = useToast();
  const [leftTab, setLeftTab] = useState('queue');
  const [items, setItems] = useState([]);
  const [drafts, setDrafts] = useState([]);
  const [smtpStatus, setSmtpStatus] = useState({ configured: false, senderEmail: '' });

  // Active composer state: mode = 'suggestion' | 'draft' | 'compose'
  const [composerMode, setComposerMode] = useState(null);
  const [selectedJob, setSelectedJob] = useState(null);
  const [activeDraftId, setActiveDraftId] = useState(null);

  const [recipientEmail, setRecipientEmail] = useState('');
  const [company, setCompany] = useState('');
  const [role, setRole] = useState('');
  const [subject, setSubject] = useState('');
  const [body, setBody] = useState('');
  const [tailoredPdf, setTailoredPdf] = useState(null);

  const [generating, setGenerating] = useState(false);
  const [savingDraft, setSavingDraft] = useState(false);
  const [tailoringPdf, setTailoringPdf] = useState(false);
  const [sendingEmail, setSendingEmail] = useState(false);
  const [markingDone, setMarkingDone] = useState(false);

  const reloadWorkspace = async () => {
    const [queueData, draftsData, smtpData] = await Promise.all([
      jobsApi.getSuggestions(),
      contactsApi.getDrafts(),
      contactsApi.getSmtpStatus(),
    ]);
    setItems(queueData);
    setDrafts(draftsData);
    setSmtpStatus(smtpData);
    return { queueData, draftsData };
  };

  useEffect(() => {
    let active = true;
    Promise.all([jobsApi.getSuggestions(), contactsApi.getDrafts(), contactsApi.getSmtpStatus()])
      .then(([queueData, draftsData, smtpData]) => {
        if (!active) return;
        setItems(queueData);
        setDrafts(draftsData);
        setSmtpStatus(smtpData);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const extractEmailFromJob = (job) => {
    if (job?.suggestedEmail) return job.suggestedEmail;
    const match = (job?.detail || '').match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/);
    return match ? match[0] : '';
  };

  const restoreAttachment = (attachmentPath) => {
    if (!attachmentPath) return null;
    const fileName = attachmentPath.split(/[\\/]/).pop();
    return {
      filePath: attachmentPath,
      fileName,
      downloadUrl: `/api/ai/tailor-resume/download/${encodeURIComponent(fileName)}`,
    };
  };

  const generateAiDraft = async (targetRole, targetCompany, forceClearBody = false) => {
    const safeRole = targetRole?.trim();
    const safeCompany = targetCompany?.trim();
    if (!safeRole || !safeCompany) {
      toast.error('Company and Role required', 'Enter Company and Role before drafting with AI.');
      return;
    }
    setGenerating(true);
    if (forceClearBody) {
      setBody('Drafting outreach email...');
    }
    try {
      const res = await aiApi.generateCoverLetter(safeRole, safeCompany);
      const parsed = splitEmailSubjectAndBody(res.coverLetter || '', `Application for ${safeRole} - ${safeCompany}`);
      setSubject(parsed.subject);
      setBody(parsed.body);
    } catch (err) {
      toast.error('Draft generation failed', err.response?.data?.detail || err.message);
      if (forceClearBody) setBody('');
    } finally {
      setGenerating(false);
    }
  };

  const handleSelectJob = async (job) => {
    setComposerMode('suggestion');
    setSelectedJob(job);
    setTailoredPdf(null);
    setCompany(job.company || '');
    setRole(job.title || '');

    const savedDraft = drafts.find((d) => d.suggestionId === job.id);
    if (savedDraft) {
      setActiveDraftId(savedDraft.id);
      setRecipientEmail(savedDraft.recipientEmail || extractEmailFromJob(job));
      setSubject(savedDraft.subject || `Application for ${job.title}`);
      setBody(savedDraft.body || '');
      setTailoredPdf(restoreAttachment(savedDraft.attachmentPath));
      return;
    }

    setActiveDraftId(null);
    setRecipientEmail(extractEmailFromJob(job));
    setSubject(`Application for ${job.title}`);
    await generateAiDraft(job.title, job.company, true);
  };

  const handleSelectDraft = (draftItem) => {
    setComposerMode('draft');
    setActiveDraftId(draftItem.id);
    const matchingJob = draftItem.suggestionId ? items.find((j) => j.id === draftItem.suggestionId) || null : null;
    setSelectedJob(matchingJob);
    setRecipientEmail(draftItem.recipientEmail || '');
    setCompany(draftItem.company || '');
    setRole(draftItem.role || '');
    setSubject(draftItem.subject || '');
    setBody(draftItem.body || '');
    setTailoredPdf(restoreAttachment(draftItem.attachmentPath));
  };

  const handleStartCompose = () => {
    setComposerMode('compose');
    setSelectedJob(null);
    setActiveDraftId(null);
    setRecipientEmail('');
    setCompany('');
    setRole('');
    setSubject('');
    setBody('');
    setTailoredPdf(null);
  };

  const handleSaveDraft = async () => {
    if (!composerMode) return;
    setSavingDraft(true);
    try {
      const saved = await contactsApi.saveDraft({
        id: activeDraftId,
        toEmail: recipientEmail.trim(),
        company: company.trim(),
        role: role.trim(),
        subject: subject.trim(),
        body,
        attachmentPath: tailoredPdf?.filePath || null,
        suggestionId: selectedJob?.id || null,
      });
      setActiveDraftId(saved.id);
      await reloadWorkspace();
      toast.success('Draft saved');
    } catch (err) {
      toast.error('Failed to save draft', err.response?.data?.detail || err.message);
    } finally {
      setSavingDraft(false);
    }
  };

  const handleDeleteDraft = async (draftId) => {
    try {
      await contactsApi.deleteDraft(draftId);
      if (activeDraftId === draftId) {
        setActiveDraftId(null);
        if (composerMode === 'draft') {
          setComposerMode(null);
          setRecipientEmail('');
          setCompany('');
          setRole('');
          setSubject('');
          setBody('');
          setTailoredPdf(null);
        }
      }
      await reloadWorkspace();
      toast.success('Draft deleted');
    } catch (err) {
      toast.error('Could not delete draft', err.response?.data?.detail || err.message);
    }
  };

  const handleCopy = async () => {
    const fullText = subject.trim() ? `Subject: ${subject.trim()}\n\n${body}` : body;
    await navigator.clipboard.writeText(fullText);
    toast.success('Email copied to clipboard');
  };

  const handleTailorPdf = async () => {
    const targetRole = role.trim() || selectedJob?.title || 'Software Engineer';
    const targetCompany = company.trim() || selectedJob?.company || 'Target Company';
    setTailoringPdf(true);
    try {
      const res = await aiApi.tailorResume(targetRole, targetCompany, selectedJob?.detail || '');
      setTailoredPdf(res);
      toast.success('Tailored resume ready', `${res.fileName} attached.`);
    } catch (err) {
      toast.error('PDF tailoring failed', err.response?.data?.detail || err.message);
    } finally {
      setTailoringPdf(false);
    }
  };

  const openSafeExternalUrl = (raw) => {
    if (!raw || typeof raw !== 'string') return;
    const trimmed = raw.trim();
    if (/^(https?:\/\/|mailto:)/i.test(trimmed)) {
      window.open(trimmed, '_blank', 'noopener,noreferrer');
    }
  };

  const handleOpenTarget = () => {
    if (!selectedJob) return;
    if (selectedJob.careerUrl) {
      openSafeExternalUrl(selectedJob.careerUrl);
      return;
    }
    const detail = selectedJob.detail || '';
    if (detail.includes('Email resume to:')) {
      openSafeExternalUrl(`mailto:${detail.replace('Email resume to:', '').trim()}`);
    } else if (detail.includes('Career Page:')) {
      openSafeExternalUrl(detail.replace('Career Page:', '').trim());
    } else if (detail.includes('Career Link:')) {
      openSafeExternalUrl(detail.replace('Career Link:', '').trim());
    } else if (selectedJob.url) {
      openSafeExternalUrl(selectedJob.url);
    }
  };

  const handleOpenMailApp = () => {
    const to = encodeURIComponent(recipientEmail.trim());
    const sub = encodeURIComponent(subject.trim());
    const txt = encodeURIComponent(body);
    window.open(`mailto:${to}?subject=${sub}&body=${txt}`, '_blank');
  };

  const handleMarkDone = async () => {
    if (!selectedJob) return;
    setMarkingDone(true);
    try {
      await jobsApi.markSuggestionApplied(selectedJob.id);
      setComposerMode(null);
      setSelectedJob(null);
      setActiveDraftId(null);
      setRecipientEmail('');
      setCompany('');
      setRole('');
      setSubject('');
      setBody('');
      setTailoredPdf(null);
      toast.success('Marked as applied', 'Moved to Applications.');
      await reloadWorkspace();
      await refreshAll();
    } catch (err) {
      toast.error('Update failed', err.response?.data?.detail || err.message);
    } finally {
      setMarkingDone(false);
    }
  };

  const handleSendSmtp = async () => {
    const email = recipientEmail.trim();
    const cleanSubject = subject.trim();
    if (!email || !email.includes('@')) {
      toast.error('Valid recipient email required');
      return;
    }
    if (!cleanSubject || !body.trim()) {
      toast.error('Subject and message body are required');
      return;
    }
    setSendingEmail(true);
    try {
      await contactsApi.sendEmail({
        toEmail: email,
        company: company.trim() || selectedJob?.company || '',
        role: role.trim() || selectedJob?.title || '',
        subject: cleanSubject,
        body,
        attachmentPath: tailoredPdf?.filePath || null,
        suggestionId: selectedJob?.id || null,
        draftId: activeDraftId || null,
      });
      setComposerMode(null);
      setSelectedJob(null);
      setActiveDraftId(null);
      setRecipientEmail('');
      setCompany('');
      setRole('');
      setSubject('');
      setBody('');
      setTailoredPdf(null);
      toast.success(`Email sent to ${email}`);
      await reloadWorkspace();
      await refreshAll();
    } catch (err) {
      toast.error('Email delivery failed', err.response?.data?.detail || err.message);
    } finally {
      setSendingEmail(false);
    }
  };

  const composerOpen = composerMode !== null;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-3">
          <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
            <Send className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />
            <span>Email Outreach</span>
          </h1>
          <Link to="/credentials">
            <Badge
              variant={smtpStatus.configured ? 'success' : 'secondary'}
              dot={smtpStatus.configured ? 'success' : 'neutral'}
              className="hover:border-zinc-300 hover:text-zinc-900 dark:hover:border-zinc-700 dark:hover:text-zinc-200 transition-colors"
            >
              {smtpStatus.configured ? `Email Connected · ${smtpStatus.senderEmail}` : 'Connect Email (SMTP)'}
            </Badge>
          </Link>
        </div>

        <Button size="sm" onClick={handleStartCompose}>
          <PenSquare className="w-3.5 h-3.5" />
          Compose Email
        </Button>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <Card className="lg:col-span-5 overflow-hidden flex flex-col h-[640px]">
          <CardHeader className="border-b border-zinc-200 dark:border-zinc-800/80 pb-3 flex-row items-center justify-between space-y-0">
            <div className="inline-grid grid-cols-2 gap-1 rounded-md border border-zinc-200 bg-zinc-100 dark:border-zinc-800 dark:bg-zinc-950 p-1 w-full">
              {[
                { id: 'queue', label: `Pending (${items.length})` },
                { id: 'drafts', label: `Drafts (${drafts.length})` },
              ].map((t) => (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => setLeftTab(t.id)}
                  className={`py-1.5 px-3 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
                    leftTab === t.id
                      ? 'bg-white text-zinc-950 shadow-xs dark:bg-zinc-800 dark:text-zinc-50'
                      : 'text-zinc-600 hover:text-zinc-950 dark:text-zinc-400 dark:hover:text-zinc-200'
                  }`}
                >
                  {t.label}
                </button>
              ))}
            </div>
          </CardHeader>

          <div className="flex-1 overflow-y-auto">
            {leftTab === 'queue' ? (
              <table className="w-full text-left border-collapse">
                <thead className="sticky top-0 bg-zinc-50 border-b border-zinc-200 text-xs font-medium text-zinc-500 dark:bg-zinc-950 dark:border-zinc-800 dark:text-zinc-400">
                  <tr>
                    <th className="py-2.5 px-4">Company</th>
                    <th className="py-2.5 px-4">Role</th>
                    <th className="py-2.5 px-4">Target</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70 text-sm">
                  {items.length === 0 ? (
                    <tr>
                      <td colSpan={3} className="py-12 text-center text-zinc-500 text-xs">
                        Queue is empty. Click Compose Email to write directly.
                      </td>
                    </tr>
                  ) : (
                    items.map((job) => (
                      <tr
                        key={job.id}
                        onClick={() => handleSelectJob(job)}
                        className={`cursor-pointer transition-colors ${
                          selectedJob?.id === job.id
                            ? 'bg-zinc-100 dark:bg-zinc-800/90'
                            : 'hover:bg-zinc-50 dark:hover:bg-zinc-900/70'
                        }`}
                      >
                        <td className="py-3 px-4 font-medium text-zinc-900 dark:text-zinc-100">{job.company}</td>
                        <td className="py-3 px-4 text-zinc-700 dark:text-zinc-300">{job.title}</td>
                        <td className="py-3 px-4 text-xs text-zinc-500 dark:text-zinc-400 max-w-[160px] truncate">{job.detail}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            ) : (
              <div className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70">
                {drafts.length === 0 ? (
                  <p className="py-12 text-center text-zinc-500 text-xs">No saved email drafts</p>
                ) : (
                  drafts.map((d) => (
                    <div
                      key={d.id}
                      onClick={() => handleSelectDraft(d)}
                      className={`px-4 py-3 flex items-start justify-between gap-3 cursor-pointer transition-colors ${
                        activeDraftId === d.id
                          ? 'bg-zinc-100 dark:bg-zinc-800/90'
                          : 'hover:bg-zinc-50 dark:hover:bg-zinc-900/70'
                      }`}
                    >
                      <div className="min-w-0">
                        <p className="text-sm font-medium text-zinc-900 dark:text-zinc-100 truncate">
                          {d.subject || d.role || 'Untitled draft'}
                        </p>
                        <p className="text-xs text-zinc-500 dark:text-zinc-400 truncate mt-0.5">
                          {d.recipientEmail || 'No recipient'} · {d.company || 'Custom email'}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          void handleDeleteDraft(d.id);
                        }}
                        className="p-1.5 rounded text-zinc-400 hover:text-rose-600 hover:bg-zinc-100 dark:text-zinc-500 dark:hover:text-rose-400 dark:hover:bg-zinc-800 cursor-pointer shrink-0"
                        aria-label="Delete draft"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  ))
                )}
              </div>
            )}
          </div>
        </Card>

        <Card className="lg:col-span-7 flex flex-col h-[640px]">
          <CardHeader className="border-b border-zinc-200 dark:border-zinc-800/80 pb-3 flex-row items-center justify-between space-y-0">
            <CardTitle icon={composerMode === 'compose' ? PenSquare : Mail}>
              {composerMode === 'compose'
                ? 'Compose Email'
                : selectedJob
                  ? `${selectedJob.title} · ${selectedJob.company}`
                  : composerMode === 'draft'
                    ? subject || 'Saved Draft'
                    : 'Message Composer'}
            </CardTitle>

            {composerOpen && (
              <div className="flex items-center gap-1.5 shrink-0">
                <Button
                  variant="outline"
                  size="sm"
                  icon={Save}
                  loading={savingDraft}
                  onClick={handleSaveDraft}
                  className="min-w-[104px]"
                >
                  {savingDraft ? 'Saving...' : 'Save Draft'}
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  icon={selectedJob ? RotateCcw : Sparkles}
                  loading={generating}
                  onClick={() => generateAiDraft(role, company, false)}
                  className="min-w-[116px]"
                >
                  {generating ? 'Drafting...' : selectedJob ? 'Regenerate' : 'Draft with AI'}
                </Button>
              </div>
            )}
          </CardHeader>

          <CardContent className="flex-1 min-h-0 flex flex-col gap-3 pt-4">
            {(composerMode === 'compose' || composerMode === 'draft') && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <Field label="Company">
                  <Input
                    type="text"
                    value={company}
                    onChange={(e) => setCompany(e.target.value)}
                    placeholder="Acme Corp"
                  />
                </Field>
                <Field label="Role">
                  <Input
                    type="text"
                    value={role}
                    onChange={(e) => setRole(e.target.value)}
                    placeholder="Java Backend Engineer"
                  />
                </Field>
              </div>
            )}

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <Field
                label="To (Recipient Email)"
                hint={
                  selectedJob
                    ? extractEmailFromJob(selectedJob)
                      ? 'Auto-detected from listing'
                      : 'No HR email listed — enter manually or use Open URL'
                    : undefined
                }
              >
                <Input
                  type="email"
                  disabled={!composerOpen}
                  value={recipientEmail}
                  onChange={(e) => setRecipientEmail(e.target.value)}
                  placeholder="hiring@company.com"
                />
              </Field>

              <Field label="Subject">
                <Input
                  type="text"
                  disabled={!composerOpen}
                  value={subject}
                  onChange={(e) => setSubject(e.target.value)}
                  placeholder="Application for Java Developer"
                />
              </Field>
            </div>

            <div className="flex-1 min-h-0 flex flex-col gap-1.5">
              <span className="text-xs font-medium text-zinc-700 dark:text-zinc-300">Message</span>
              <Textarea
                value={body}
                disabled={!composerOpen}
                onChange={(e) => setBody(e.target.value)}
                placeholder="Select a pending item, open a saved draft, or click Compose Email to write..."
                className="flex-1 resize-none leading-relaxed"
              />
            </div>

            {tailoredPdf && (
              <div className="flex items-center justify-between gap-2 rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950 px-3 py-2 text-xs">
                <div className="flex items-center gap-2 min-w-0">
                  <Paperclip className="w-3.5 h-3.5 text-emerald-600 dark:text-emerald-400 shrink-0" />
                  <span className="truncate text-zinc-800 dark:text-zinc-200">{tailoredPdf.fileName}</span>
                  <Badge variant="success">Attached</Badge>
                </div>
                {tailoredPdf.downloadUrl && (
                  <a
                    href={tailoredPdf.downloadUrl}
                    target="_blank"
                    rel="noreferrer"
                    className="text-zinc-600 hover:text-zinc-950 dark:text-zinc-300 dark:hover:text-zinc-50 underline shrink-0"
                  >
                    Download PDF
                  </a>
                )}
              </div>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
              <div className="flex flex-wrap gap-2">
                <Button variant="secondary" size="sm" disabled={!composerOpen || !body || generating} onClick={handleCopy}>
                  <Copy className="w-3.5 h-3.5" />
                  Copy
                </Button>
                <Button variant="outline" size="sm" loading={tailoringPdf} disabled={!composerOpen} onClick={handleTailorPdf}>
                  <FileText className="w-3.5 h-3.5" />
                  Tailor PDF
                </Button>
                {selectedJob && (
                  <Button variant="outline" size="sm" onClick={handleOpenTarget}>
                    <ExternalLink className="w-3.5 h-3.5" />
                    Open URL
                  </Button>
                )}
                <Button variant="outline" size="sm" disabled={!composerOpen || !recipientEmail.trim()} onClick={handleOpenMailApp}>
                  <Send className="w-3.5 h-3.5" />
                  Mail App
                </Button>
              </div>

              <div className="flex flex-wrap gap-2">
                {selectedJob && (
                  <Button variant="outline" size="sm" loading={markingDone} onClick={handleMarkDone}>
                    <Check className="w-3.5 h-3.5" />
                    Mark Applied
                  </Button>
                )}
                <Button
                  size="sm"
                  loading={sendingEmail}
                  disabled={!composerOpen || !recipientEmail.trim() || !subject.trim() || !body.trim()}
                  onClick={handleSendSmtp}
                >
                  <Mail className="w-3.5 h-3.5" />
                  Send Email
                </Button>
              </div>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
