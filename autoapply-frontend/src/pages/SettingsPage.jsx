import { useEffect, useState } from 'react';
import { RefreshCw, Zap, Save, Plus, Eye, EyeOff, CheckCircle2, AlertCircle } from 'lucide-react';
import { settingsApi } from '../api/client';
import { TagChipInput } from '../components/common/TagChipInput';
import { Button } from '../components/ui/Button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Field, Input, Select } from '../components/ui/Input';
import { Switch } from '../components/ui/Switch';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/toastContext';

const CLOUD_PRESETS = {
  'OpenAI / ChatGPT': { baseUrl: 'https://api.openai.com/v1', model: 'gpt-4o-mini' },
  DeepSeek: { baseUrl: 'https://api.deepseek.com/v1', model: 'deepseek-chat' },
  Groq: { baseUrl: 'https://api.groq.com/openai/v1', model: 'llama-3.3-70b-versatile' },
  'Google AI': { baseUrl: 'https://generativelanguage.googleapis.com/v1beta', model: 'gemini-2.5-flash' },
  'Anthropic Claude': { baseUrl: 'https://api.anthropic.com', model: 'claude-sonnet-4-20250514' },
  'Custom Endpoint': { baseUrl: 'https://api.openai.com/v1', model: 'custom-model' },
};

