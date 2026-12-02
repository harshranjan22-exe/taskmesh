import { useState, type FormEvent } from 'react';
import { X } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import type { JobDetail, JobPriority, JobType } from '../types/taskmesh';

const DEFAULT_PAYLOADS: Record<JobType, string> = {
  REPORT_GENERATION: JSON.stringify(
    {
      title: 'Daily Operations Summary',
      format: 'CSV',
      records: [{ amount: 120 }, { amount: 280 }, { amount: 95 }],
    },
    null,
    2
  ),
  TEXT_PROCESSING: JSON.stringify(
    {
      text: 'TaskMesh processes background jobs reliably across distributed workers.',
      operation: 'UPPERCASE',
    },
    null,
    2
  ),
  WEBHOOK_DELIVERY: JSON.stringify(
    {
      url: 'https://httpbin.org/post',
      method: 'POST',
      body: {
        event: 'order.created',
        orderId: 'ORD-1042',
        source: 'taskmesh-worker',
      },
    },
    null,
    2
  ),
  PDF_GENERATION: JSON.stringify(
    {
      title: 'Enterprise SaaS Invoice',
      invoiceNumber: 'INV-2026-1042',
      customerName: 'Acme Corp',
      currency: 'USD',
      taxPercent: 10,
      items: [
        { name: 'Worker Cluster Hours', quantity: 40, unitPrice: 12.5 },
        { name: 'Priority Queue SLA', quantity: 1, unitPrice: 99.0 },
      ],
    },
    null,
    2
  ),
  EMAIL_NOTIFICATION: JSON.stringify(
    {
      to: 'customer@example.com',
      template: 'ORDER_CONFIRMATION',
      orderId: 'ORD-1042',
      amount: '$149.00',
    },
    null,
    2
  ),
  DATA_CLEANING: JSON.stringify(
    {
      csvText: 'name,email,region\n  Alice ,ALICE@Corp.com,North\nAlice,alice@corp.com,North\nBob,bob@corp.com,South',
      deduplicate: true,
      trimWhitespace: true,
      normalizeEmails: true,
    },
    null,
    2
  ),
  IMAGE_PROCESSING: JSON.stringify(
    {
      imageBase64: '',
      width: 320,
      outputFormat: 'PNG',
      grayscale: false,
    },
    null,
    2
  ),
  DOCUMENT_INTELLIGENCE: JSON.stringify(
    {
      title: 'Meeting Notes Summary',
      text: 'TaskMesh workers process distributed jobs reliably. Engineering must rotate API keys before Friday.',
      maxSentences: 2,
    },
    null,
    2
  ),
};

