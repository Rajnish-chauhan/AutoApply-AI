import { useEffect, useState } from 'react';
import { Save, Upload, FileCheck } from 'lucide-react';
import { profileApi } from '../api/client';
import { TagChipInput } from '../components/common/TagChipInput';

export function ProfilePage() {
  const [profile, setProfile] = useState(null);
  const [parsedResume, setParsedResume] = useState({});
  const [notice, setNotice] = useState('');
  const [uploading, setUploading] = useState(false);

  useEffect(() => {
    profileApi.get().then((data) => {
      setProfile(data.profile);
      setParsedResume(data.parsedResume || {});
    });
  }, []);

  if (!profile) {
    return <div className="text-sm text-slate-400 p-6">Loading candidate profile...</div>;
  }

  const qa = profile.qaVault || {};
  const setQa = (patch) => setProfile({ ...profile, qaVault: { ...qa, ...patch } });

  const handleSave = async (e) => {
    e.preventDefault();
    try {
      const saved = await profileApi.save(profile);
      setProfile(saved);
      setNotice('Candidate profile & ATS QA Vault saved to PostgreSQL!');
    } catch (err) {
      setNotice(`Validation error: ${err.response?.data?.detail || err.message}`);
    }
  };

  const handleUploadResume = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploading(true);
    setNotice('Uploading and parsing PDF resume via Spring AI into MongoDB...');
    try {
      const res = await profileApi.uploadResume(file);
      setProfile({ ...profile, resumePath: res.resumePath });
      setParsedResume({
        fileName: res.fileName,
        pageCount: res.pageCount,
        preview: res.preview,
      });
      setNotice(`Resume "${res.fileName}" parsed (${res.pageCount} pages) and indexed!`);
    } catch (err) {
      setNotice(`Upload failed: ${err.response?.data?.detail || err.message}`);
    } finally {
      setUploading(false);
    }
  };

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-5xl">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-xl font-bold text-slate-100">Candidate Profile</h1>
        {notice && (
          <span className="text-xs font-semibold px-3 py-1.5 rounded-lg bg-indigo-950/70 border border-indigo-500/40 text-indigo-200">
            {notice}
          </span>
        )}
      </div>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">Personal Information</h2>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Full Name</label>
            <input
              type="text"
              value={profile.fullName || ''}
              onChange={(e) => setProfile({ ...profile, fullName: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Email Address</label>
            <input
              type="email"
              value={profile.email || ''}
              onChange={(e) => setProfile({ ...profile, email: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Phone Number</label>
            <input
              type="text"
              value={profile.phone || ''}
              onChange={(e) => setProfile({ ...profile, phone: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Country Code</label>
            <input
              type="text"
              value={profile.countryCode || '+91'}
              onChange={(e) => setProfile({ ...profile, countryCode: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
        </div>
      </section>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">
          Online Presence &amp; Resume PDF
        </h2>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">LinkedIn URL</label>
            <input
              type="text"
              value={profile.linkedinUrl || ''}
              onChange={(e) => setProfile({ ...profile, linkedinUrl: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">GitHub URL</label>
            <input
              type="text"
              value={profile.githubUrl || ''}
              onChange={(e) => setProfile({ ...profile, githubUrl: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Portfolio Website</label>
            <input
              type="text"
              value={profile.portfolioUrl || ''}
              onChange={(e) => setProfile({ ...profile, portfolioUrl: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Resume PDF Path</label>
            <div className="flex gap-2">
              <input
                type="text"
                value={profile.resumePath || ''}
                onChange={(e) => setProfile({ ...profile, resumePath: e.target.value })}
                className="flex-1 rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
              />
              <label className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer">
                <Upload className="w-3.5 h-3.5" />
                {uploading ? 'Parsing...' : 'Upload PDF'}
                <input type="file" accept="application/pdf" onChange={handleUploadResume} className="hidden" />
              </label>
            </div>
          </div>
        </div>

        {parsedResume?.fileName && (
          <div className="bg-[#0c1220] border border-slate-800 rounded-xl p-3 text-xs text-slate-300 space-y-1">
            <div className="flex items-center gap-2 font-semibold text-emerald-400">
              <FileCheck className="w-4 h-4" />
              MongoDB Indexed Resume: {parsedResume.fileName} ({parsedResume.pageCount} pages)
            </div>
            <p className="text-slate-400 line-clamp-2">{parsedResume.preview}</p>
          </div>
        )}
      </section>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">
          Candidate QA Vault (Smart Form Memory)
        </h2>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Experience (Years) e.g. 2 or 3.5</label>
            <input
              type="text"
              value={qa.experienceYears || '1'}
              onChange={(e) => setQa({ experienceYears: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Notice Period</label>
            <select
              value={qa.noticePeriod || 'Immediate'}
              onChange={(e) => setQa({ noticePeriod: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              {['Immediate', '15 Days', '30 Days', '45 Days', '60 Days', '90 Days'].map((n) => (
                <option key={n}>{n}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Current Salary / CTC (e.g. 6 or 12.5)</label>
            <input
              type="text"
              value={qa.currentCtc || '0'}
              onChange={(e) => setQa({ currentCtc: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Expected Salary / CTC (e.g. 8 or 15.5)</label>
            <input
              type="text"
              value={qa.expectedCtc || '0'}
              onChange={(e) => setQa({ expectedCtc: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Authorized to Work?</label>
            <select
              value={qa.workAuthorization || 'Yes'}
              onChange={(e) => setQa({ workAuthorization: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              <option>Yes</option>
              <option>No</option>
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Willing to Relocate?</label>
            <select
              value={qa.willingToRelocate || 'Yes'}
              onChange={(e) => setQa({ willingToRelocate: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              <option>Yes</option>
              <option>No</option>
            </select>
          </div>
        </div>
      </section>

      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5">
        <TagChipInput
          label="Technical Skills"
          items={profile.skills || []}
          onChange={(skills) => setProfile({ ...profile, skills })}
        />
      </section>

      <button
        type="submit"
        className="inline-flex items-center gap-2 px-6 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold cursor-pointer"
      >
        <Save className="w-4 h-4" /> Save Profile
      </button>
    </form>
  );
}
