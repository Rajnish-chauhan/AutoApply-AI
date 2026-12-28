import { useEffect, useState } from 'react';
import { RefreshCw, Zap, Save, Plus } from 'lucide-react';
import { settingsApi } from '../api/client';
import { TagChipInput } from '../components/common/TagChipInput';

const CLOUD_PRESETS = {
  'OpenAI / ChatGPT': { baseUrl: 'https://api.openai.com/v1', model: 'gpt-4o-mini' },
  DeepSeek: { baseUrl: 'https://api.deepseek.com/v1', model: 'deepseek-chat' },
  Groq: { baseUrl: 'https://api.groq.com/openai/v1', model: 'llama-3.3-70b-versatile' },
  'Google AI': { baseUrl: 'https://generativelanguage.googleapis.com/v1beta', model: 'gemini-2.5-flash' },
  'Anthropic Claude': { baseUrl: 'https://api.anthropic.com', model: 'claude-sonnet-4-20250514' },
  'Custom Endpoint': { baseUrl: 'https://api.openai.com/v1', model: 'custom-model' },
};

export function SettingsPage({ refreshAll }) {
  const [form, setForm] = useState(null);
  const [ollamaModels, setOllamaModels] = useState([]);
  const [locations, setLocations] = useState({});
  const [country, setCountry] = useState('India');
  const [stateName, setStateName] = useState('All States');
  const [city, setCity] = useState('All Cities');
  const [cloudKeyInput, setCloudKeyInput] = useState('');
  const [cloudPassInput, setCloudPassInput] = useState('');
  const [message, setMessage] = useState('');

  useEffect(() => {
    Promise.all([settingsApi.get(), settingsApi.getOllamaModels(), settingsApi.getLocations()])
      .then(([s, models, locTree]) => {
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
      });
  }, []);

  if (!form) {
    return <div className="text-sm text-slate-400 p-6">Loading AI &amp; Search settings...</div>;
  }

  const refreshModels = async () => {
    const models = await settingsApi.getOllamaModels();
    setOllamaModels(models);
    if (models.length > 0 && !models.includes(form.ollamaModel)) {
      setForm({ ...form, ollamaModel: models[0] });
    }
    setMessage(models.length > 0 ? `Detected ${models.length} local Ollama models.` : 'No local Ollama models found (is Ollama running?).');
  };

  const handlePresetChange = (preset) => {
    const p = CLOUD_PRESETS[preset];
    setForm({
      ...form,
      cloudAiPreset: preset,
      cloudAiBaseUrl: p ? p.baseUrl : form.cloudAiBaseUrl,
      cloudAiModel: p ? p.model : form.cloudAiModel,
    });
  };

  const handleTestCloud = async () => {
    setMessage('Testing Cloud AI connection...');
    const res = await settingsApi.testCloudConnection({
      preset: form.cloudAiPreset,
      baseUrl: form.cloudAiBaseUrl,
      model: form.cloudAiModel,
      authType: form.cloudAiAuthType,
      apiKey: cloudKeyInput,
      username: form.cloudAiUsername,
      password: cloudPassInput,
    });
    setMessage(res.message);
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

  const handleSave = async (e) => {
    e.preventDefault();
    try {
      const saved = await settingsApi.save({
        ...form,
        cloudAiApiKey: cloudKeyInput,
        cloudAiPassword: cloudPassInput,
      });
      setForm(saved);
      setCloudKeyInput('');
      setCloudPassInput('');
      setMessage('All settings saved to PostgreSQL!');
      await refreshAll();
    } catch (err) {
      setMessage(`Error saving settings: ${err.response?.data?.detail || err.message}`);
    }
  };

  const stateList = Object.keys(locations[country] || {});
  const cityList = locations[country]?.[stateName] || ['All Cities'];

  return (
    <form onSubmit={handleSave} className="space-y-5 max-w-5xl">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-xl font-bold text-slate-100">AI &amp; Search Settings</h1>
        {message && (
          <span className="text-xs font-semibold px-3 py-1.5 rounded-lg bg-indigo-950/70 border border-indigo-500/40 text-indigo-200">
            {message}
          </span>
        )}
      </div>

      {/* AI Engine Provider */}
      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">AI Engine Provider</h2>
        <div className="grid grid-cols-2 gap-2 bg-[#0c1220] p-1 rounded-xl border border-slate-800">
          {[
            { id: 'local', label: 'Local Ollama (Offline)' },
            { id: 'cloud', label: 'Cloud AI / REST API' },
          ].map((opt) => (
            <button
              key={opt.id}
              type="button"
              onClick={() => setForm({ ...form, aiProvider: opt.id })}
              className={`py-2 rounded-lg text-xs font-bold transition cursor-pointer ${
                form.aiProvider === opt.id ? 'bg-indigo-600 text-white' : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {opt.label}
            </button>
          ))}
        </div>

        {form.aiProvider === 'local' ? (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <label className="block text-xs font-semibold text-slate-400 mb-1.5">Ollama Base URL</label>
              <input
                type="text"
                value={form.ollamaBaseUrl || ''}
                onChange={(e) => setForm({ ...form, ollamaBaseUrl: e.target.value })}
                className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-400 mb-1.5">Local Ollama Model</label>
              <div className="flex gap-2">
                <select
                  value={form.ollamaModel || 'qwen2.5:7b'}
                  onChange={(e) => setForm({ ...form, ollamaModel: e.target.value })}
                  className="flex-1 rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                >
                  {!ollamaModels.includes(form.ollamaModel) && (
                    <option value={form.ollamaModel}>{form.ollamaModel}</option>
                  )}
                  {ollamaModels.map((m) => (
                    <option key={m} value={m}>{m}</option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={refreshModels}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-indigo-500 text-indigo-300 text-xs font-semibold cursor-pointer hover:bg-indigo-500/20"
                >
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1.5">Cloud Provider Preset</label>
                <select
                  value={form.cloudAiPreset}
                  onChange={(e) => handlePresetChange(e.target.value)}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                >
                  {Object.keys(CLOUD_PRESETS).map((p) => (
                    <option key={p} value={p}>{p}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1.5">Base API Endpoint URL</label>
                <input
                  type="text"
                  value={form.cloudAiBaseUrl || ''}
                  onChange={(e) => setForm({ ...form, cloudAiBaseUrl: e.target.value })}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1.5">Model Name / ID</label>
                <input
                  type="text"
                  value={form.cloudAiModel || ''}
                  onChange={(e) => setForm({ ...form, cloudAiModel: e.target.value })}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                />
              </div>
            </div>

            <div className="grid grid-cols-2 gap-2 bg-[#0c1220] p-1 rounded-xl border border-slate-800">
              {[
                { id: 'api_key', label: 'API Key / Bearer Token' },
                { id: 'user_pass', label: 'Username & Password (Basic Auth)' },
              ].map((auth) => (
                <button
                  key={auth.id}
                  type="button"
                  onClick={() => setForm({ ...form, cloudAiAuthType: auth.id })}
                  className={`py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${
                    form.cloudAiAuthType === auth.id ? 'bg-indigo-600 text-white' : 'text-slate-400'
                  }`}
                >
                  {auth.label}
                </button>
              ))}
            </div>

            {form.cloudAiAuthType === 'api_key' ? (
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1.5">
                  API Key / Token {form.hasCloudApiKey && <span className="text-emerald-400">(Saved Encrypted)</span>}
                </label>
                <input
                  type="password"
                  value={cloudKeyInput}
                  onChange={(e) => setCloudKeyInput(e.target.value)}
                  placeholder={form.hasCloudApiKey ? 'Leave blank to keep saved key...' : 'Enter API key...'}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                />
              </div>
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <div>
                  <label className="block text-xs font-semibold text-slate-400 mb-1.5">API Username</label>
                  <input
                    type="text"
                    value={form.cloudAiUsername || ''}
                    onChange={(e) => setForm({ ...form, cloudAiUsername: e.target.value })}
                    className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-slate-400 mb-1.5">
                    API Password {form.hasCloudPassword && <span className="text-emerald-400">(Saved)</span>}
                  </label>
                  <input
                    type="password"
                    value={cloudPassInput}
                    onChange={(e) => setCloudPassInput(e.target.value)}
                    placeholder={form.hasCloudPassword ? 'Leave blank to keep saved password...' : 'Enter password...'}
                    className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
                  />
                </div>
              </div>
            )}

            <button
              type="button"
              onClick={handleTestCloud}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
            >
              <Zap className="w-3.5 h-3.5" /> Test Connection
            </button>
          </div>
        )}
      </section>

      {/* Search Queries */}
      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">Job Search Queries</h2>
        <TagChipInput
          label="Target Job Queries"
          items={form.queries}
          onChange={(queries) => setForm({ ...form, queries })}
        />
        <TagChipInput
          label="Skip Keywords (Reject if present)"
          items={form.skipKeywords}
          onChange={(skipKeywords) => setForm({ ...form, skipKeywords })}
        />
      </section>

      {/* Geographic Location */}
      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">Geographic Location</h2>
        <select
          value={form.locationScope}
          onChange={(e) => setForm({ ...form, locationScope: e.target.value })}
          className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
        >
          <option value="Entire Country">Entire Country</option>
          <option value="Custom Cities & States">Custom Cities &amp; States</option>
        </select>

        {form.locationScope === 'Custom Cities & States' && (
          <div className="space-y-4">
            <div className="grid grid-cols-1 md:grid-cols-4 gap-3 items-end">
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1">Country</label>
                <select
                  value={country}
                  onChange={(e) => {
                    const c = e.target.value;
                    setCountry(c);
                    const s0 = Object.keys(locations[c] || {})[0] || 'All States';
                    setStateName(s0);
                    setCity((locations[c]?.[s0] || ['All Cities'])[0]);
                  }}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-xs text-slate-100"
                >
                  {Object.keys(locations).map((c) => (
                    <option key={c} value={c}>{c}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1">State</label>
                <select
                  value={stateName}
                  onChange={(e) => {
                    const s = e.target.value;
                    setStateName(s);
                    setCity((locations[country]?.[s] || ['All Cities'])[0]);
                  }}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-xs text-slate-100"
                >
                  {stateList.map((s) => (
                    <option key={s} value={s}>{s}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-semibold text-slate-400 mb-1">City</label>
                <select
                  value={city}
                  onChange={(e) => setCity(e.target.value)}
                  className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-xs text-slate-100"
                >
                  {cityList.map((c) => (
                    <option key={c} value={c}>{c}</option>
                  ))}
                </select>
              </div>
              <button
                type="button"
                onClick={handleAddLocation}
                className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" /> Add Location
              </button>
            </div>
            <TagChipInput
              label="Selected Search Locations"
              items={form.preferredLocations}
              onChange={(preferredLocations) => setForm({ ...form, preferredLocations })}
            />
          </div>
        )}
      </section>

      {/* Safety, Thresholds & Target Platforms */}
      <section className="bg-[#111827] border border-slate-800/80 rounded-xl p-5 space-y-4">
        <h2 className="text-sm font-bold text-indigo-400 border-b border-slate-800 pb-2">
          Account Safety, Thresholds &amp; Platforms
        </h2>

        <label className="flex items-center gap-3 text-sm font-medium text-slate-200 cursor-pointer">
          <input
            type="checkbox"
            checked={form.safeMode}
            onChange={(e) => setForm({ ...form, safeMode: e.target.checked })}
            className="w-4 h-4 accent-indigo-500"
          />
          Enable Account Safety Mode (Daily Cap &amp; Human Emulation Delays)
        </label>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Daily Cap</label>
            <input
              type="number"
              value={form.dailyApplyCap}
              onChange={(e) => setForm({ ...form, dailyApplyCap: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Min Delay (s)</label>
            <input
              type="number"
              value={form.minDelaySeconds}
              onChange={(e) => setForm({ ...form, minDelaySeconds: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Max Delay (s)</label>
            <input
              type="number"
              value={form.maxDelaySeconds}
              onChange={(e) => setForm({ ...form, maxDelaySeconds: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Min Match Score (%)</label>
            <input
              type="number"
              value={form.minScore}
              onChange={(e) => setForm({ ...form, minScore: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Max Jobs / Query</label>
            <input
              type="number"
              value={form.maxJobsPerQuery}
              onChange={(e) => setForm({ ...form, maxJobsPerQuery: Number(e.target.value) })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            />
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Experience Level</label>
            <select
              value={form.experienceLevel}
              onChange={(e) => setForm({ ...form, experienceLevel: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              {['All', 'Fresher', 'Mid', 'Senior'].map((o) => <option key={o}>{o}</option>)}
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Job Type</label>
            <select
              value={form.jobType}
              onChange={(e) => setForm({ ...form, jobType: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              {['All', 'Full-time', 'Internship', 'Contract'].map((o) => <option key={o}>{o}</option>)}
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-400 mb-1">Location Mode</label>
            <select
              value={form.locationType}
              onChange={(e) => setForm({ ...form, locationType: e.target.value })}
              className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3 py-2 text-sm text-slate-100"
            >
              {['All', 'Remote', 'On-site', 'Hybrid'].map((o) => <option key={o}>{o}</option>)}
            </select>
          </div>
        </div>

        <div className="flex flex-wrap gap-6 pt-2">
          {['Indeed', 'Naukri', 'LinkedIn'].map((plat) => (
            <label key={plat} className="inline-flex items-center gap-2 text-sm text-slate-200 cursor-pointer">
              <input
                type="checkbox"
                checked={form.targetPlatforms.includes(plat)}
                onChange={() => togglePlatform(plat)}
                className="w-4 h-4 accent-indigo-500"
              />
              {plat}
            </label>
          ))}
        </div>
      </section>

      <button
        type="submit"
        className="inline-flex items-center gap-2 px-6 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold cursor-pointer"
      >
        <Save className="w-4 h-4" /> Save All Settings
      </button>
    </form>
  );
}