export function SubmitJobModal({
  open,
  onClose,
  onSubmitted,
}: {
  open: boolean;
  onClose: () => void;
  onSubmitted: (job: JobDetail, replay: boolean) => void;
}) {
  const [type, setType] = useState<JobType>('REPORT_GENERATION');
  const [priority, setPriority] = useState<JobPriority>('MEDIUM');
  const [maxAttempts, setMaxAttempts] = useState<number>(3);
  const [idempotencyKey, setIdempotencyKey] = useState<string>('');
  const [scheduledFor, setScheduledFor] = useState<string>('');
  const [cronExpression, setCronExpression] = useState<string>('');
  const [payloadText, setPayloadText] = useState<string>(DEFAULT_PAYLOADS.REPORT_GENERATION);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!open) return null;

  function handleTypeChange(nextType: JobType) {
    setType(nextType);
    setPayloadText(DEFAULT_PAYLOADS[nextType]);
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);

    let parsedPayload: Record<string, unknown>;
    try {
      const parsed = JSON.parse(payloadText);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        setError('Payload must be a JSON object.');
        return;
      }
      parsedPayload = parsed as Record<string, unknown>;
    } catch {
      setError('Payload contains invalid JSON.');
      return;
    }

    setSubmitting(true);
    try {
      if (scheduledFor.trim() || cronExpression.trim()) {
        await apiClient.createScheduledJob({
          type,
          priority,
          payload: parsedPayload,
          maxAttempts,
          scheduledFor: scheduledFor.trim() ? new Date(scheduledFor).toISOString() : undefined,
          cronExpression: cronExpression.trim() || undefined,
        });
        onClose();
      } else {
        const result = await apiClient.createJob({
          type,
          priority,
          payload: parsedPayload,
          maxAttempts,
          idempotencyKey: idempotencyKey.trim() || undefined,
        });
        onSubmitted(result.job, result.replay);
        onClose();
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        setError(err.message);
      } else {
        setError('Failed to submit job.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
      <div className="w-full max-w-xl rounded-lg border border-slate-200 bg-white shadow-xl">
        <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3.5">
          <h2 className="text-base font-semibold text-slate-900">Submit Background Job</h2>
          <button
            type="button"
            onClick={onClose}
            className="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4 p-5">
          {error && (
            <div className="rounded border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700">
              {error}
            </div>
          )}

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <div>
              <label className="block text-xs font-medium text-slate-700">Job Type</label>
              <select
                value={type}
                onChange={(e) => handleTypeChange(e.target.value as JobType)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              >
                <option value="REPORT_GENERATION">REPORT_GENERATION</option>
                <option value="DOCUMENT_INTELLIGENCE">DOCUMENT_INTELLIGENCE</option>
                <option value="PDF_GENERATION">PDF_GENERATION</option>
                <option value="DATA_CLEANING">DATA_CLEANING</option>
                <option value="EMAIL_NOTIFICATION">EMAIL_NOTIFICATION</option>
                <option value="IMAGE_PROCESSING">IMAGE_PROCESSING</option>
                <option value="WEBHOOK_DELIVERY">WEBHOOK_DELIVERY</option>
                <option value="TEXT_PROCESSING">TEXT_PROCESSING</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">Priority</label>
              <select
                value={priority}
                onChange={(e) => setPriority(e.target.value as JobPriority)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              >
                <option value="HIGH">HIGH</option>
                <option value="MEDIUM">MEDIUM</option>
                <option value="LOW">LOW</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">Max Attempts</label>
              <input
                type="number"
                min={1}
                max={20}
                value={maxAttempts}
                onChange={(e) => setMaxAttempts(Number(e.target.value))}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              />
            </div>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label className="block text-xs font-medium text-slate-700">
                Idempotency Key <span className="font-normal text-slate-400">(optional)</span>
              </label>
              <input
                type="text"
                placeholder="e.g. order-export-2026-12-02"
                value={idempotencyKey}
                onChange={(e) => setIdempotencyKey(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 font-mono text-xs focus:border-slate-900 focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">
                Schedule For <span className="font-normal text-slate-400">(optional, local time)</span>
              </label>
              <input
                type="datetime-local"
                value={scheduledFor}
                onChange={(e) => setScheduledFor(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-xs focus:border-slate-900 focus:outline-none"
              />
            </div>
          </div>

          <div>
            <div className="flex items-center justify-between">
              <label className="block text-xs font-medium text-slate-700">
                Recurring Cron Expression <span className="font-normal text-slate-400">(optional, 6-field Spring cron)</span>
              </label>
              <div className="flex gap-2 text-[11px]">
                <button type="button" onClick={() => setCronExpression('0 * * * * *')} className="text-sky-700 hover:underline">
                  Every 1m
                </button>
                <button type="button" onClick={() => setCronExpression('0 */5 * * * *')} className="text-sky-700 hover:underline">
                  Every 5m
                </button>
                <button type="button" onClick={() => setCronExpression('0 0 0 * * *')} className="text-sky-700 hover:underline">
                  Nightly
                </button>
              </div>
            </div>
            <input
              type="text"
              placeholder="e.g. 0 0 * * * * (hourly) or leave empty for one-time"
              value={cronExpression}
              onChange={(e) => setCronExpression(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 font-mono text-xs focus:border-slate-900 focus:outline-none"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700">JSON Payload</label>
            <textarea
              rows={7}
              value={payloadText}
              onChange={(e) => setPayloadText(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 p-2.5 font-mono text-xs focus:border-slate-900 focus:outline-none"
            />
          </div>

          <div className="flex items-center justify-end gap-2 border-t border-slate-200 pt-3">
            <button
              type="button"
              onClick={onClose}
              className="rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-md bg-slate-900 px-4 py-1.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
            >
              {submitting ? 'Submitting...' : scheduledFor ? 'Schedule Job' : 'Submit Job'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
