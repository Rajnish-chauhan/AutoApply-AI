import { useEffect, useState } from 'react';
import { Save, ShieldCheck, Eye, EyeOff } from 'lucide-react';
import { credentialsApi } from '../api/client';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input } from '../components/ui/Input';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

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

  useEffect(() => {
    let active = true;
    credentialsApi
      .get()
      .then((data) => {
        if (active) setForm(data);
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
      <div className="rounded-lg border border-zinc-800 bg-[#111114] p-6 text-sm text-zinc-400">
        Loading saved credentials...
      </div>
    );
  }

  const toggleReveal = (key) => setRevealed((prev) => ({ ...prev, [key]: !prev[key] }));

  const handleSave = async (e) => {
    e.preventDefault();
    const portNum = form.smtpPort === '' ? 587 : Number(form.smtpPort);
    if (!Number.isFinite(portNum) || portNum < 1 || portNum > 65535) {
      toast.error('Invalid SMTP port', 'Enter a valid port number between 1 and 65535.');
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
      setForm(saved);
      setPasswords({ indeedPassword: '', naukriPassword: '', linkedinPassword: '', smtpPassword: '' });
      toast.success('Credentials saved', 'All passwords encrypted with AES-256-GCM at rest.');
    } catch (err) {
      toast.error('Failed to save credentials', err.response?.data?.detail || err.message);
    } finally {
      setSaving(false);
    }
  };

  const renderSecretField = (label, keyName, hasSaved, placeholderText) => (
    <Field
      label={
        <span className="inline-flex items-center gap-2">
          {label}
          {hasSaved && <Badge variant="success">Saved</Badge>}
        </span>
      }
    >
      <div className="relative">
        <Input
          type={revealed[keyName] ? 'text' : 'password'}
          value={passwords[keyName]}
          onChange={(e) => setPasswords({ ...passwords, [keyName]: e.target.value })}
          placeholder={hasSaved ? 'Leave blank to keep existing secret' : placeholderText}
          className="pr-10"
        />
        <button
          type="button"
          onClick={() => toggleReveal(keyName)}
          className="absolute right-2.5 top-2.5 text-zinc-400 hover:text-zinc-200 cursor-pointer"
          aria-label={`Toggle ${label} visibility`}
        >
          {revealed[keyName] ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
        </button>
      </div>
    </Field>
  );

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-4xl">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-zinc-50">Accounts &amp; SMTP</h1>
          <p className="text-xs text-zinc-400 flex items-center gap-1.5 mt-0.5">
            <ShieldCheck className="w-3.5 h-3.5 text-emerald-400" />
            Protected with AES-256-GCM encryption at rest.
          </p>
        </div>
        <Button type="submit" loading={saving}>
          <Save className="w-3.5 h-3.5" />
          Save Credentials
        </Button>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Job Board Sessions</CardTitle>
          <CardDescription>Optional portal credentials used when browser automation signs in.</CardDescription>
        </CardHeader>
        <CardContent className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <Field label="Indeed Email / Username">
            <Input
              type="text"
              value={form.indeedEmail || ''}
              onChange={(e) => setForm({ ...form, indeedEmail: e.target.value })}
            />
          </Field>
          {renderSecretField('Indeed Password', 'indeedPassword', form.hasIndeedPassword, 'Enter password...')}

          <Field label="Naukri Email / Username">
            <Input
              type="text"
              value={form.naukriEmail || ''}
              onChange={(e) => setForm({ ...form, naukriEmail: e.target.value })}
            />
          </Field>
          {renderSecretField('Naukri Password', 'naukriPassword', form.hasNaukriPassword, 'Enter password...')}

          <Field label="LinkedIn Email / Username">
            <Input
              type="text"
              value={form.linkedinEmail || ''}
              onChange={(e) => setForm({ ...form, linkedinEmail: e.target.value })}
            />
          </Field>
          {renderSecretField('LinkedIn Password', 'linkedinPassword', form.hasLinkedinPassword, 'Enter password...')}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Outbound SMTP Mailer</CardTitle>
          <CardDescription>Used for sending recruiter outreach pitches and direct resume emails.</CardDescription>
        </CardHeader>
        <CardContent className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <Field label="SMTP Host">
            <Input
              type="text"
              value={form.smtpServer || ''}
              onChange={(e) => setForm({ ...form, smtpServer: e.target.value })}
              placeholder="smtp.gmail.com"
            />
          </Field>
          <Field label="SMTP Port">
            <Input
              type="number"
              min={1}
              max={65535}
              value={form.smtpPort ?? 587}
              onChange={(e) => {
                const raw = e.target.value;
                if (raw === '') {
                  setForm({ ...form, smtpPort: '' });
                  return;
                }
                const parsed = Number.parseInt(raw, 10);
                if (!Number.isNaN(parsed)) {
                  setForm({ ...form, smtpPort: parsed });
                }
              }}
            />
          </Field>
          <Field label="Sender Email">
            <Input
              type="email"
              value={form.smtpEmail || ''}
              onChange={(e) => setForm({ ...form, smtpEmail: e.target.value })}
              placeholder="you@gmail.com"
            />
          </Field>
          {renderSecretField('App Password', 'smtpPassword', form.hasSmtpPassword, 'Enter SMTP app password...')}
        </CardContent>
      </Card>

      <div className="flex justify-end">
        <Button type="submit" size="lg" loading={saving}>
          <Save className="w-4 h-4" />
          Save Credentials
        </Button>
      </div>
    </form>
  );
}