export function SettingsPage({ refreshAll }) {
  const toast = useToast();
  const [form, setForm] = useState(null);
  const [ollamaModels, setOllamaModels] = useState([]);
  const [locations, setLocations] = useState({});
  const [country, setCountry] = useState('India');
  const [stateName, setStateName] = useState('All States');
  const [city, setCity] = useState('All Cities');
  const [cloudKeyInput, setCloudKeyInput] = useState('');
  const [cloudPassInput, setCloudPassInput] = useState('');
  const [showCloudSecret, setShowCloudSecret] = useState(false);

  const [saving, setSaving] = useState(false);
  const [refreshingModels, setRefreshingModels] = useState(false);
  const [testingOllama, setTestingOllama] = useState(false);
  const [testingCloud, setTestingCloud] = useState(false);
  const [testBanner, setTestBanner] = useState(null);

  useEffect(() => {
    let active = true;
    Promise.all([settingsApi.get(), settingsApi.getOllamaModels(), settingsApi.getLocations()])
      .then(([s, models, locTree]) => {
        if (!active) return;
        setForm(s);
        setOllamaModels(models);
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
      <div className="rounded-lg border border-zinc-800 bg-[#111114] p-6 text-sm text-zinc-400">
        Loading workspace preferences...
      </div>
    );
  }

  const refreshModels = async () => {
    setRefreshingModels(true);
    try {
      const models = await settingsApi.getOllamaModels(form.ollamaBaseUrl?.trim());
      setOllamaModels(models);
      if (models.length > 0 && !form.ollamaModel?.trim()) {
        setForm({ ...form, ollamaModel: models[0] });
      }
      if (models.length > 0) {
        toast.success(`Found ${models.length} local Ollama model(s)`);
      } else {
        toast.error('No Ollama models found', 'Check that Ollama is running at the configured Base URL.');
      }
    } catch (err) {
      toast.error('Could not reach Ollama', err.message);
    } finally {
      setRefreshingModels(false);
    }
  };

  const handleTestOllama = async () => {
    setTestingOllama(true);
    setTestBanner(null);
    try {
      const res = await settingsApi.testOllamaConnection({
        baseUrl: form.ollamaBaseUrl,
        model: form.ollamaModel,
      });
      setTestBanner({ ok: res.success, text: res.message });
      if (res.success) {
        toast.success('Ollama connected', res.message);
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
    setForm({
      ...form,
      cloudAiPreset: preset,
      cloudAiBaseUrl: p ? p.baseUrl : form.cloudAiBaseUrl,
      cloudAiModel: p ? p.model : form.cloudAiModel,
    });
  };

  const handleTestCloud = async () => {
    setTestingCloud(true);
    setTestBanner(null);
    try {
      const res = await settingsApi.testCloudConnection({
        preset: form.cloudAiPreset,
        baseUrl: form.cloudAiBaseUrl,
        model: form.cloudAiModel,
        authType: form.cloudAiAuthType,
        apiKey: cloudKeyInput,
        username: form.cloudAiUsername,
        password: cloudPassInput,
      });
      setTestBanner({ ok: res.success, text: res.message });
      if (res.success) {
        toast.success('Cloud AI connected', res.message);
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
      setForm({ ...form, preferredLocations: [...form.preferredLocations, locStr] });
    }
  };

  const togglePlatform = (plat) => {
    const exists = form.targetPlatforms.includes(plat);
    setForm({
      ...form,
      targetPlatforms: exists
        ? form.targetPlatforms.filter((p) => p !== plat)
        : [...form.targetPlatforms, plat],
    });
  };

  const updateIntField = (field, rawValue) => {
    if (rawValue === '') {
      setForm({ ...form, [field]: '' });
      return;
    }
    const parsed = Number.parseInt(rawValue, 10);
    if (!Number.isNaN(parsed)) {
      setForm({ ...form, [field]: parsed });
    }
  };

  const handleSave = async (e) => {
    e.preventDefault();
    const dailyApplyCap = form.dailyApplyCap === '' ? 25 : Number(form.dailyApplyCap);
    const minDelaySeconds = form.minDelaySeconds === '' ? 15 : Number(form.minDelaySeconds);
    const maxDelaySeconds = form.maxDelaySeconds === '' ? 45 : Number(form.maxDelaySeconds);
    const minScore = form.minScore === '' ? 70 : Number(form.minScore);
    const maxJobsPerQuery = form.maxJobsPerQuery === '' ? 10 : Number(form.maxJobsPerQuery);

    if (!Number.isFinite(dailyApplyCap) || dailyApplyCap < 1 || dailyApplyCap > 500) {
      toast.error('Invalid Daily Cap', 'Daily Cap must be between 1 and 500.');
      return;
    }
    if (!Number.isFinite(minScore) || minScore < 0 || minScore > 100) {
      toast.error('Invalid Min Score', 'Minimum match score must be between 0 and 100.');
      return;
    }
    if (!Number.isFinite(maxJobsPerQuery) || maxJobsPerQuery < 1 || maxJobsPerQuery > 10000) {
      toast.error('Invalid Max Jobs / Query', 'Value must be between 1 and 10000.');
      return;
    }
    if (!Number.isFinite(minDelaySeconds) || minDelaySeconds < 1 || minDelaySeconds > 300) {
      toast.error('Invalid Min Delay', 'Min delay must be between 1 and 300 seconds.');
      return;
    }
    if (!Number.isFinite(maxDelaySeconds) || maxDelaySeconds < 1 || maxDelaySeconds > 600) {
      toast.error('Invalid Max Delay', 'Max delay must be between 1 and 600 seconds.');
      return;
    }
    if (minDelaySeconds > maxDelaySeconds) {
      toast.error('Invalid delay range', 'Min delay cannot exceed max delay.');
      return;
    }

    setSaving(true);
    try {
      const saved = await settingsApi.save({
        ...form,
        ollamaBaseUrl: form.ollamaBaseUrl?.trim() || 'http://127.0.0.1:11434',
        ollamaModel: form.ollamaModel?.trim() || 'qwen2.5-coder:7b',
        cloudAiBaseUrl: form.cloudAiBaseUrl?.trim() || '',
        cloudAiModel: form.cloudAiModel?.trim() || '',
        cloudAiUsername: form.cloudAiUsername?.trim() || '',
        dailyApplyCap,
        minDelaySeconds,
        maxDelaySeconds,
        minScore,
        maxJobsPerQuery,
        cloudAiApiKey: cloudKeyInput.trim(),
        cloudAiPassword: cloudPassInput,
      });
      setForm(saved);
      setCloudKeyInput('');
      setCloudPassInput('');
      toast.success('Settings saved', 'AI provider and search preferences updated.');
      await refreshAll();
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
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-zinc-50">AI &amp; Search Preferences</h1>
          <p className="text-xs text-zinc-400 mt-0.5">
            Switch between local Ollama or any Cloud API key with identical AutoApply AI behavior.
          </p>
        </div>
        <Button type="submit" loading={saving}>
          <Save className="w-3.5 h-3.5" />
          Save Changes
        </Button>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>AI Engine Provider</CardTitle>
          <CardDescription>
            AutoApply AI enforces the same system prompt and workflows across all local and cloud models.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-2 gap-1 rounded-md border border-zinc-800 bg-zinc-950 p-1 max-w-md">
            {[
              { id: 'local', label: 'Local Ollama' },
              { id: 'cloud', label: 'Cloud AI / API Key' },
            ].map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => {
                  setTestBanner(null);
                  setForm({ ...form, aiProvider: opt.id });
                }}
                className={`py-1.5 px-3 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
                  form.aiProvider === opt.id
                    ? 'bg-zinc-800 text-zinc-50'
                    : 'text-zinc-400 hover:text-zinc-200'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>

          {form.aiProvider === 'local' ? (
            <div className="space-y-4">
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <Field label="Ollama Base URL" hint="Default local daemon runs on http://127.0.0.1:11434">
                  <Input
                    type="text"
                    value={form.ollamaBaseUrl || ''}
                    onChange={(e) => setForm({ ...form, ollamaBaseUrl: e.target.value })}
                    placeholder="http://127.0.0.1:11434"
                  />
                </Field>

                <Field label="Local Model" hint="Type any Ollama model tag manually or pick an installed tag below">
                  <div className="space-y-2">
                    <div className="flex gap-2">
                      <Input
                        type="text"
                        value={form.ollamaModel || ''}
                        onChange={(e) => setForm({ ...form, ollamaModel: e.target.value })}
                        placeholder="e.g. qwen2.5-coder:7b"
                        className="flex-1"
                      />
                      <Button variant="outline" loading={refreshingModels} onClick={refreshModels}>
                        <RefreshCw className="w-3.5 h-3.5" />
                        Refresh
                      </Button>
                    </div>
                    {ollamaModels.length > 0 && (
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="text-[11px] text-zinc-500">Installed:</span>
                        {ollamaModels.map((modelTag) => (
                          <button
                            key={modelTag}
                            type="button"
                            onClick={() => setForm({ ...form, ollamaModel: modelTag })}
                            className={`rounded border px-2 py-0.5 text-[11px] font-medium transition-colors cursor-pointer ${
                              form.ollamaModel === modelTag
                                ? 'border-zinc-400 bg-zinc-800 text-zinc-100'
                                : 'border-zinc-800 bg-zinc-950 text-zinc-400 hover:border-zinc-700 hover:text-zinc-200'
                            }`}
                          >
                            {modelTag}
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                </Field>
              </div>

              <div className="flex flex-wrap items-center gap-3">
                <Button variant="secondary" loading={testingOllama} onClick={handleTestOllama}>
                  <Zap className="w-3.5 h-3.5" />
                  Test Ollama Connection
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
                    onChange={(e) => setForm({ ...form, cloudAiBaseUrl: e.target.value })}
                  />
                </Field>
                <Field label="Model ID">
                  <Input
                    type="text"
                    value={form.cloudAiModel || ''}
                    onChange={(e) => setForm({ ...form, cloudAiModel: e.target.value })}
                  />
                </Field>
              </div>

              <div className="grid grid-cols-2 gap-1 rounded-md border border-zinc-800 bg-zinc-950 p-1 max-w-md">
                {[
                  { id: 'api_key', label: 'API Key / Bearer Token' },
                  { id: 'user_pass', label: 'Basic Auth' },
                ].map((auth) => (
                  <button
                    key={auth.id}
                    type="button"
                    onClick={() => setForm({ ...form, cloudAiAuthType: auth.id })}
                    className={`py-1.5 px-3 rounded-sm text-xs font-medium transition-colors cursor-pointer ${
                      form.cloudAiAuthType === auth.id
                        ? 'bg-zinc-800 text-zinc-50'
                        : 'text-zinc-400 hover:text-zinc-200'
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
                      onChange={(e) => setCloudKeyInput(e.target.value)}
                      placeholder={form.hasCloudApiKey ? 'Leave blank to keep saved key...' : 'sk-...'}
                      className="pr-10"
                    />
                    <button
                      type="button"
                      onClick={() => setShowCloudSecret((s) => !s)}
                      className="absolute right-2.5 top-2.5 text-zinc-400 hover:text-zinc-200 cursor-pointer"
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
                      onChange={(e) => setForm({ ...form, cloudAiUsername: e.target.value })}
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
                Test Cloud Connection
              </Button>
            </div>
          )}

          {testBanner && (
            <div
              className={`flex items-start gap-2.5 rounded-md border px-3.5 py-2.5 text-xs ${
                testBanner.ok
                  ? 'border-emerald-800/70 bg-emerald-950/40 text-emerald-200'
                  : 'border-red-800/70 bg-red-950/40 text-red-200'
              }`}
            >
              {testBanner.ok ? (
                <CheckCircle2 className="w-4 h-4 shrink-0 text-emerald-400 mt-0.5" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0 text-red-400 mt-0.5" />
              )}
              <span className="leading-relaxed break-words">{testBanner.text}</span>
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Search Queries &amp; Exclusions</CardTitle>
          <CardDescription>Keywords targeted during discovery and terms that disqualify a job listing.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <TagChipInput
            label="Target Job Queries (Optional)"
            items={form.queries}
            onChange={(queries) => setForm({ ...form, queries })}
            placeholder="e.g. Java Spring Boot Developer"
          />
          <TagChipInput
            label="Skip Keywords (Optional)"
            items={form.skipKeywords}
            onChange={(skipKeywords) => setForm({ ...form, skipKeywords })}
            placeholder="e.g. Senior Staff, Unpaid, PHP"
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Geographic Scope</CardTitle>
          <CardDescription>Restrict job discovery by country or specific cities and states.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <Select
            value={form.locationScope}
            onChange={(e) => setForm({ ...form, locationScope: e.target.value })}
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
                onChange={(preferredLocations) => setForm({ ...form, preferredLocations })}
              />
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Safety Controls, Thresholds &amp; Platforms</CardTitle>
          <CardDescription>Configure daily rate caps, minimum AI fit threshold, and enabled job boards.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-5">
          <div className="rounded-md border border-zinc-800 bg-zinc-950/60 p-3.5">
            <Switch
              checked={Boolean(form.safeMode)}
              onChange={(checked) => setForm({ ...form, safeMode: checked })}
              label="Account Safety Mode"
              description="Enforces daily application cap and randomized human-paced intervals between submissions."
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
                onChange={(e) => setForm({ ...form, experienceLevel: e.target.value })}
              >
                {['All', 'Fresher', 'Mid', 'Senior'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
            <Field label="Employment Type">
              <Select value={form.jobType} onChange={(e) => setForm({ ...form, jobType: e.target.value })}>
                {['All', 'Full-time', 'Internship', 'Contract'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
            <Field label="Workplace Mode">
              <Select value={form.locationType} onChange={(e) => setForm({ ...form, locationType: e.target.value })}>
                {['All', 'Remote', 'On-site', 'Hybrid'].map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </Select>
            </Field>
          </div>

          <div className="space-y-2">
            <span className="block text-xs font-medium text-zinc-300">Enabled Platforms</span>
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
                        ? 'border-zinc-400 bg-zinc-800 text-zinc-50'
                        : 'border-zinc-800 bg-zinc-950 text-zinc-400 hover:text-zinc-200'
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

      <div className="flex justify-end">
        <Button type="submit" size="lg" loading={saving}>
          <Save className="w-4 h-4" />
          Save All Settings
        </Button>
      </div>
    </form>
  );
}
