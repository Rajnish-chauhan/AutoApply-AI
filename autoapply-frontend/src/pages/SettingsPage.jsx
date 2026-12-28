import { useEffect, useState } from 'react';
import {
  Zap,
  Plus,
  Eye,
  EyeOff,
  CheckCircle2,
  AlertCircle,
  SlidersHorizontal,
  Bot,
  Search,
  MapPin,
  ShieldCheck,
  Monitor,
} from 'lucide-react';
import { settingsApi } from '../api/client';
import { serializeSnapshot, hasUnsavedChanges } from '../utils/formState';
import { useTheme } from '../components/ui/themeContext';
import { ThemeToggle } from '../components/common/ThemeToggle';
import { TagChipInput } from '../components/common/TagChipInput';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Select } from '../components/ui/Input';
import { Switch } from '../components/ui/Switch';
import { Badge } from '../components/ui/Badge';
import { StickyPageHeader } from '../components/layout/StickyPageHeader';
import { useToast } from '../components/ui/toastContext';

const CLOUD_PRESETS = {
  'OpenAI / ChatGPT': { baseUrl: 'https://api.openai.com/v1', model: 'gpt-4o-mini' },
  DeepSeek: { baseUrl: 'https://api.deepseek.com/v1', model: 'deepseek-chat' },
  Groq: { baseUrl: 'https://api.groq.com/openai/v1', model: 'llama-3.3-70b-versatile' },
  'Google AI': { baseUrl: 'https://generativelanguage.googleapis.com/v1beta', model: 'gemini-2.5-flash' },
  'Anthropic Claude': { baseUrl: 'https://api.anthropic.com', model: 'claude-sonnet-4-20250514' },
  OpenRouter: { baseUrl: 'https://openrouter.ai/api/v1', model: 'openai/gpt-4o-mini' },
  'Custom Endpoint': { baseUrl: 'https://api.openai.com/v1', model: 'custom-model' },
};

function sanitizeApiKey(raw) {
  let clean = (raw || '').trim();
  if ((clean.startsWith('"') && clean.endsWith('"')) || (clean.startsWith("'") && clean.endsWith("'"))) {
    clean = clean.slice(1, -1).trim();
  }
  if (/^Bearer\s+/i.test(clean)) {
    clean = clean.replace(/^Bearer\s+/i, '').trim();
  }
  return clean;
}

function detectPresetFromKey(cleanKey) {
  if (cleanKey.startsWith('AIza')) return 'Google AI';
  if (cleanKey.startsWith('gsk_')) return 'Groq';
  if (cleanKey.startsWith('sk-ant-')) return 'Anthropic Claude';
  if (cleanKey.startsWith('sk-or-')) return 'OpenRouter';
  return null;
}

