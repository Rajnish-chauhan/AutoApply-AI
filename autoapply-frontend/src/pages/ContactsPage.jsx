import { useEffect, useState } from 'react';
import { MessageCircle, Copy, Mail, RefreshCw, Search, Phone } from 'lucide-react';
import { contactsApi } from '../api/client';

export function ContactsPage() {
  const [contacts, setContacts] = useState([]);
  const [search, setSearch] = useState('');
  const [selected, setSelected] = useState(null);
  const [pitch, setPitch] = useState('');
  const [notice, setNotice] = useState('');

  const loadContacts = async (query = search) => {
    const data = await contactsApi.list(query);
    setContacts(data);
  };

  useEffect(() => {
    let active = true;
    contactsApi.list('').then((data) => {
      if (active) setContacts(data);
    });
    return () => {
      active = false;
    };
  }, []);

  const handleSearchChange = (val) => {
    setSearch(val);
    loadContacts(val);
  };

  const handleSelect = async (contact) => {
    setSelected(contact);
    setNotice('');
    setPitch(`Generating personalized pitch for ${contact.recruiterName || 'Hiring Manager'} at ${contact.company}...`);
    try {
      const res = await contactsApi.generatePitch(contact.id);
      setPitch(res.pitch);
    } catch (err) {
      setPitch(`Error generating pitch: ${err.message}`);
    }
  };

  const handleSendEmail = async () => {
    if (!selected?.email) {
      setNotice('No email address recorded for this recruiter.');
      return;
    }
    setNotice(`Sending email to ${selected.email}...`);
    try {
      await contactsApi.sendEmail({
        toEmail: selected.email,
        company: selected.company,
        role: selected.role,
        subject: `Application for ${selected.role}`,
        body: pitch,
      });
      setNotice(`Direct email sent to ${selected.email}!`);
    } catch (err) {
      setNotice(`SMTP Error: ${err.response?.data?.detail || err.message}`);
    }
  };

  const copyText = async (text, label) => {
    if (!text) return;
    await navigator.clipboard.writeText(text);
    setNotice(`${label} copied to clipboard.`);
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-xl font-bold text-slate-100">Recruiter Contacts &amp; Outreach</h1>
        <div className="flex items-center gap-2">
          <div className="relative">
            <Search className="w-3.5 h-3.5 text-slate-500 absolute left-3 top-2.5" />
            <input
              type="text"
              value={search}
              onChange={(e) => handleSearchChange(e.target.value)}
              placeholder="Search company, role, email, or phone..."
              className="bg-[#0c1220] border border-slate-800 rounded-xl pl-8 pr-3 py-1.5 text-sm text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500 w-72"
            />
          </div>
          <button
            onClick={() => loadContacts(search)}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#111827] border border-slate-800 hover:bg-[#1a2340] text-slate-300 text-xs font-semibold cursor-pointer"
          >
            <RefreshCw className="w-3.5 h-3.5" /> Refresh
          </button>
        </div>
      </div>

      {notice && (
        <div className="bg-indigo-950/60 border border-indigo-500/30 text-indigo-200 px-4 py-2 rounded-xl text-xs font-medium">
          {notice}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="bg-[#111827] border border-slate-800/80 rounded-xl overflow-hidden h-[600px] overflow-y-auto">
          <table className="w-full text-left border-collapse">
            <thead className="sticky top-0 bg-[#0c1220] border-b border-slate-800 text-xs font-semibold text-slate-400">
              <tr>
                <th className="py-3 px-3">Company</th>
                <th className="py-3 px-3">Role</th>
                <th className="py-3 px-3">HR</th>
                <th className="py-3 px-3">Email</th>
                <th className="py-3 px-3">Phone</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70 text-xs">
              {contacts.length === 0 ? (
                <tr>
                  <td colSpan={5} className="py-10 text-center text-slate-500 text-sm">
                    No recruiter contacts discovered yet.
                  </td>
                </tr>
              ) : (
                contacts.map((c) => (
                  <tr
                    key={c.id}
                    onClick={() => handleSelect(c)}
                    className={`cursor-pointer transition ${
                      selected?.id === c.id ? 'bg-indigo-600/20' : 'hover:bg-[#1a2340]/60'
                    }`}
                  >
                    <td className="py-3 px-3 font-semibold text-slate-200">{c.company}</td>
                    <td className="py-3 px-3 text-slate-300">{c.role}</td>
                    <td className="py-3 px-3 text-slate-300">{c.recruiterName}</td>
                    <td className="py-3 px-3 text-blue-300">{c.email || '—'}</td>
                    <td className="py-3 px-3 text-emerald-300">{c.phone || '—'}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        <div className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 flex flex-col gap-4 h-[600px] overflow-y-auto">
          <div>
            <h2 className="text-lg font-bold text-slate-100">
              {selected ? `${selected.role} @ ${selected.company}` : 'Select a Recruiter Contact'}
            </h2>
            <p className="text-xs text-slate-400">
              {selected
                ? `Recruiter: ${selected.recruiterName} • Platform: ${selected.platform}`
                : 'Extracted automatically from job listings via MySQL CRM'}
            </p>
          </div>

          <div className="bg-[#0c1220] border border-slate-800 rounded-xl p-3.5 space-y-2.5">
            <p className="text-xs font-semibold text-slate-300">
              Phone / WhatsApp: <span className="text-emerald-400">{selected?.phone || 'N/A'}</span>
            </p>
            <div className="flex flex-wrap gap-2">
              <a
                href={selected?.whatsappUrl || '#'}
                target="_blank"
                rel="noreferrer"
                onClick={(e) => {
                  if (!selected?.whatsappUrl) e.preventDefault();
                }}
                className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold ${
                  selected?.whatsappUrl
                    ? 'bg-emerald-600 hover:bg-emerald-500 text-white'
                    : 'bg-slate-800 text-slate-500 pointer-events-none'
                }`}
              >
                <MessageCircle className="w-3.5 h-3.5" /> Open WhatsApp Chat
              </a>
              <button
                onClick={() => copyText(selected?.phone, 'Phone number')}
                disabled={!selected?.phone}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#111827] border border-slate-700 text-slate-300 text-xs font-semibold cursor-pointer disabled:opacity-40"
              >
                <Phone className="w-3.5 h-3.5" /> Copy Number
              </button>
            </div>
          </div>

          <div className="bg-[#0c1220] border border-slate-800 rounded-xl p-3.5 space-y-2.5">
            <p className="text-xs font-semibold text-slate-300">
              Email Address: <span className="text-blue-400">{selected?.email || 'N/A'}</span>
            </p>
            <div className="flex flex-wrap gap-2">
              <button
                onClick={handleSendEmail}
                disabled={!selected?.email}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-40"
              >
                <Mail className="w-3.5 h-3.5" /> Send Direct Email
              </button>
              <button
                onClick={() => copyText(selected?.email, 'Email address')}
                disabled={!selected?.email}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#111827] border border-slate-700 text-slate-300 text-xs font-semibold cursor-pointer disabled:opacity-40"
              >
                <Copy className="w-3.5 h-3.5" /> Copy Email
              </button>
            </div>
          </div>

          <div className="flex-1 flex flex-col min-h-[180px]">
            <label className="text-xs font-bold text-slate-300 mb-2">
              Tailored Cold Email / Outreach Pitch
            </label>
            <textarea
              value={pitch}
              onChange={(e) => setPitch(e.target.value)}
              placeholder="Select a recruiter contact to draft a custom pitch..."
              className="flex-1 w-full bg-[#0c1220] border border-slate-800 rounded-xl p-3 text-sm text-slate-100 resize-none focus:outline-none focus:border-indigo-500"
            />
          </div>
        </div>
      </div>
    </div>
  );
}
