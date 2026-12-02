import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Check, Copy, KeyRound, Plus, Trash2 } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { ErrorBanner } from '../components/UiPrimitives';
import { formatDateTime, formatRelativeTime } from '../lib/format';
import type { ApiKeyInfo } from '../types/taskmesh';

export function ApiKeysPage() {
  const [keys, setKeys] = useState<ApiKeyInfo[]>([]);
  const [name, setName] = useState('');
  const [createdSecret, setCreatedSecret] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchKeys = useCallback(async () => {
    try {
      const data = await apiClient.listApiKeys();
      setKeys(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load API keys.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void fetchKeys();
  }, [fetchKeys]);

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    if (!name.trim()) return;
    setSubmitting(true);
    setError(null);
    try {
      const created = await apiClient.createApiKey(name.trim());
      setCreatedSecret(created.rawKey);
      setCopied(false);
      setName('');
      await fetchKeys();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to create API key.');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRevoke(id: string) {
    try {
      await apiClient.revokeApiKey(id);
      await fetchKeys();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to revoke API key.');
    }
  }

  async function handleCopy() {
    if (!createdSecret) return;
    await navigator.clipboard.writeText(createdSecret);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 2000);
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-slate-900">API Key Management</h1>
        <p className="text-sm text-slate-500">
          Create and revoke <code className="font-mono">X-API-Key</code> credentials. Keys are stored as SHA-256 hashes.
        </p>
      </div>

      {error && <ErrorBanner message={error} onRetry={() => void fetchKeys()} />}

      {createdSecret && (
        <div className="rounded-lg border border-emerald-300 bg-emerald-50 p-4">
          <div className="text-sm font-semibold text-emerald-900">
            API Key Created — Copy It Now
          </div>
          <p className="mt-0.5 text-xs text-emerald-800">
            For security, this secret will never be shown again. Pass it via the <code className="font-mono">X-API-Key</code> header.
          </p>
          <div className="mt-2.5 flex items-center gap-2">
            <code className="flex-1 rounded border border-emerald-200 bg-white px-3 py-1.5 font-mono text-xs text-slate-900">
              {createdSecret}
            </code>
            <button
              type="button"
              onClick={() => void handleCopy()}
              className="inline-flex items-center gap-1 rounded border border-emerald-300 bg-white px-3 py-1.5 text-xs font-medium text-emerald-800 hover:bg-emerald-100"
            >
              {copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
              {copied ? 'Copied' : 'Copy'}
            </button>
          </div>
        </div>
      )}

      <form
        onSubmit={handleCreate}
        className="flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-white p-4 shadow-sm"
      >
        <div className="min-w-[240px] flex-1">
          <label className="block text-xs font-medium text-slate-700">New Key Name</label>
          <input
            type="text"
            required
            minLength={2}
            maxLength={100}
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="e.g. ci-pipeline or billing-service"
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
          />
        </div>
        <button
          type="submit"
          disabled={submitting}
          className="inline-flex items-center gap-1.5 rounded-md bg-slate-900 px-4 py-1.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <Plus className="h-4 w-4" />
          {submitting ? 'Generating...' : 'Generate API Key'}
        </button>
      </form>

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
        {loading ? (
          <div className="p-8 text-center text-sm text-slate-500">Loading API keys...</div>
        ) : keys.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            <KeyRound className="mx-auto mb-2 h-6 w-6 text-slate-300" />
            No API keys created yet.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 font-medium">Name</th>
                  <th className="px-4 py-2.5 font-medium">Prefix</th>
                  <th className="px-4 py-2.5 font-medium">Status</th>
                  <th className="px-4 py-2.5 font-medium">Created</th>
                  <th className="px-4 py-2.5 font-medium">Last Used</th>
                  <th className="px-4 py-2.5 font-medium">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {keys.map((key) => (
                  <tr key={key.id}>
                    <td className="px-4 py-2.5 text-sm font-medium text-slate-900">{key.name}</td>
                    <td className="px-4 py-2.5 font-mono text-xs text-slate-600">{key.keyPrefix}...</td>
                    <td className="px-4 py-2.5">
                      <span
                        className={`inline-flex rounded border px-2 py-0.5 text-xs font-medium ${
                          key.revoked
                            ? 'border-zinc-200 bg-zinc-100 text-zinc-600'
                            : 'border-emerald-200 bg-emerald-50 text-emerald-700'
                        }`}
                      >
                        {key.revoked ? 'REVOKED' : 'ACTIVE'}
                      </span>
                    </td>
                    <td className="px-4 py-2.5 text-xs text-slate-500">{formatDateTime(key.createdAt)}</td>
                    <td className="px-4 py-2.5 text-xs text-slate-500">{formatRelativeTime(key.lastUsedAt)}</td>
                    <td className="px-4 py-2.5">
                      {!key.revoked && (
                        <button
                          type="button"
                          onClick={() => void handleRevoke(key.id)}
                          className="inline-flex items-center gap-1 rounded border border-rose-300 bg-rose-50 px-2.5 py-1 text-xs font-medium text-rose-700 hover:bg-rose-100"
                        >
                          <Trash2 className="h-3 w-3" />
                          Revoke
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
