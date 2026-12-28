import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  MessageCircle,
  Copy,
  Mail,
  RefreshCw,
  Search,
  Phone,
  RotateCcw,
  Save,
  Users,
} from 'lucide-react';
import { contactsApi } from '../api/client';
import { splitEmailSubjectAndBody } from '../utils/emailDraft';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Textarea } from '../components/ui/Input';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

export function ContactsPage() {
  const toast = useToast();
  const [activeTab, setActiveTab] = useState('directory');
  const [contacts, setContacts] = useState([]);
  const [outreachLogs, setOutreachLogs] = useState([]);
  const [drafts, setDrafts] = useState([]);
  const [smtpStatus, setSmtpStatus] = useState({ configured: false, senderEmail: '' });

  const [search, setSearch] = useState('');
  const [selected, setSelected] = useState(null);
  const [activeDraftId, setActiveDraftId] = useState(null);
  const [recipientEmail, setRecipientEmail] = useState('');
  const [subject, setSubject] = useState('');
  const [pitch, setPitch] = useState('');

  const [loading, setLoading] = useState(false);
  const [generating, setGenerating] = useState(false);
  const [savingDraft, setSavingDraft] = useState(false);
  const [sendingEmail, setSendingEmail] = useState(false);

  const loadDirectory = async (query = search) => {
    setLoading(true);
    try {
      const [contactList, logList, draftList, smtp] = await Promise.all([
        contactsApi.list(query),
        contactsApi.getOutreachLogs(),
        contactsApi.getDrafts(),
        contactsApi.getSmtpStatus(),
      ]);
      setContacts(contactList);
      setOutreachLogs(logList);
      setDrafts(draftList);
      setSmtpStatus(smtp);
    } catch (err) {
      toast.error('Failed to load contacts', err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let active = true;
    Promise.all([
      contactsApi.list(''),
      contactsApi.getOutreachLogs(),
      contactsApi.getDrafts(),
      contactsApi.getSmtpStatus(),
    ])
      .then(([contactList, logList, draftList, smtp]) => {
        if (!active) return;
        setContacts(contactList);
        setOutreachLogs(logList);
        setDrafts(draftList);
        setSmtpStatus(smtp);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const handleSearchChange = (val) => {
    setSearch(val);
    void loadDirectory(val);
  };

  const generatePitch = async (contact) => {
    setGenerating(true);
    setPitch(`Drafting outreach message for ${contact.recruiterName || 'Hiring Manager'} at ${contact.company}...`);
    try {
      const res = await contactsApi.generatePitch(contact.id);
      const parsed = splitEmailSubjectAndBody(res.pitch || '', `Application for ${contact.role}`);
      setSubject(parsed.subject);
      setPitch(parsed.body);
    } catch (err) {
      toast.error('Could not draft pitch', err.response?.data?.detail || err.message);
      setPitch('');
    } finally {
      setGenerating(false);
    }
  };

  const handleSelect = async (contact) => {
    setSelected(contact);
    const saved = drafts.find((d) => d.contactId === contact.id);
    if (saved) {
      setActiveDraftId(saved.id);
      setRecipientEmail(saved.recipientEmail || contact.email || '');
      setSubject(saved.subject || `Application for ${contact.role}`);
      setPitch(saved.body || '');
      return;
    }
    setActiveDraftId(null);
    setRecipientEmail(contact.email || '');
    setSubject(`Application for ${contact.role}`);
    await generatePitch(contact);
  };

  const handleSaveDraft = async () => {
    if (!selected) return;
    setSavingDraft(true);
    try {
      const saved = await contactsApi.saveDraft({
        id: activeDraftId,
        toEmail: recipientEmail.trim(),
        company: selected.company || '',
        role: selected.role || '',
        subject: subject.trim(),
        body: pitch,
        contactId: selected.id,
      });
      setActiveDraftId(saved.id);
      setDrafts(await contactsApi.getDrafts());
      toast.success('Draft saved');
    } catch (err) {
      toast.error('Failed to save draft', err.response?.data?.detail || err.message);
    } finally {
      setSavingDraft(false);
    }
  };

  const handleSendEmail = async () => {
    const email = recipientEmail.trim();
    const cleanSubject = subject.trim() || `Application for ${selected?.role || 'Open Role'}`;
    if (!selected || !email || !email.includes('@')) {
      toast.error('Valid recipient email required');
      return;
    }
    if (!pitch.trim()) {
      toast.error('Email body cannot be empty');
      return;
    }
    setSendingEmail(true);
    try {
      await contactsApi.sendEmail({
        toEmail: email,
        company: selected.company,
        role: selected.role,
        subject: cleanSubject,
        body: pitch,
        draftId: activeDraftId || null,
      });
      setActiveDraftId(null);
      toast.success(`Email sent to ${email}`);
      const [logs, nextDrafts] = await Promise.all([contactsApi.getOutreachLogs(), contactsApi.getDrafts()]);
      setOutreachLogs(logs);
      setDrafts(nextDrafts);
    } catch (err) {
      toast.error('Email delivery failed', err.response?.data?.detail || err.message);
    } finally {
      setSendingEmail(false);
    }
  };

  const copyText = async (text, label) => {
    if (!text) return;
    await navigator.clipboard.writeText(text);
    toast.success(`${label} copied to clipboard`);
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-3">
          <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
            <Users className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />
            <span>Contacts</span>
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

        <div className="flex flex-wrap items-center gap-2">
          {activeTab === 'directory' && (
            <div className="relative w-64">
              <Search className="w-3.5 h-3.5 text-zinc-400 dark:text-zinc-500 absolute left-3 top-2.5" />
              <Input
                type="text"
                value={search}
                onChange={(e) => handleSearchChange(e.target.value)}
                placeholder="Search company, HR, email..."
                className="pl-8 h-9 text-xs"
              />
            </div>
          )}
          <Button variant="outline" size="sm" loading={loading} onClick={() => loadDirectory(search)}>
            <RefreshCw className="w-3.5 h-3.5" />
            Refresh
          </Button>
        </div>
      </div>

      <div className="inline-grid grid-cols-2 gap-1 rounded-md border border-zinc-200 bg-zinc-100 dark:border-zinc-800 dark:bg-zinc-950 p-1">
        {[
          { id: 'directory', label: `Directory (${contacts.length})` },
          { id: 'logs', label: `Sent Emails (${outreachLogs.length})` },
        ].map((tab) => (
          <button
            key={tab.id}
            type="button"
            onClick={() => setActiveTab(tab.id)}
            className={`px-3 py-1.5 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
              activeTab === tab.id
                ? 'bg-white text-zinc-950 shadow-xs dark:bg-zinc-800 dark:text-zinc-50'
                : 'text-zinc-600 hover:text-zinc-950 dark:text-zinc-400 dark:hover:text-zinc-200'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {activeTab === 'directory' ? (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
          <Card className="lg:col-span-5 overflow-hidden flex flex-col h-[620px]">
            <div className="flex-1 overflow-y-auto">
              <table className="w-full text-left border-collapse">
                <thead className="sticky top-0 bg-zinc-50 border-b border-zinc-200 text-xs font-medium text-zinc-500 dark:bg-zinc-950 dark:border-zinc-800 dark:text-zinc-400">
                  <tr>
                    <th className="py-2.5 px-3">Company</th>
                    <th className="py-2.5 px-3">Role</th>
                    <th className="py-2.5 px-3">Contact</th>
                    <th className="py-2.5 px-3">Email</th>
                    <th className="py-2.5 px-3">Phone</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70 text-xs">
                  {contacts.length === 0 ? (
                    <tr>
                      <td colSpan={5} className="py-12 text-center text-zinc-500">
                        No contacts yet
                      </td>
                    </tr>
                  ) : (
                    contacts.map((c) => (
                      <tr
                        key={c.id}
                        onClick={() => handleSelect(c)}
                        className={`cursor-pointer transition-colors ${
                          selected?.id === c.id
                            ? 'bg-zinc-100 dark:bg-zinc-800/90'
                            : 'hover:bg-zinc-50 dark:hover:bg-zinc-900/70'
                        }`}
                      >
                        <td className="py-3 px-3 font-medium text-zinc-900 dark:text-zinc-100">{c.company}</td>
                        <td className="py-3 px-3 text-zinc-700 dark:text-zinc-300">{c.role}</td>
                        <td className="py-3 px-3 text-zinc-700 dark:text-zinc-300">{c.recruiterName}</td>
                        <td className="py-3 px-3 text-zinc-500 dark:text-zinc-400">{c.email || '—'}</td>
                        <td className="py-3 px-3 text-zinc-700 dark:text-zinc-300 tabular-nums">{c.phone || '—'}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </Card>

          <Card className="lg:col-span-7 flex flex-col h-[620px]">
            <CardHeader className="border-b border-zinc-200 dark:border-zinc-800/80 pb-3 flex-row items-center justify-between space-y-0">
              <div>
                <CardTitle icon={Mail}>{selected ? `${selected.role} · ${selected.company}` : 'Recruiter Details'}</CardTitle>
                {selected && (
                  <CardDescription>
                    {selected.recruiterName || 'Hiring Contact'} · {selected.platform}
                  </CardDescription>
                )}
              </div>
              {selected && (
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
                    icon={RotateCcw}
                    loading={generating}
                    onClick={() => generatePitch(selected)}
                    className="min-w-[92px]"
                  >
                    {generating ? 'Drafting...' : 'Redraft'}
                  </Button>
                </div>
              )}
            </CardHeader>

            <CardContent className="flex-1 min-h-0 flex flex-col gap-3 pt-4 overflow-y-auto">
              <div className="rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950 p-3 flex flex-wrap items-center justify-between gap-2">
                <div className="text-xs">
                  <span className="text-zinc-500 dark:text-zinc-400">Phone / WhatsApp: </span>
                  <span className="font-medium text-zinc-900 dark:text-zinc-100 tabular-nums">{selected?.phone || 'Not listed'}</span>
                </div>
                <div className="flex items-center gap-2">
                  <a
                    href={selected?.whatsappUrl || '#'}
                    target="_blank"
                    rel="noreferrer"
                    onClick={(e) => {
                      if (!selected?.whatsappUrl) e.preventDefault();
                    }}
                    className={`inline-flex items-center gap-1.5 h-8 px-3 rounded-md text-xs font-medium border transition-colors ${
                      selected?.whatsappUrl
                        ? 'border-emerald-200 bg-emerald-50 text-emerald-700 hover:bg-emerald-100 dark:border-emerald-500/25 dark:bg-emerald-500/10 dark:text-emerald-300 dark:hover:bg-emerald-500/20'
                        : 'border-zinc-200 bg-zinc-100 text-zinc-400 dark:border-zinc-800 dark:bg-zinc-900 dark:text-zinc-500 pointer-events-none'
                    }`}
                  >
                    <MessageCircle className="w-3.5 h-3.5" />
                    WhatsApp
                  </a>
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={!selected?.phone}
                    onClick={() => copyText(selected?.phone, 'Phone number')}
                  >
                    <Phone className="w-3.5 h-3.5" />
                    Copy
                  </Button>
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <Field label="To (Recipient Email)">
                  <div className="flex gap-2">
                    <Input
                      type="email"
                      disabled={!selected}
                      value={recipientEmail}
                      onChange={(e) => setRecipientEmail(e.target.value)}
                      placeholder="recruiter@company.com"
                      className="flex-1"
                    />
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={!recipientEmail}
                      onClick={() => copyText(recipientEmail, 'Email address')}
                    >
                      <Copy className="w-3.5 h-3.5" />
                    </Button>
                  </div>
                </Field>

                <Field label="Subject">
                  <Input
                    type="text"
                    disabled={!selected}
                    value={subject}
                    onChange={(e) => setSubject(e.target.value)}
                    placeholder="Application subject..."
                  />
                </Field>
              </div>

              <div className="flex-1 min-h-[160px] flex flex-col gap-1.5">
                <span className="text-xs font-medium text-zinc-700 dark:text-zinc-300">Message</span>
                <Textarea
                  value={pitch}
                  disabled={!selected}
                  onChange={(e) => setPitch(e.target.value)}
                  placeholder="Select a contact to generate or edit an outreach message..."
                  className="flex-1 resize-none leading-relaxed"
                />
              </div>

              <div className="flex justify-end">
                <Button
                  size="sm"
                  loading={sendingEmail}
                  disabled={!selected || !recipientEmail.trim() || !pitch.trim()}
                  onClick={handleSendEmail}
                >
                  <Mail className="w-3.5 h-3.5" />
                  Send Direct Email
                </Button>
              </div>
            </CardContent>
          </Card>
        </div>
      ) : (
        <Card className="overflow-hidden">
          <CardContent className="p-0">
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="border-b border-zinc-200 text-xs font-medium text-zinc-500 bg-zinc-50 dark:border-zinc-800 dark:text-zinc-400 dark:bg-zinc-950">
                    <th className="py-2.5 px-4">Recipient</th>
                    <th className="py-2.5 px-4">Company</th>
                    <th className="py-2.5 px-4">Role</th>
                    <th className="py-2.5 px-4">Subject</th>
                    <th className="py-2.5 px-4">Status</th>
                    <th className="py-2.5 px-4">Sent At</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200/80 dark:divide-zinc-800/70 text-sm">
                  {outreachLogs.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="py-12 text-center text-zinc-500 text-xs">
                        No sent emails yet
                      </td>
                    </tr>
                  ) : (
                    outreachLogs.map((item) => (
                      <tr key={item.id} className="hover:bg-zinc-50 dark:hover:bg-zinc-900/60 transition-colors">
                        <td className="py-3 px-4 font-medium text-zinc-900 dark:text-zinc-100">{item.recipientEmail}</td>
                        <td className="py-3 px-4 text-zinc-700 dark:text-zinc-300">{item.company || '—'}</td>
                        <td className="py-3 px-4 text-zinc-700 dark:text-zinc-300">{item.role || '—'}</td>
                        <td className="py-3 px-4 text-xs text-zinc-500 dark:text-zinc-400 max-w-xs truncate">{item.subject}</td>
                        <td className="py-3 px-4">
                          <Badge variant={item.deliveryStatus === 'SENT' ? 'success' : 'destructive'}>
                            {item.deliveryStatus}
                          </Badge>
                        </td>
                        <td className="py-3 px-4 text-xs text-zinc-400 whitespace-nowrap tabular-nums">
                          {item.sentAt ? new Date(item.sentAt).toLocaleString() : '—'}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
}
