import { useState, type FormEvent } from 'react';
import { CheckCircle2, ExternalLink, RotateCcw } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { loadSettings, resetSettings, saveSettings, type AppSettings } from '../lib/settings';

export function SettingsPage() {
  const [settings, setSettings] = useState<AppSettings>(() => loadSettings());
  const [savedBanner, setSavedBanner] = useState(false);
  const [healthStatus, setHealthStatus] = useState<string | null>(null);
  const [healthError, setHealthError] = useState<string | null>(null);

  function handleSave(e: FormEvent) {
    e.preventDefault();
    const saved = saveSettings(settings);
    setSettings(saved);
    setSavedBanner(true);
    window.setTimeout(() => setSavedBanner(false), 3000);
  }

  function handleReset() {
    const defaults = resetSettings();
    setSettings(defaults);
    setSavedBanner(true);
    window.setTimeout(() => setSavedBanner(false), 3000);
  }

  async function handleTestConnection() {
    setHealthStatus(null);
    setHealthError(null);
    try {
      const res = await apiClient.checkHealth();
      setHealthStatus(`Connected — Actuator health: ${res.status}`);
    } catch (err) {
      setHealthError(err instanceof ApiClientError ? err.message : 'Unable to reach /actuator/health.');
    }
  }

  const swaggerHref = settings.apiBaseUrl
    ? `${settings.apiBaseUrl}/swagger-ui.html`
    : 'http://localhost:8080/swagger-ui.html';

  return (
    <div className="max-w-2xl space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-slate-900">Settings</h1>
        <p className="text-sm text-slate-500">
          Configure dashboard polling, pagination defaults, and API server connectivity.
        </p>
      </div>

      {savedBanner && (
        <div className="flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
          <CheckCircle2 className="h-4 w-4" />
          Settings saved to browser storage.
        </div>
      )}

      <form onSubmit={handleSave} className="space-y-4 rounded-lg border border-slate-200 bg-white p-5 shadow-sm">
        <div>
          <label className="block text-xs font-medium text-slate-700">
            Backend API Base URL <span className="font-normal text-slate-400">(leave blank to use Vite proxy)</span>
          </label>
          <input
            type="text"
            placeholder="http://localhost:8080"
            value={settings.apiBaseUrl}
            onChange={(e) => setSettings({ ...settings, apiBaseUrl: e.target.value })}
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 font-mono text-xs focus:border-slate-900 focus:outline-none"
          />
        </div>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-medium text-slate-700">Auto-Refresh Interval</label>
            <select
              value={settings.autoRefreshMs}
              onChange={(e) => setSettings({ ...settings, autoRefreshMs: Number(e.target.value) })}
              className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value={0}>Off (manual only)</option>
              <option value={3000}>Every 3 seconds</option>
              <option value={5000}>Every 5 seconds</option>
              <option value={10000}>Every 10 seconds</option>
              <option value={30000}>Every 30 seconds</option>
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700">Default Page Size</label>
            <select
              value={settings.defaultPageSize}
              onChange={(e) => setSettings({ ...settings, defaultPageSize: Number(e.target.value) })}
              className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value={10}>10 rows</option>
              <option value={20}>20 rows</option>
              <option value={50}>50 rows</option>
            </select>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 pt-4">
          <button
            type="button"
            onClick={handleReset}
            className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            <RotateCcw className="h-3.5 w-3.5" />
            Reset Defaults
          </button>
          <button
            type="submit"
            className="rounded-md bg-slate-900 px-4 py-1.5 text-sm font-medium text-white hover:bg-slate-800"
          >
            Save Preferences
          </button>
        </div>
      </form>

      <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-5 shadow-sm">
        <div className="text-sm font-semibold text-slate-900">Diagnostics & External Links</div>
        <div className="flex flex-wrap items-center gap-3">
          <button
            type="button"
            onClick={() => void handleTestConnection()}
            className="rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            Test API Health
          </button>
          <a
            href={swaggerHref}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            Swagger UI
            <ExternalLink className="h-3 w-3" />
          </a>
          <a
            href="http://localhost:15672"
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            RabbitMQ Management
            <ExternalLink className="h-3 w-3" />
          </a>
        </div>
        {healthStatus && <div className="text-xs font-medium text-emerald-700">{healthStatus}</div>}
        {healthError && <div className="text-xs font-medium text-rose-700">{healthError}</div>}
      </div>
    </div>
  );
}