export function SettingsPage({ refreshAll }) {
  const toast = useToast();
  const { resolvedTheme } = useTheme();
  const [form, setForm] = useState(null);
  const [locations, setLocations] = useState({});
  const [country, setCountry] = useState('India');
  const [stateName, setStateName] = useState('All States');
  const [city, setCity] = useState('All Cities');
  const [cloudKeyInput, setCloudKeyInput] = useState('');
  const [cloudPassInput, setCloudPassInput] = useState('');
  const [showCloudSecret, setShowCloudSecret] = useState(false);

  const [saving, setSaving] = useState(false);
  const [savedSnapshot, setSavedSnapshot] = useState(null);
  const [testingOllama, setTestingOllama] = useState(false);
  const [testingCloud, setTestingCloud] = useState(false);
  const [testBanner, setTestBanner] = useState(null);

  const dirty = hasUnsavedChanges(form, savedSnapshot, { cloudKeyInput, cloudPassInput });

  useEffect(() => {
    let active = true;
    Promise.all([settingsApi.get(), settingsApi.getLocations()])
      .then(([s, locTree]) => {
        if (!active) return;
        setForm(s);
        setSavedSnapshot(serializeSnapshot(s));
        setLocations(locTree);
        const countries = Object.keys(locTree);
        if (countries.length > 0) {
          const c0 = countries[0];
          setCountry(c0);
          const s0 = Object.keys(locTree[c0])[0];
          setStateName(s0);
          setCity(locTree[c0][s0][0]);
        }
      })
      .catch((err) => {
        if (active) toast.error('Failed to load settings', err.message);
      });
    return () => {
      active = false;
    };
  }, [toast]);

  if (!form) {
    return (
      <div className="rounded-lg border border-zinc-200 bg-white dark:border-zinc-800 dark:bg-[#111114] p-6 text-sm text-zinc-500 dark:text-zinc-400">
        Loading workspace preferences...
      </div>
    );
  }

  const updateForm = (patch) => {
    setForm((prev) => ({ ...prev, ...patch }));
  };

  const validateSettings = (targetForm) => {
    const dailyApplyCap = targetForm.dailyApplyCap === '' ? 25 : Number(targetForm.dailyApplyCap);
    const minDelaySeconds = targetForm.minDelaySeconds === '' ? 15 : Number(targetForm.minDelaySeconds);
    const maxDelaySeconds = targetForm.maxDelaySeconds === '' ? 45 : Number(targetForm.maxDelaySeconds);
    const minScore = targetForm.minScore === '' ? 70 : Number(targetForm.minScore);
    const maxJobsPerQuery = targetForm.maxJobsPerQuery === '' ? 10 : Number(targetForm.maxJobsPerQuery);

    if (!Number.isFinite(dailyApplyCap) || dailyApplyCap < 1 || dailyApplyCap > 500) {
      return { title: 'Invalid Daily Cap', message: 'Daily Cap must be between 1 and 500.' };
    }
    if (!Number.isFinite(minScore) || minScore < 0 || minScore > 100) {
      return { title: 'Invalid Min Score', message: 'Minimum match score must be between 0 and 100.' };
    }
    if (!Number.isFinite(maxJobsPerQuery) || maxJobsPerQuery < 1 || maxJobsPerQuery > 10000) {
      return { title: 'Invalid Max Jobs / Query', message: 'Value must be between 1 and 10000.' };
    }
    if (!Number.isFinite(minDelaySeconds) || minDelaySeconds < 1 || minDelaySeconds > 300) {
      return { title: 'Invalid Min Delay', message: 'Min delay must be between 1 and 300 seconds.' };
    }
    if (!Number.isFinite(maxDelaySeconds) || maxDelaySeconds < 1 || maxDelaySeconds > 600) {
      return { title: 'Invalid Max Delay', message: 'Max delay must be between 1 and 600 seconds.' };
    }
    if (minDelaySeconds > maxDelaySeconds) {
      return { title: 'Invalid delay range', message: 'Min delay cannot exceed max delay.' };
    }
    if (!targetForm.targetPlatforms || targetForm.targetPlatforms.length === 0) {
      return { title: 'Platform required', message: 'Enable at least one job platform (Indeed, Naukri, or LinkedIn).' };
    }
    return null;
  };

  const persistForm = async (formOverride = form, clearSecrets = true) => {
    const dailyApplyCap = formOverride.dailyApplyCap === '' ? 25 : Number(formOverride.dailyApplyCap);
    const minDelaySeconds = formOverride.minDelaySeconds === '' ? 15 : Number(formOverride.minDelaySeconds);
    const maxDelaySeconds = formOverride.maxDelaySeconds === '' ? 45 : Number(formOverride.maxDelaySeconds);
    const minScore = formOverride.minScore === '' ? 70 : Number(formOverride.minScore);
    const maxJobsPerQuery = formOverride.maxJobsPerQuery === '' ? 10 : Number(formOverride.maxJobsPerQuery);

    const cleanKey = sanitizeApiKey(cloudKeyInput);
    const saved = await settingsApi.save({
      ...formOverride,
      ollamaBaseUrl: formOverride.ollamaBaseUrl?.trim() || 'http://127.0.0.1:11434',
      ollamaModel: formOverride.ollamaModel?.trim() || 'qwen2.5-coder:7b',
      cloudAiBaseUrl: formOverride.cloudAiBaseUrl?.trim() || '',
      cloudAiModel: formOverride.cloudAiModel?.trim() || '',
      cloudAiUsername: formOverride.cloudAiUsername?.trim() || '',
      dailyApplyCap,
      minDelaySeconds,
      maxDelaySeconds,
      minScore,
      maxJobsPerQuery,
      cloudAiApiKey: cleanKey,
      cloudAiPassword: cloudPassInput,
    });
    setForm(saved);
    setSavedSnapshot(serializeSnapshot(saved));
    if (clearSecrets) {
      setCloudKeyInput('');
      setCloudPassInput('');
    }
    await refreshAll();
    return saved;
  };

  const persistTestedProvider = async (nextForm, clearSecrets, successTitle, successMsg) => {
    const validationErr = validateSettings(nextForm);
    if (validationErr) {
      setForm(nextForm);
      toast.info(`${successTitle}, not saved yet`, validationErr.message);
      return;
    }
    try {
      await persistForm(nextForm, clearSecrets);
      toast.success(successTitle, successMsg);
    } catch (saveErr) {
      toast.info(`${successTitle}, save failed`, saveErr.response?.data?.detail || saveErr.message);
    }
  };

  const handleTestOllama = async () => {
    setTestingOllama(true);
    setTestBanner(null);
    const targetUrl = form.ollamaBaseUrl?.trim() || 'http://127.0.0.1:11434';
    const targetModel = form.ollamaModel?.trim() || 'qwen2.5-coder:7b';
    try {
      const res = await settingsApi.testOllamaConnection({
        baseUrl: targetUrl,
        model: targetModel,
      });
      setTestBanner({ ok: res.success, text: res.message });
      if (res.success) {
        await persistTestedProvider(
          { ...form, aiProvider: 'local', ollamaBaseUrl: targetUrl, ollamaModel: targetModel },
          false,
          'Ollama active',
          res.message,
        );
      } else {
        toast.error('Ollama test failed', res.message);
      }
    } catch (err) {
      const msg = err.response?.data?.detail || err.message;
      setTestBanner({ ok: false, text: msg });
      toast.error('Ollama test failed', msg);
    } finally {
      setTestingOllama(false);
    }
  };

  const handlePresetChange = (preset) => {
    const p = CLOUD_PRESETS[preset];
    setTestBanner(null);
    updateForm({
      cloudAiPreset: preset,
      cloudAiBaseUrl: p ? p.baseUrl : form.cloudAiBaseUrl,
      cloudAiModel: p ? p.model : form.cloudAiModel,
    });
  };

  const handleCloudKeyChange = (rawVal) => {
    setCloudKeyInput(rawVal);
    const clean = sanitizeApiKey(rawVal);
    const detected = detectPresetFromKey(clean);
    if (detected && form.cloudAiPreset !== 'Custom Endpoint' && detected !== form.cloudAiPreset) {
      const p = CLOUD_PRESETS[detected];
      updateForm({
        cloudAiPreset: detected,
        cloudAiBaseUrl: p.baseUrl,
        cloudAiModel: p.model,
      });
      toast.info(`Switched preset to ${detected}`, `Updated endpoint & model to match API key.`);
    }
  };

  const handleTestCloud = async () => {
    const cleanKey = sanitizeApiKey(cloudKeyInput);
    if (form.cloudAiAuthType !== 'user_pass' && !cleanKey && !form.hasCloudApiKey) {
      const msg = 'Enter an API key first.';
      setTestBanner({ ok: false, text: msg });
      toast.error('API key missing', msg);
      return;
    }

    setTestingCloud(true);
    setTestBanner(null);
    try {
      const res = await settingsApi.testCloudConnection({
        preset: form.cloudAiPreset,
        baseUrl: form.cloudAiBaseUrl?.trim(),
        model: form.cloudAiModel?.trim(),
        authType: form.cloudAiAuthType,
        apiKey: cleanKey,
        username: form.cloudAiUsername?.trim(),
        password: cloudPassInput,
      });
      setTestBanner({ ok: res.success, text: res.message });
      if (res.success) {
        await persistTestedProvider({ ...form, aiProvider: 'cloud' }, true, 'Cloud AI active', res.message);
      } else {
        toast.error('Connection failed', res.message);
      }
    } catch (err) {
      const msg = err.response?.data?.detail || err.message;
      setTestBanner({ ok: false, text: msg });
      toast.error('Connection failed', msg);
    } finally {
      setTestingCloud(false);
    }
  };

  const handleAddLocation = () => {
    const locStr = `${city}, ${stateName}, ${country}`;
    if (!form.preferredLocations.includes(locStr)) {
      updateForm({ preferredLocations: [...form.preferredLocations, locStr] });
    }
  };

  const togglePlatform = (plat) => {
    const exists = form.targetPlatforms.includes(plat);
    updateForm({
      targetPlatforms: exists
        ? form.targetPlatforms.filter((p) => p !== plat)
        : [...form.targetPlatforms, plat],
    });
  };

  const updateIntField = (field, rawValue) => {
    if (rawValue === '') {
      updateForm({ [field]: '' });
      return;
    }
    const parsed = Number.parseInt(rawValue, 10);
    if (!Number.isNaN(parsed)) {
      updateForm({ [field]: parsed });
    }
  };

  const handleSave = async (e) => {
    e.preventDefault();
    const validationErr = validateSettings(form);
    if (validationErr) {
      toast.error(validationErr.title, validationErr.message);
      return;
    }

    setSaving(true);
    try {
      await persistForm(form, true);
      toast.success('Settings saved');
    } catch (err) {
      toast.error('Failed to save settings', err.response?.data?.detail || err.message);
    } finally {
      setSaving(false);
    }
  };

  const stateList = Object.keys(locations[country] || {});
  const cityList = locations[country]?.[stateName] || ['All Cities'];

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-5xl">
      <StickyPageHeader
        title="AI & Preferences"
        icon={SlidersHorizontal}
        saveLabel="Save Changes"
        saving={saving}
        dirty={dirty}
      />

      <Card>
        <CardHeader>
          <CardTitle icon={Bot}>AI Engine &amp; Model</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-2 gap-1 rounded-md border border-zinc-200 bg-zinc-100 dark:border-zinc-800 dark:bg-zinc-950 p-1 max-w-md">
            {[
              { id: 'local', label: 'Local Ollama' },
              { id: 'cloud', label: 'Cloud AI / API Key' },
            ].map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => {
                  setTestBanner(null);
                  updateForm({ aiProvider: opt.id });
                }}
                className={`py-1.5 px-3 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
                  form.aiProvider === opt.id
                    ? 'bg-white text-zinc-950 shadow-xs dark:bg-zinc-800 dark:text-zinc-50'
                    : 'text-zinc-600 hover:text-zinc-950 dark:text-zinc-400 dark:hover:text-zinc-200'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>

          {form.aiProvider === 'local' ? (
            <div className="space-y-4">
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <Field label="Ollama Base URL">
                  <Input
                    type="text"
                    value={form.ollamaBaseUrl || ''}
                    onChange={(e) => updateForm({ ollamaBaseUrl: e.target.value })}
                    placeholder="http://127.0.0.1:11434"
                  />
                </Field>

                <Field label="Local Model">
                  <Input
                    type="text"
                    value={form.ollamaModel || ''}
                    onChange={(e) => updateForm({ ollamaModel: e.target.value })}
                    placeholder="qwen2.5-coder:7b"
                  />
                </Field>
              </div>

              <div className="flex flex-wrap items-center gap-3">
                <Button variant="secondary" loading={testingOllama} onClick={handleTestOllama}>
                  <Zap className="w-3.5 h-3.5" />
                  Test Connection
                </Button>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
                <Field label="Provider Preset">
                  <Select value={form.cloudAiPreset} onChange={(e) => handlePresetChange(e.target.value)}>
                    {Object.keys(CLOUD_PRESETS).map((p) => (
                      <option key={p} value={p}>
                        {p}
                      </option>
                    ))}
                  </Select>
                </Field>
                <Field label="API Endpoint URL">
                  <Input
                    type="text"
                    value={form.cloudAiBaseUrl || ''}
                    onChange={(e) => updateForm({ cloudAiBaseUrl: e.target.value })}
                  />
                </Field>
                <Field label="Model ID">
                  <Input
                    type="text"
                    value={form.cloudAiModel || ''}
                    onChange={(e) => updateForm({ cloudAiModel: e.target.value })}
                  />
                </Field>
              </div>

              <div className="grid grid-cols-2 gap-1 rounded-md border border-zinc-200 bg-zinc-100 dark:border-zinc-800 dark:bg-zinc-950 p-1 max-w-md">
                {[
                  { id: 'api_key', label: 'API Key / Bearer Token' },
                  { id: 'user_pass', label: 'Basic Auth' },
                ].map((auth) => (
                  <button
                    key={auth.id}
                    type="button"
                    onClick={() => updateForm({ cloudAiAuthType: auth.id })}
                    className={`py-1.5 px-3 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
                      form.cloudAiAuthType === auth.id
                        ? 'bg-white text-zinc-950 shadow-xs dark:bg-zinc-800 dark:text-zinc-50'
                        : 'text-zinc-600 hover:text-zinc-950 dark:text-zinc-400 dark:hover:text-zinc-200'
                    }`}
                  >
                    {auth.label}
                  </button>
                ))}
              </div>

              {form.cloudAiAuthType === 'api_key' ? (
                <Field
                  label={
                    <span className="inline-flex items-center gap-2">
                      API Key / Token
                      {form.hasCloudApiKey && <Badge variant="success">Encrypted key saved</Badge>}
                    </span>
                  }
                >
                  <div className="relative">
                    <Input
                      type={showCloudSecret ? 'text' : 'password'}
                      value={cloudKeyInput}
                      onChange={(e) => handleCloudKeyChange(e.target.value)}
                      placeholder={form.hasCloudApiKey ? 'Leave blank to keep saved key...' : 'Paste API key...'}
                      className="pr-10"
                    />
                    <button
                      type="button"
                      onClick={() => setShowCloudSecret((s) => !s)}
                      className="absolute right-2.5 top-2.5 text-zinc-400 hover:text-zinc-700 dark:hover:text-zinc-200 cursor-pointer"
                      aria-label={showCloudSecret ? 'Hide secret' : 'Show secret'}
                    >
                      {showCloudSecret ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                    </button>
                  </div>
                </Field>
              ) : (
                <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                  <Field label="API Username">
                    <Input
                      type="text"
                      value={form.cloudAiUsername || ''}
                      onChange={(e) => updateForm({ cloudAiUsername: e.target.value })}
                    />
                  </Field>
                  <Field
                    label={
                      <span className="inline-flex items-center gap-2">
                        API Password
                        {form.hasCloudPassword && <Badge variant="success">Saved</Badge>}
                      </span>
                    }
                  >
                    <Input
                      type={showCloudSecret ? 'text' : 'password'}
                      value={cloudPassInput}
                      onChange={(e) => setCloudPassInput(e.target.value)}
                      placeholder={form.hasCloudPassword ? 'Leave blank to keep saved password...' : 'Password...'}
                    />
                  </Field>
                </div>
              )}

              <Button variant="secondary" loading={testingCloud} onClick={handleTestCloud}>
                <Zap className="w-3.5 h-3.5" />
                Test Connection
              </Button>
            </div>
          )}

          {testBanner && (
            <div
              className={`flex items-start gap-2.5 rounded-md border px-3.5 py-2.5 text-xs ${
                testBanner.ok
                  ? 'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-500/20 dark:bg-emerald-500/10 dark:text-emerald-200'
                  : 'border-rose-200 bg-rose-50 text-rose-800 dark:border-rose-500/20 dark:bg-rose-500/10 dark:text-rose-200'
              }`}
            >
              {testBanner.ok ? (
                <CheckCircle2 className="w-4 h-4 shrink-0 text-emerald-600 dark:text-emerald-400 mt-0.5" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0 text-rose-600 dark:text-rose-400 mt-0.5" />
              )}
              <span className="leading-relaxed break-words">{testBanner.text}</span>
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle icon={Search}>Job Search Filters</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <TagChipInput
            label="Target Queries"
            items={form.queries}
            onChange={(queries) => updateForm({ queries })}
            placeholder="e.g. Java Spring Boot Developer"
          />
          <TagChipInput
            label="Excluded Keywords"
            items={form.skipKeywords}
            onChange={(skipKeywords) => updateForm({ skipKeywords })}
            placeholder="e.g. Senior Staff, Unpaid, PHP"
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle icon={MapPin}>Target Locations</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <Select
            value={form.locationScope}
            onChange={(e) => updateForm({ locationScope: e.target.value })}
            className="max-w-sm"
          >
            <option value="Entire Country">Entire Country</option>
            <option value="Custom Cities & States">Custom Cities &amp; States</option>
          </Select>

          {form.locationScope === 'Custom Cities & States' && (
            <div className="space-y-4">
              <div className="grid grid-cols-1 md:grid-cols-4 gap-3 items-end">
                <Field label="Country">
                  <Select
                    value={country}
                    onChange={(e) => {
                      const c = e.target.value;
                      setCountry(c);
                      const s0 = Object.keys(locations[c] || {})[0] || 'All States';
                      setStateName(s0);
                      setCity((locations[c]?.[s0] || ['All Cities'])[0]);
                    }}
                  >
                    {Object.keys(locations).map((c) => (
                      <option key={c} value={c}>
                        {c}
                      </option>
                    ))}
                  </Select>
                </Field>

                <Field label="State">
                  <Select
                    value={stateName}
                    onChange={(e) => {
                      const s = e.target.value;
                      setStateName(s);
                      setCity((locations[country]?.[s] || ['All Cities'])[0]);
                    }}
                  >
                    {stateList.map((s) => (
                      <option key={s} value={s}>
                        {s}
                      </option>
                    ))}
                  </Select>
                </Field>

                <Field label="City">
                  <Select value={city} onChange={(e) => setCity(e.target.value)}>
                    {cityList.map((c) => (
                      <option key={c} value={c}>
                        {c}
                      </option>
                    ))}
                  </Select>
                </Field>

                <Button variant="secondary" onClick={handleAddLocation}>
                  <Plus className="w-3.5 h-3.5" />
                  Add Location
                </Button>
              </div>

              <TagChipInput
                label="Selected Locations"
                items={form.preferredLocations}
                onChange={(preferredLocations) => updateForm({ preferredLocations })}
              />
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle icon={ShieldCheck}>Safety &amp; Job Portals</CardTitle>
        </CardHeader>
        <CardContent className="space-y-5">
          <div className="rounded-md border border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-950/60 p-3.5">
            <Switch
              checked={Boolean(form.safeMode)}
              onChange={(checked) => updateForm({ safeMode: checked })}
              label="Account Safety Mode"
              description={
                form.safeMode
                  ? 'Enforce daily cap and pacing delays'
                  : `Daily limit off — your saved cap (${form.dailyApplyCap || 25}) stays preserved if re-enabled`
              }
            />
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3">
            <Field label="Daily Cap (1-500)">
              <Input
                type="number"
                min={1}
                max={500}
                value={form.dailyApplyCap}
                onChange={(e) => updateIntField('dailyApplyCap', e.target.value)}
              />
            </Field>
            <Field label="Min Delay (sec)">
              <Input
                type="number"
                min={1}
                max={300}
                value={form.minDelaySeconds}
                onChange={(e) => updateIntField('minDelaySeconds', e.target.value)}
              />
            </Field>
            <Field label="Max Delay (sec)">
              <Input
                type="number"
                min={1}
                max={600}
                value={form.maxDelaySeconds}
                onChange={(e) => updateIntField('maxDelaySeconds', e.target.value)}
              />
            </Field>
            <Field label="Min Score (%)">
              <Input
                type="number"
                min={0}
                max={100}
                value={form.minScore}
                onChange={(e) => updateIntField('minScore', e.target.value)}
              />
            </Field>
            <Field label="Max Jobs / Query">
              <Input
                type="number"
                min={1}
                max={10000}
                value={form.maxJobsPerQuery}
                onChange={(e) => updateIntField('maxJobsPerQuery', e.target.value)}
              />
            </Field>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
            <Field label="Experience Level">
              <Select
                value={form.experienceLevel}
                onChange={(e) => updateForm({ experienceLevel: e.target.value })}
              >
                {['All', 'Fresher', 'Mid', 'Senior'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
            <Field label="Employment Type">
              <Select value={form.jobType} onChange={(e) => updateForm({ jobType: e.target.value })}>
                {['All', 'Full-time', 'Internship', 'Contract'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
            <Field label="Workplace Mode">
              <Select value={form.locationType} onChange={(e) => updateForm({ locationType: e.target.value })}>
                {['All', 'Remote', 'On-site', 'Hybrid'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
          </div>

          <div className="space-y-2">
            <span className="block text-xs font-medium text-zinc-700 dark:text-zinc-300">Enabled Platforms</span>
            <div className="flex flex-wrap gap-2">
              {['Indeed', 'Naukri', 'LinkedIn'].map((plat) => {
                const active = form.targetPlatforms.includes(plat);
                return (
                  <button
                    key={plat}
                    type="button"
                    onClick={() => togglePlatform(plat)}
                    className={`rounded-md border px-3 py-1.5 text-xs font-medium transition-colors cursor-pointer ${
                      active
                        ? 'border-zinc-900 bg-zinc-900 text-zinc-50 dark:border-zinc-400 dark:bg-zinc-800 dark:text-zinc-50'
                        : 'border-zinc-200 bg-white text-zinc-600 hover:text-zinc-950 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-400 dark:hover:text-zinc-200'
                    }`}
                  >
                    {plat}
                  </button>
                );
              })}
            </div>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle icon={Monitor}>Appearance</CardTitle>
          <CardDescription>
            Choose Light, Dark, or follow your System preference automatically ({resolvedTheme === 'dark' ? 'Dark' : 'Light'} active).
          </CardDescription>
        </CardHeader>
        <CardContent>
          <ThemeToggle />
        </CardContent>
      </Card>
    </form>
  );
}
