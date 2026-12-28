import { useEffect, useState } from 'react';
import { Save, Upload, FileCheck } from 'lucide-react';
import { profileApi } from '../api/client';
import { TagChipInput } from '../components/common/TagChipInput';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Select } from '../components/ui/Input';
import { useToast } from '../components/ui/toastContext';

export function ProfilePage() {
  const toast = useToast();
  const [profile, setProfile] = useState(null);
  const [parsedResume, setParsedResume] = useState({});
  const [saving, setSaving] = useState(false);
  const [uploading, setUploading] = useState(false);

  useEffect(() => {
    let active = true;
    profileApi
      .get()
      .then((data) => {
        if (!active) return;
        setProfile(data.profile);
        setParsedResume(data.parsedResume || {});
      })
      .catch((err) => {
        if (active) toast.error('Failed to load profile', err.message);
      });
    return () => {
      active = false;
    };
  }, [toast]);

  if (!profile) {
    return (
      <div className="rounded-lg border border-zinc-800 bg-[#111114] p-6 text-sm text-zinc-400">
        Loading candidate profile...
      </div>
    );
  }

  const qa = profile.qaVault || {};
  const setQa = (patch) => setProfile({ ...profile, qaVault: { ...qa, ...patch } });

  const handleSave = async (e) => {
    e.preventDefault();
    setSaving(true);
    try {
      const cleanProfile = {
        ...profile,
        fullName: profile.fullName?.trim() ?? '',
        email: profile.email?.trim() ?? '',
        phone: profile.phone?.trim() ?? '',
        countryCode: profile.countryCode?.trim() ?? '',
        linkedinUrl: profile.linkedinUrl?.trim() ?? '',
        githubUrl: profile.githubUrl?.trim() ?? '',
        portfolioUrl: profile.portfolioUrl?.trim() ?? '',
        resumePath: profile.resumePath?.trim() ?? '',
        qaVault: {
          ...qa,
          experienceYears: qa.experienceYears?.trim() ?? '',
          currentCtc: qa.currentCtc?.trim() ?? '',
          expectedCtc: qa.expectedCtc?.trim() ?? '',
        },
      };
      const saved = await profileApi.save(cleanProfile);
      setProfile(saved);
      toast.success('Profile saved', 'Candidate details and QA answers updated.');
    } catch (err) {
      toast.error('Validation error', err.response?.data?.detail || err.message);
    } finally {
      setSaving(false);
    }
  };

  const handleUploadResume = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploading(true);
    try {
      const res = await profileApi.uploadResume(file);
      setProfile({ ...profile, resumePath: res.resumePath });
      setParsedResume({
        fileName: res.fileName,
        pageCount: res.pageCount,
        preview: res.preview,
      });
      toast.success(`Parsed ${res.fileName}`, `Indexed ${res.pageCount} page(s) for AI matching and chat.`);
    } catch (err) {
      toast.error('Upload failed', err.response?.data?.detail || err.message);
    } finally {
      setUploading(false);
    }
  };

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-5xl">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-zinc-50">Resume &amp; Profile</h1>
          <p className="text-xs text-zinc-400 mt-0.5">
            Used for form autofill, resume PDF parsing, cover letters, and match scoring.
          </p>
        </div>
        <Button type="submit" loading={saving}>
          <Save className="w-3.5 h-3.5" />
          Save Profile
        </Button>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Personal Details</CardTitle>
          <CardDescription>Contact details populated into job applications. All fields can be edited or left optional.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <Field label="Full Name (Optional)">
              <Input
                type="text"
                value={profile.fullName ?? ''}
                onChange={(e) => setProfile({ ...profile, fullName: e.target.value })}
                placeholder="Your Full Name"
              />
            </Field>
            <Field label="Email Address (Optional)">
              <Input
                type="email"
                value={profile.email ?? ''}
                onChange={(e) => setProfile({ ...profile, email: e.target.value })}
                placeholder="you@example.com"
              />
            </Field>
            <Field
              label="Phone with Country Code (Optional)"
              hint="Enter dial code (e.g. +91) and phone number, or pick a quick dial code below."
              className="md:col-span-2"
            >
              <div className="space-y-2">
                <div className="flex flex-col sm:flex-row gap-2">
                  <Input
                    type="text"
                    value={profile.countryCode ?? ''}
                    onChange={(e) => setProfile({ ...profile, countryCode: e.target.value })}
                    placeholder="+91"
                    className="sm:w-28"
                    aria-label="Country Code"
                  />
                  <Input
                    type="text"
                    value={profile.phone ?? ''}
                    onChange={(e) => setProfile({ ...profile, phone: e.target.value })}
                    placeholder="Phone number (e.g. 9876543210)"
                    className="flex-1"
                    aria-label="Phone Number"
                  />
                </div>
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className="text-[11px] text-zinc-500">Quick dial codes:</span>
                  {['+91', '+1', '+44', '+61', '+65', '+971'].map((code) => (
                    <button
                      key={code}
                      type="button"
                      onClick={() => setProfile({ ...profile, countryCode: code })}
                      className={`rounded border px-2 py-0.5 text-[11px] font-medium transition-colors cursor-pointer ${
                        profile.countryCode === code
                          ? 'border-zinc-400 bg-zinc-800 text-zinc-100'
                          : 'border-zinc-800 bg-zinc-950 text-zinc-400 hover:border-zinc-700 hover:text-zinc-200'
                      }`}
                    >
                      {code}
                    </button>
                  ))}
                </div>
              </div>
            </Field>
          </div>

          <div className="flex items-center justify-between gap-3 pt-3 border-t border-zinc-800/70">
            <span className="text-[11px] text-zinc-500">Save personal contact and country code updates directly.</span>
            <Button type="submit" size="sm" loading={saving}>
              <Save className="w-3.5 h-3.5" />
              Save
            </Button>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Links &amp; Resume PDF (Optional)</CardTitle>
          <CardDescription>Upload a PDF resume to parse and index into semantic context.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <Field label="LinkedIn URL (Optional)">
              <Input
                type="text"
                value={profile.linkedinUrl || ''}
                onChange={(e) => setProfile({ ...profile, linkedinUrl: e.target.value })}
                placeholder="https://linkedin.com/in/..."
              />
            </Field>
            <Field label="GitHub URL (Optional)">
              <Input
                type="text"
                value={profile.githubUrl || ''}
                onChange={(e) => setProfile({ ...profile, githubUrl: e.target.value })}
                placeholder="https://github.com/..."
              />
            </Field>
            <Field label="Portfolio Website (Optional)">
              <Input
                type="text"
                value={profile.portfolioUrl || ''}
                onChange={(e) => setProfile({ ...profile, portfolioUrl: e.target.value })}
                placeholder="https://rajnishsystems.in"
              />
            </Field>
            <Field label="Resume PDF (Optional)">
              <div className="flex gap-2">
                <Input
                  type="text"
                  value={profile.resumePath || ''}
                  onChange={(e) => setProfile({ ...profile, resumePath: e.target.value })}
                  className="flex-1"
                  placeholder="Upload PDF or enter local path"
                />
                <label className="inline-flex items-center gap-1.5 h-9 px-3 rounded-md border border-zinc-700 bg-zinc-800 hover:bg-zinc-700 text-zinc-100 text-xs font-medium cursor-pointer shrink-0 transition-colors">
                  <Upload className="w-3.5 h-3.5" />
                  {uploading ? 'Parsing...' : 'Upload PDF'}
                  <input type="file" accept="application/pdf" onChange={handleUploadResume} className="hidden" />
                </label>
              </div>
            </Field>
          </div>

          {parsedResume?.fileName && (
            <div className="rounded-md border border-zinc-800 bg-zinc-950 p-3.5 text-xs space-y-1.5">
              <div className="flex items-center gap-2 font-medium text-emerald-400">
                <FileCheck className="w-4 h-4 shrink-0" />
                <span>
                  Indexed Resume: {parsedResume.fileName} ({parsedResume.pageCount} pages)
                </span>
              </div>
              <p className="text-zinc-400 leading-relaxed line-clamp-2">{parsedResume.preview}</p>
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Application Form Answers</CardTitle>
          <CardDescription>Default responses used automatically during ATS screening questions.</CardDescription>
        </CardHeader>
        <CardContent className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <Field label="Total Experience (Years)">
            <Input
              type="text"
              value={qa.experienceYears ?? '1'}
              onChange={(e) => setQa({ experienceYears: e.target.value })}
              placeholder="e.g. 2 or 3.5"
            />
          </Field>
          <Field label="Notice Period">
            <Select value={qa.noticePeriod || 'Immediate'} onChange={(e) => setQa({ noticePeriod: e.target.value })}>
              {['Immediate', '15 Days', '30 Days', '45 Days', '60 Days', '90 Days'].map((n) => (
                <option key={n}>{n}</option>
              ))}
            </Select>
          </Field>
          <Field label="Current Compensation (LPA / Annual)">
            <Input
              type="text"
              value={qa.currentCtc ?? '0'}
              onChange={(e) => setQa({ currentCtc: e.target.value })}
            />
          </Field>
          <Field label="Expected Compensation">
            <Input
              type="text"
              value={qa.expectedCtc ?? '0'}
              onChange={(e) => setQa({ expectedCtc: e.target.value })}
            />
          </Field>
          <Field label="Authorized to Work">
            <Select value={qa.workAuthorization || 'Yes'} onChange={(e) => setQa({ workAuthorization: e.target.value })}>
              <option>Yes</option>
              <option>No</option>
            </Select>
          </Field>
          <Field label="Require Visa Sponsorship?">
            <Select
              value={qa.requireSponsorship || 'No'}
              onChange={(e) => setQa({ requireSponsorship: e.target.value })}
            >
              <option>No</option>
              <option>Yes</option>
            </Select>
          </Field>
          <Field label="Willing to Relocate">
            <Select value={qa.willingToRelocate || 'Yes'} onChange={(e) => setQa({ willingToRelocate: e.target.value })}>
              <option>Yes</option>
              <option>No</option>
            </Select>
          </Field>
          <Field label="Gender (Optional Disclosure)">
            <Select value={qa.gender || 'Decline to state'} onChange={(e) => setQa({ gender: e.target.value })}>
              <option>Decline to state</option>
              <option>Male</option>
              <option>Female</option>
              <option>Non-binary</option>
            </Select>
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Technical Skills</CardTitle>
        </CardHeader>
        <CardContent>
          <TagChipInput
            items={profile.skills || []}
            onChange={(skills) => setProfile({ ...profile, skills })}
            placeholder="e.g. Java 25, Spring Boot, PostgreSQL, React"
          />
        </CardContent>
      </Card>

      <div className="flex justify-end">
        <Button type="submit" size="lg" loading={saving}>
          <Save className="w-4 h-4" />
          Save Profile
        </Button>
      </div>
    </form>
  );
}
