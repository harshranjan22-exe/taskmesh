import { useCallback, useEffect, useState } from 'react';
import { Layers, RefreshCw } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { ErrorBanner, StatCard } from '../components/UiPrimitives';
import { loadSettings } from '../lib/settings';
import type { QueueInfo } from '../types/taskmesh';

export function QueueMonitorPage() {
  const [queues, setQueues] = useState<QueueInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const fetchQueues = useCallback(async () => {
    try {
      const data = await apiClient.listQueues();
      setQueues(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load RabbitMQ queue status.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void fetchQueues();
    const { autoRefreshMs } = loadSettings();
    if (autoRefreshMs <= 0) return;
    const timer = window.setInterval(() => void fetchQueues(), autoRefreshMs);
    return () => window.clearInterval(timer);
  }, [fetchQueues]);

  const totalPending = queues.filter((q) => !q.deadLetterQueue).reduce((acc, q) => acc + q.messageCount, 0);
  const dlqCount = queues.filter((q) => q.deadLetterQueue).reduce((acc, q) => acc + q.messageCount, 0);
  const totalConsumers = queues.reduce((acc, q) => acc + q.consumerCount, 0);

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-slate-900">Queue Monitor</h1>
          <p className="text-sm text-slate-500">
            Live RabbitMQ queue depth, active consumers, and dead-letter queue status.
          </p>
        </div>
        <button
          type="button"
          onClick={() => void fetchQueues()}
          className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
        >
          <RefreshCw className="h-3.5 w-3.5" />
          Refresh
        </button>
      </div>

      {error && <ErrorBanner message={error} onRetry={() => void fetchQueues()} />}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <StatCard label="Pending Queue Depth" value={totalPending} icon={<Layers className="h-4 w-4" />} />
        <StatCard label="Dead-Letter Queue (DLQ)" value={dlqCount} tone={dlqCount > 0 ? 'danger' : 'neutral'} />
        <StatCard label="Active AMQP Consumers" value={totalConsumers} tone={totalConsumers > 0 ? 'success' : 'warning'} />
      </div>

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
        {loading && queues.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">Inspecting RabbitMQ queues...</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 font-medium">Queue Name</th>
                  <th className="px-4 py-2.5 font-medium">Category</th>
                  <th className="px-4 py-2.5 font-medium">Broker Status</th>
                  <th className="px-4 py-2.5 font-medium">Messages Ready</th>
                  <th className="px-4 py-2.5 font-medium">Consumers</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {queues.map((q) => (
                  <tr key={q.name}>
                    <td className="px-4 py-3 font-mono text-xs font-medium text-slate-900">{q.name}</td>
                    <td className="px-4 py-3">
                      <span
                        className={`rounded border px-2 py-0.5 text-xs font-medium ${
                          q.deadLetterQueue
                            ? 'border-red-200 bg-red-50 text-red-700'
                            : 'border-slate-200 bg-slate-50 text-slate-700'
                        }`}
                      >
                        {q.category}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-xs">
                      <span
                        className={`inline-flex items-center gap-1.5 font-medium ${
                          q.available ? 'text-emerald-700' : 'text-rose-700'
                        }`}
                      >
                        <span className={`h-2 w-2 rounded-full ${q.available ? 'bg-emerald-500' : 'bg-rose-500'}`} />
                        {q.available ? 'Available' : 'Unavailable'}
                      </span>
                    </td>
                    <td className="px-4 py-3 font-mono text-sm font-semibold text-slate-900">{q.messageCount}</td>
                    <td className="px-4 py-3 font-mono text-sm text-slate-700">{q.consumerCount}</td>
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
