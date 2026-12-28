import { useEffect, useState } from 'react';
import { Save, ShieldCheck } from 'lucide-react';
import { credentialsApi } from '../api/client';

export function CredentialsPage() {
  const [form, setForm] = useState(null);
  const [passwords, setPasswords] = useState({
    indeedPassword: '',
    naukriPassword: '',
    linkedinPassword: '',
    smtpPassword: '',
  });
  const [notice, setNotice] = useState('');

  useEffect(() => {
    credentialsApi.get().then(setForm);
  }, []);

  if (!form) {
    return <div className="text-sm text-slate-400 p-6">Loading credentials...</div>;
  }

  const handleSave = async (e) => {
    e.preventDefault();
    try {
      const saved = await credentialsApi.save({
        ...form,
        ...passwords,
      });
      setForm(saved);
      setPasswords({ indeedPassword: '', naukriPassword: '', linkedinPassword: '', smtpPassword: '' });
      setNotice('Credentials encrypted with AES-256-GCM and stored in PostgreSQL!');
    } catch (err) {
      setNotice(`Error saving credentials: ${err.message}`);
    }
  };

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-4xl">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-100">Credentials &amp; SMTP</h1>
          <p className="text-xs text-slate-400 flex items-center gap-1 mt-0.5">
            <ShieldCheck className="w-3.5 h-3.5 text-emerald-400" />
            All secrets are AES-256-GCM encrypted at rest in PostgreSQL.
          </p>
        </div>
        {notice && (
          <span className="text-xs font-semibold px-3 py-1.5 rounded-lg bg-emerald-950/60 border border-emerald-500/30 text-emerald-300">
            {notice}
          </span>
        )}
      </div>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">
          Job Board Session Logins
        </h2>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Indeed Username / Email</label>
            <input
              type="text"
              value={form.indeedEmail || ''}
              onChange={(e) => setForm({ ...form, indeedEmail: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">
              Indeed Password {form.hasIndeedPassword && <span className="text-emerald-400">(Saved)</span>}
            </label>
            <input
              type="password"
              value={passwords.indeedPassword}
              onChange={(e) => setPasswords({ ...passwords, indeedPassword: e.target.value })}
              placeholder={form.hasIndeedPassword ? 'Leave blank to keep saved...' : 'Enter password...'}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>

          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Naukri Username / Email</label>
            <input
              type="text"
              value={form.naukriEmail || ''}
              onChange={(e) => setForm({ ...form, naukriEmail: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">
              Naukri Password {form.hasNaukriPassword && <span className="text-emerald-400">(Saved)</span>}
            </label>
            <input
              type="password"
              value={passwords.naukriPassword}
              onChange={(e) => setPasswords({ ...passwords, naukriPassword: e.target.value })}
              placeholder={form.hasNaukriPassword ? 'Leave blank to keep saved...' : 'Enter password...'}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>

          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">LinkedIn Username / Email</label>
            <input
              type="text"
              value={form.linkedinEmail || ''}
              onChange={(e) => setForm({ ...form, linkedinEmail: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">
              LinkedIn Password {form.hasLinkedinPassword && <span className="text-emerald-400">(Saved)</span>}
            </label>
            <input
              type="password"
              value={passwords.linkedinPassword}
              onChange={(e) => setPasswords({ ...passwords, linkedinPassword: e.target.value })}
              placeholder={form.hasLinkedinPassword ? 'Leave blank to keep saved...' : 'Enter password...'}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
        </div>
      </section>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">
          SMTP Outreach Mail Server
        </h2>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">SMTP Host (e.g. smtp.gmail.com)</label>
            <input
              type="text"
              value={form.smtpServer || ''}
              onChange={(e) => setForm({ ...form, smtpServer: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">SMTP Port (default 587)</label>
            <input
              type="number"
              value={form.smtpPort || 587}
              onChange={(e) => setForm({ ...form, smtpPort: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Sender Email Address</label>
            <input
              type="email"
              value={form.smtpEmail || ''}
              onChange={(e) => setForm({ ...form, smtpEmail: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">
              Email App Password {form.hasSmtpPassword && <span className="text-emerald-400">(Saved)</span>}
            </label>
            <input
              type="password"
              value={passwords.smtpPassword}
              onChange={(e) => setPasswords({ ...passwords, smtpPassword: e.target.value })}
              placeholder={form.hasSmtpPassword ? 'Leave blank to keep saved...' : 'Enter app password...'}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
        </div>
      </section>

      <button
        type="submit"
        className="inline-flex items-center gap-2 px-6 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold cursor-pointer"
      >
        <Save className="w-4 h-4" /> Save Credentials
      </button>
    </form>
  );
}
