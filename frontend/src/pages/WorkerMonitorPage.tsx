import { useCallback, useEffect, useState } from 'react';
import { RefreshCw, Server } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { WorkerStatusBadge } from '../components/StatusBadges';
import { ErrorBanner, StatCard } from '../components/UiPrimitives';
import { formatDateTime, formatRelativeTime } from '../lib/format';
import { loadSettings } from '../lib/settings';
import type { WorkerInfo } from '../types/taskmesh';

export function WorkerMonitorPage() {
  const [workers, setWorkers] = useState<WorkerInfo[]>([]);
  const [selected, setSelected] = useState<WorkerInfo | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const fetchWorkers = useCallback(async () => {
    try {
      const data = await apiClient.listWorkers();
      setWorkers(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load workers.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void fetchWorkers();
    const { autoRefreshMs } = loadSettings();
    if (autoRefreshMs <= 0) return;
    const timer = window.setInterval(() => void fetchWorkers(), autoRefreshMs);
    return () => window.clearInterval(timer);
  }, [fetchWorkers]);

  async function inspectWorker(id: string) {
    try {
      const detail = await apiClient.getWorker(id);
      setSelected(detail);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to inspect worker.');
    }
  }

  const upCount = workers.filter((w) => w.status === 'UP').length;
  const staleCount = workers.filter((w) => w.status === 'STALE').length;
  const activeJobs = workers.reduce((acc, w) => acc + w.activeJobs, 0);
  const capacity = workers.filter((w) => w.status === 'UP').reduce((acc, w) => acc + w.concurrency, 0);

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-slate-900">Worker Monitor</h1>
          <p className="text-sm text-slate-500">
            Real-time worker health, heartbeats, active load, and throughput counters.
          </p>
        </div>
        <button
          type="button"
          onClick={() => void fetchWorkers()}
          className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
        >
          <RefreshCw className="h-3.5 w-3.5" />
          Refresh
        </button>
      </div>

      {error && <ErrorBanner message={error} onRetry={() => void fetchWorkers()} />}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard label="Online Workers (UP)" value={upCount} tone={upCount > 0 ? 'success' : 'warning'} icon={<Server className="h-4 w-4" />} />
        <StatCard label="Stale Workers" value={staleCount} tone={staleCount > 0 ? 'danger' : 'neutral'} />
        <StatCard label="Active Executions" value={activeJobs} subtext={`Online slot capacity: ${capacity}`} />
        <StatCard label="Total Registered" value={workers.length} />
      </div>

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
        {loading && workers.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">Loading workers...</div>
        ) : workers.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            No worker instances have registered yet. Start a process with profile <code className="font-mono">worker</code>.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 font-medium">Worker ID</th>
                  <th className="px-4 py-2.5 font-medium">Hostname</th>
                  <th className="px-4 py-2.5 font-medium">Status</th>
                  <th className="px-4 py-2.5 font-medium">Active / Concurrency</th>
                  <th className="px-4 py-2.5 font-medium">Processed</th>
                  <th className="px-4 py-2.5 font-medium">Failed</th>
                  <th className="px-4 py-2.5 font-medium">Last Heartbeat</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {workers.map((w) => (
                  <tr
                    key={w.id}
                    onClick={() => void inspectWorker(w.id)}
                    className="cursor-pointer hover:bg-slate-50"
                  >
                    <td className="px-4 py-2.5 font-mono text-xs font-medium text-slate-900">{w.id}</td>
                    <td className="px-4 py-2.5 text-xs text-slate-600">{w.hostname}</td>
                    <td className="px-4 py-2.5">
                      <WorkerStatusBadge status={w.status} />
                    </td>
                    <td className="px-4 py-2.5 font-mono text-xs text-slate-700">
                      {w.activeJobs} / {w.concurrency}
                    </td>
                    <td className="px-4 py-2.5 font-mono text-xs text-emerald-700">{w.processedCount}</td>
                    <td className="px-4 py-2.5 font-mono text-xs text-rose-700">{w.failedCount}</td>
                    <td className="px-4 py-2.5 text-xs text-slate-500">
                      {formatRelativeTime(w.lastHeartbeatAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {selected && (
        <div className="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
          <div className="flex items-center justify-between border-b border-slate-200 pb-2.5">
            <h2 className="font-mono text-sm font-semibold text-slate-900">{selected.id}</h2>
            <WorkerStatusBadge status={selected.status} />
          </div>
          <div className="mt-3 grid grid-cols-2 gap-4 text-xs sm:grid-cols-4">
            <div>
              <div className="text-slate-500">Hostname</div>
              <div className="mt-0.5 font-medium text-slate-800">{selected.hostname}</div>
            </div>
            <div>
              <div className="text-slate-500">Started At</div>
              <div className="mt-0.5 text-slate-800">{formatDateTime(selected.startedAt)}</div>
            </div>
            <div>
              <div className="text-slate-500">Last Heartbeat</div>
              <div className="mt-0.5 text-slate-800">{formatDateTime(selected.lastHeartbeatAt)}</div>
            </div>
            <div>
              <div className="text-slate-500">Stopped At</div>
              <div className="mt-0.5 text-slate-800">{formatDateTime(selected.stoppedAt)}</div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
