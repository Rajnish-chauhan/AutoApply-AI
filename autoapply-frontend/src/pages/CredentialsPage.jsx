import { useEffect, useState } from 'react';
import {
  ShieldCheck,
  Eye,
  EyeOff,
  Link2,
  Globe,
  MailCheck,
  Zap,
  CheckCircle2,
  AlertCircle,
} from 'lucide-react';
import { credentialsApi } from '../api/client';
import { serializeSnapshot, hasUnsavedChanges } from '../utils/formState';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input } from '../components/ui/Input';
import { Badge } from '../components/ui/Badge';
import { StickyPageHeader } from '../components/layout/StickyPageHeader';
import { useToast } from '../components/ui/toastContext';

const EMAIL_PRESETS = [
  { label: 'Gmail', host: 'smtp.gmail.com', port: 587 },
  { label: 'Outlook / 365', host: 'smtp.office365.com', port: 587 },
  { label: 'Zoho Mail', host: 'smtp.zoho.com', port: 587 },
];

const HOST_REGEX = /^(?:localhost|(?:[a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}|(?:\d{1,3}\.){3}\d{1,3})$/;
const EMAIL_REGEX = /^[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}$/;

function validateSmtpInputs(hostRaw, portRaw, emailRaw, passwordRaw, hasSavedPassword) {
  const host = (hostRaw || '').trim();
  const email = (emailRaw || '').trim();
  const port = portRaw === '' ? 587 : Number(portRaw);

  if (!host || !HOST_REGEX.test(host)) {
    return 'Enter a valid SMTP server hostname (for example, smtp.gmail.com).';
  }
  if (!Number.isFinite(port) || port < 1 || port > 65535) {
    return 'SMTP port must be between 1 and 65535.';
  }
  if (!email || !EMAIL_REGEX.test(email)) {
    return 'Enter a valid sender email address (for example, you@gmail.com).';
  }
  if (!passwordRaw?.trim() && !hasSavedPassword) {
    return 'Enter your SMTP password or app password.';
  }
  return null;
}

export function CredentialsPage() {
  const toast = useToast();
  const [form, setForm] = useState(null);
  const [passwords, setPasswords] = useState({
    indeedPassword: '',
    naukriPassword: '',
    linkedinPassword: '',
    smtpPassword: '',
  });
  const [revealed, setRevealed] = useState({});
  const [saving, setSaving] = useState(false);
  const [testingSmtp, setTestingSmtp] = useState(false);
  const [smtpBanner, setSmtpBanner] = useState(null);
  const [savedSnapshot, setSavedSnapshot] = useState(null);
  const [savedSmtpBaseline, setSavedSmtpBaseline] = useState(null);

  const dirty = hasUnsavedChanges(form, savedSnapshot, passwords);

  const syncLoadedData = (data) => {
    setForm(data);
    setSavedSnapshot(serializeSnapshot(data));
    setSavedSmtpBaseline({
      smtpServer: (data.smtpServer || '').trim(),
      smtpPort: data.smtpPort ?? 587,
      smtpEmail: (data.smtpEmail || '').trim(),
    });
  };

  useEffect(() => {
    let active = true;
    credentialsApi
      .get()
      .then((data) => {
        if (active) syncLoadedData(data);
      })
      .catch((err) => {
        if (active) toast.error('Failed to load credentials', err.message);
      });
    return () => {
      active = false;
    };
  }, [toast]);

  if (!form) {
    return (
      <div className="rounded-lg border border-zinc-200 bg-white dark:border-zinc-800 dark:bg-[#111114] p-6 text-sm text-zinc-500 dark:text-zinc-400">
        Loading connected accounts...
      </div>
    );
  }

  const updateForm = (patch) => {
    setForm((prev) => ({ ...prev, ...patch }));
  };

  const updatePassword = (keyName, value) => {
    if (keyName === 'smtpPassword') {
      setSmtpBanner(null);
    }
    setPasswords((prev) => ({ ...prev, [keyName]: value }));
  };

  const toggleReveal = (key) => setRevealed((prev) => ({ ...prev, [key]: !prev[key] }));

  const smtpModifiedSinceLoad =
    !savedSmtpBaseline ||
    passwords.smtpPassword.trim().length > 0 ||
    (form.smtpServer || '').trim() !== savedSmtpBaseline.smtpServer ||
    Number(form.smtpPort === '' ? 587 : form.smtpPort) !== Number(savedSmtpBaseline.smtpPort) ||
    (form.smtpEmail || '').trim() !== savedSmtpBaseline.smtpEmail;

  const smtpFormatError = validateSmtpInputs(
    form.smtpServer,
    form.smtpPort,
    form.smtpEmail,
    passwords.smtpPassword,
    form.hasSmtpPassword,
  );

  const smtpConnected = Boolean(form.smtpVerified && !smtpModifiedSinceLoad && !smtpFormatError);
  const smtpHasAnyInput = Boolean(
    form.smtpServer?.trim() || form.smtpEmail?.trim() || form.hasSmtpPassword || passwords.smtpPassword.trim(),
  );

  const handleSave = async (e) => {
    e.preventDefault();
    const portNum = form.smtpPort === '' ? 587 : Number(form.smtpPort);
    if (!Number.isFinite(portNum) || portNum < 1 || portNum > 65535) {
      toast.error('Invalid email server port', 'Enter a valid port number between 1 and 65535.');
      return;
    }
    if (form.smtpEmail?.trim() && !EMAIL_REGEX.test(form.smtpEmail.trim())) {
      toast.error('Invalid sender email', 'Enter a valid email address or leave Sender Email blank.');
      return;
    }
    setSaving(true);
    try {
      const saved = await credentialsApi.save({
        ...form,
        indeedEmail: form.indeedEmail?.trim() || '',
        naukriEmail: form.naukriEmail?.trim() || '',
        linkedinEmail: form.linkedinEmail?.trim() || '',
        smtpServer: form.smtpServer?.trim() || '',
        smtpEmail: form.smtpEmail?.trim() || '',
        smtpPort: portNum,
        ...passwords,
      });
      syncLoadedData(saved);
      setPasswords({ indeedPassword: '', naukriPassword: '', linkedinPassword: '', smtpPassword: '' });
      toast.success('Connected accounts saved', 'All credentials are encrypted with AES-256-GCM at rest.');
    } catch (err) {
      toast.error('Failed to save accounts', err.response?.data?.detail || err.message);
    } finally {
      setSaving(false);
    }
  };

  const handleTestSmtp = async () => {
    const formatError = validateSmtpInputs(
      form.smtpServer,
      form.smtpPort,
      form.smtpEmail,
      passwords.smtpPassword,
      form.hasSmtpPassword,
    );
    if (formatError) {
      setSmtpBanner({ ok: false, text: formatError });
      toast.error('Invalid SMTP configuration', formatError);
      return;
    }

    const portNum = form.smtpPort === '' ? 587 : Number(form.smtpPort);
    setTestingSmtp(true);
    setSmtpBanner(null);
    try {
      const res = await credentialsApi.testSmtp({
        smtpServer: form.smtpServer?.trim() || '',
        smtpPort: portNum,
        smtpEmail: form.smtpEmail?.trim() || '',
        smtpPassword: passwords.smtpPassword,
      });
      setSmtpBanner({ ok: res.verified, text: res.message });
      if (res.verified) {
        const refreshed = await credentialsApi.get();
        syncLoadedData(refreshed);
        setPasswords((prev) => ({ ...prev, smtpPassword: '' }));
        toast.success('SMTP verified & connected', res.message);
      } else {
        setForm((prev) => ({ ...prev, smtpVerified: false }));
        toast.error('SMTP verification failed', res.message);
      }
    } catch (err) {
      const msg = err.response?.data?.detail || err.message;
      setSmtpBanner({ ok: false, text: msg });
      setForm((prev) => ({ ...prev, smtpVerified: false }));
      toast.error('SMTP verification failed', msg);
    } finally {
      setTestingSmtp(false);
    }
  };

  const renderSecretField = (label, keyName, hasSaved, placeholderText) => (
    <Field label={label}>
      <div className="relative">
        <Input
          type={revealed[keyName] ? 'text' : 'password'}
          value={passwords[keyName]}
          onChange={(e) => updatePassword(keyName, e.target.value)}
          placeholder={hasSaved ? 'Saved — leave blank to keep existing secret' : placeholderText}
          className="pr-10"
        />
        <button
          type="button"
          onClick={() => toggleReveal(keyName)}
          className="absolute right-2.5 top-2.5 text-zinc-400 hover:text-zinc-700 dark:hover:text-zinc-200 cursor-pointer"
          aria-label={`Toggle ${label} visibility`}
        >
          {revealed[keyName] ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
        </button>
      </div>
    </Field>
  );

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-4xl">
      <StickyPageHeader
        title="Connected Accounts"
        icon={Link2}
        meta={
          <p className="text-xs text-zinc-500 dark:text-zinc-400 flex items-center gap-1.5">
            <ShieldCheck className="w-3.5 h-3.5 text-emerald-600 dark:text-emerald-400" />
            AES-256-GCM encrypted at rest
          </p>
        }
        saveLabel="Save Credentials"
        saving={saving}
        dirty={dirty}
      />

      <Card>
        <CardHeader>
          <CardTitle icon={Globe}>Job Portal Accounts</CardTitle>
          <CardDescription>
            Sign-in credentials used by browser automation when applying on supported portals.
          </CardDescription>
        </CardHeader>
        <CardContent className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <Field label="Indeed Email / Username">
            <Input
              type="text"
              value={form.indeedEmail || ''}
              onChange={(e) => updateForm({ indeedEmail: e.target.value })}
              placeholder="you@example.com"
            />
          </Field>
          {renderSecretField('Indeed Password', 'indeedPassword', form.hasIndeedPassword, 'Enter password...')}

          <Field label="Naukri Email / Username">
            <Input
              type="text"
              value={form.naukriEmail || ''}
              onChange={(e) => updateForm({ naukriEmail: e.target.value })}
              placeholder="you@example.com"
            />
          </Field>
          {renderSecretField('Naukri Password', 'naukriPassword', form.hasNaukriPassword, 'Enter password...')}

          <Field label="LinkedIn Email / Username">
            <Input
              type="text"
              value={form.linkedinEmail || ''}
              onChange={(e) => updateForm({ linkedinEmail: e.target.value })}
              placeholder="you@example.com"
            />
          </Field>
          {renderSecretField('LinkedIn Password', 'linkedinPassword', form.hasLinkedinPassword, 'Enter password...')}
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="space-y-1.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <CardTitle icon={MailCheck}>Outbound Email (SMTP)</CardTitle>
            <Badge
              variant={smtpConnected ? 'success' : 'secondary'}
              dot={smtpConnected ? 'success' : 'neutral'}
            >
              {smtpConnected
                ? `Connected · ${form.smtpEmail}`
                : smtpHasAnyInput
                  ? 'Not Verified'
                  : 'Not Configured'}
            </Badge>
          </div>
          <CardDescription>
            Sender mailbox used to deliver emails from Email Outreach and Contacts. Test connection to verify.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className="text-[11px] text-zinc-500 mr-1">Provider presets:</span>
            {EMAIL_PRESETS.map((preset) => {
              const active = form.smtpServer?.trim().toLowerCase() === preset.host;
              return (
                <button
                  key={preset.label}
                  type="button"
                  onClick={() => {
                    setSmtpBanner(null);
                    updateForm({ smtpServer: preset.host, smtpPort: preset.port });
                  }}
                  className={`rounded border px-2.5 py-1 text-[11px] font-medium transition-colors cursor-pointer ${
                    active
                      ? 'border-zinc-900 bg-zinc-900 text-zinc-50 dark:border-zinc-400 dark:bg-zinc-800 dark:text-zinc-100'
                      : 'border-zinc-200 bg-white text-zinc-600 hover:border-zinc-300 hover:text-zinc-950 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-400 dark:hover:border-zinc-700 dark:hover:text-zinc-200'
                  }`}
                >
                  {preset.label}
                </button>
              );
            })}
          </div>

          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <Field label="Mail Server (SMTP Host)">
              <Input
                type="text"
                value={form.smtpServer || ''}
                onChange={(e) => {
                  setSmtpBanner(null);
                  updateForm({ smtpServer: e.target.value });
                }}
                placeholder="smtp.gmail.com"
              />
            </Field>
            <Field label="Server Port (TLS / SSL)">
              <Input
                type="number"
                min={1}
                max={65535}
                value={form.smtpPort ?? 587}
                onChange={(e) => {
                  setSmtpBanner(null);
                  const raw = e.target.value;
                  if (raw === '') {
                    updateForm({ smtpPort: '' });
                    return;
                  }
                  const parsed = Number.parseInt(raw, 10);
                  if (!Number.isNaN(parsed)) {
                    updateForm({ smtpPort: parsed });
                  }
                }}
              />
            </Field>
            <Field label="Sender Email">
              <Input
                type="email"
                value={form.smtpEmail || ''}
                onChange={(e) => {
                  setSmtpBanner(null);
                  updateForm({ smtpEmail: e.target.value });
                }}
                placeholder="you@gmail.com"
              />
            </Field>
            {renderSecretField('App Password', 'smtpPassword', form.hasSmtpPassword, '16-character app password')}
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <Button variant="secondary" loading={testingSmtp} onClick={handleTestSmtp}>
              <Zap className="w-3.5 h-3.5" />
              Test Connection
            </Button>
          </div>

          {smtpBanner && (
            <div
              className={`flex items-start gap-2.5 rounded-md border px-3.5 py-2.5 text-xs ${
                smtpBanner.ok
                  ? 'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-500/20 dark:bg-emerald-500/10 dark:text-emerald-200'
                  : 'border-rose-200 bg-rose-50 text-rose-800 dark:border-rose-500/20 dark:bg-rose-500/10 dark:text-rose-200'
              }`}
            >
              {smtpBanner.ok ? (
                <CheckCircle2 className="w-4 h-4 shrink-0 text-emerald-600 dark:text-emerald-400 mt-0.5" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0 text-rose-600 dark:text-rose-400 mt-0.5" />
              )}
              <span className="leading-relaxed break-words">{smtpBanner.text}</span>
            </div>
          )}
        </CardContent>
      </Card>
    </form>
  );
}
