import { useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  CheckCircle2,
  Download,
  ExternalLink,
  FileText,
  Filter,
  Image as ImageIcon,
  Mail,
  Plus,
  Send,
  Trash2,
  Upload,
  Webhook,
} from 'lucide-react';
import { apiClient, ApiClientError } from '../../api/client';
import { JobStatusBadge } from '../StatusBadges';
import { downloadBase64File, downloadCsvFile, parseCsvRowsForPreview } from '../../lib/csv';
import { shortId } from '../../lib/format';
import type { JobDetail, JobPriority } from '../../types/taskmesh';

function useJobPoller(job: JobDetail | null, setJob: (j: JobDetail) => void) {
  useEffect(() => {
    if (!job) return;
    if (
      job.status === 'COMPLETED' ||
      job.status === 'DEAD' ||
      job.status === 'FAILED' ||
      job.status === 'CANCELLED'
    ) {
      return;
    }
    const timer = window.setInterval(async () => {
      try {
        const refreshed = await apiClient.getJob(job.id);
        setJob(refreshed);
      } catch {
        // retry next tick
      }
    }, 800);
    return () => window.clearInterval(timer);
  }, [job, setJob]);
}

interface InvoiceLineItem {
  name: string;
  quantity: number;
  unitPrice: number;
}

export function PdfInvoicePanel({ onError }: { onError: (msg: string | null) => void }) {
  const [title, setTitle] = useState('Enterprise Cloud Invoice');
  const [invoiceNumber, setInvoiceNumber] = useState('INV-2026-1042');
  const [customerName, setCustomerName] = useState('Acme FinTech Pvt Ltd');
  const [currency, setCurrency] = useState('USD');
  const [taxPercent, setTaxPercent] = useState(18);
  const [notes, setNotes] = useState('Payment due within 15 days. Generated asynchronously by TaskMesh Worker.');
  const [items, setItems] = useState<InvoiceLineItem[]>([
    { name: 'Distributed Worker Fleet (Monthly)', quantity: 4, unitPrice: 149.0 },
    { name: 'High-Priority RabbitMQ Queue SLA', quantity: 1, unitPrice: 199.0 },
    { name: 'Automated Data & PDF Processing', quantity: 2, unitPrice: 75.5 },
  ]);
  const [submitting, setSubmitting] = useState(false);
  const [job, setJob] = useState<JobDetail | null>(null);

  useJobPoller(job, setJob);

  function updateItem(idx: number, patch: Partial<InvoiceLineItem>) {
    setItems((prev) => prev.map((it, i) => (i === idx ? { ...it, ...patch } : it)));
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    onError(null);
    setSubmitting(true);
    try {
      const { job: created } = await apiClient.createJob({
        type: 'PDF_GENERATION',
        priority: 'HIGH',
        maxAttempts: 3,
        payload: {
          title,
          invoiceNumber,
          customerName,
          currency,
          taxPercent,
          notes,
          items,
        },
      });
      setJob(created);
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to generate PDF.');
    } finally {
      setSubmitting(false);
    }
  }

  const res = job?.result ?? null;
  const pdfBase64 = typeof res?.pdfBase64 === 'string' ? res.pdfBase64 : '';

  return (
    <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
      <form
        onSubmit={handleSubmit}
        className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-6"
      >
        <div className="flex items-center justify-between">
          <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
            <FileText className="h-4 w-4 text-slate-700" />
            PDF Invoice &amp; Document Builder
          </h2>
          <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] text-slate-600">
            OpenPDF Engine
          </span>
        </div>

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-medium text-slate-700">Document Title</label>
            <input
              type="text"
              required
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-700">Invoice Number</label>
            <input
              type="text"
              value={invoiceNumber}
              onChange={(e) => setInvoiceNumber(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 font-mono text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-700">Customer / Bill To</label>
            <input
              type="text"
              value={customerName}
              onChange={(e) => setCustomerName(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-xs font-medium text-slate-700">Currency</label>
              <select
                value={currency}
                onChange={(e) => setCurrency(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm"
              >
                <option value="USD">USD</option>
                <option value="INR">INR</option>
                <option value="EUR">EUR</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700">Tax %</label>
              <input
                type="number"
                min={0}
                max={50}
                value={taxPercent}
                onChange={(e) => setTaxPercent(Number(e.target.value))}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm"
              />
            </div>
          </div>
        </div>

        <div className="space-y-2">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-700">Line Items</span>
            <button
              type="button"
              onClick={() => setItems((prev) => [...prev, { name: 'New Service Item', quantity: 1, unitPrice: 50 }])}
              className="inline-flex items-center gap-1 text-xs font-medium text-slate-700 hover:text-slate-900"
            >
              <Plus className="h-3.5 w-3.5" /> Add Item
            </button>
          </div>
          {items.map((item, idx) => (
            <div key={idx} className="grid grid-cols-12 items-center gap-2">
              <input
                type="text"
                value={item.name}
                onChange={(e) => updateItem(idx, { name: e.target.value })}
                className="col-span-6 rounded border border-slate-300 px-2 py-1 text-xs"
                placeholder="Description"
              />
              <input
                type="number"
                min={1}
                value={item.quantity}
                onChange={(e) => updateItem(idx, { quantity: Number(e.target.value) })}
                className="col-span-2 rounded border border-slate-300 px-2 py-1 text-xs"
              />
              <input
                type="number"
                step="0.01"
                value={item.unitPrice}
                onChange={(e) => updateItem(idx, { unitPrice: Number(e.target.value) })}
                className="col-span-3 rounded border border-slate-300 px-2 py-1 text-xs"
              />
              <button
                type="button"
                disabled={items.length <= 1}
                onClick={() => setItems((prev) => prev.filter((_, i) => i !== idx))}
                className="col-span-1 flex justify-center text-slate-400 hover:text-rose-600 disabled:opacity-30"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          ))}
        </div>

        <div>
          <label className="block text-xs font-medium text-slate-700">Invoice Notes</label>
          <input
            type="text"
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-xs"
          />
        </div>

        <button
          type="submit"
          disabled={submitting}
          className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <FileText className="h-4 w-4" />
          {submitting ? 'Queuing PDF Job...' : 'Generate Downloadable PDF'}
        </button>
      </form>

      <div className="flex flex-col justify-between rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-6">
        {!job ? (
          <div className="flex min-h-[300px] flex-col items-center justify-center text-center">
            <FileText className="h-10 w-10 text-slate-300" />
            <h3 className="mt-3 text-sm font-semibold text-slate-900">No PDF Generated Yet</h3>
            <p className="mt-1 max-w-sm text-xs text-slate-500">
              Submit the invoice form to generate a genuine `.pdf` file inside a background worker container.
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-base font-semibold text-slate-900">{String(res?.fileName ?? title)}</span>
                  <JobStatusBadge status={job.status} />
                </div>
                <div className="mt-1 font-mono text-xs text-slate-500">
                  Job #{shortId(job.id)}{' '}
                  <Link to={`/jobs/${job.id}`} className="ml-2 text-slate-700 underline">
                    Inspect trace
                  </Link>
                </div>
              </div>
              {job.status === 'COMPLETED' && pdfBase64 && (
                <button
                  type="button"
                  onClick={() =>
                    downloadBase64File(
                      pdfBase64,
                      'application/pdf',
                      String(res?.fileName ?? 'taskmesh-invoice.pdf')
                    )
                  }
                  className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3.5 py-2 text-xs font-medium text-white hover:bg-emerald-700"
                >
                  <Download className="h-4 w-4" />
                  Download PDF
                </button>
              )}
            </div>

            {job.status === 'COMPLETED' && res && (
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="text-[11px] uppercase text-slate-500">Grand Total</div>
                  <div className="mt-1 text-lg font-semibold text-slate-900">
                    {String(res.currency ?? currency)} {String(res.totalAmount ?? '—')}
                  </div>
                </div>
                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="text-[11px] uppercase text-slate-500">File Size</div>
                  <div className="mt-1 text-lg font-semibold text-slate-900">
                    {Number(res.byteSize ?? 0).toLocaleString()} B
                  </div>
                </div>
                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="text-[11px] uppercase text-slate-500">Pages</div>
                  <div className="mt-1 text-lg font-semibold text-slate-900">{String(res.pageCount ?? 1)}</div>
                </div>
                <div className="col-span-2 rounded-lg border border-slate-200 bg-slate-50 p-3 sm:col-span-3">
                  <div className="text-[11px] uppercase text-slate-500">SHA-256 Integrity Digest</div>
                  <div className="mt-1 break-all font-mono text-xs text-slate-700">{String(res.checksumSha256 ?? '')}</div>
                </div>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

const MESSY_CSV_SAMPLE = `name,email,department
  Alice Johnson ,ALICE@Example.COM,Engineering
Alice Johnson,alice@example.com,Engineering
 ,missing-name@example.com,Sales
Bob   Smith,BOB.SMITH@Corp.io ,Finance
Carol Lee,carol@corp.io,Product
Bob Smith,bob.smith@corp.io,Finance`;

export function DataCleanerPanel({ onError }: { onError: (msg: string | null) => void }) {
  const [csvText, setCsvText] = useState(MESSY_CSV_SAMPLE);
  const [deduplicate, setDeduplicate] = useState(true);
  const [trimWhitespace, setTrimWhitespace] = useState(true);
  const [normalizeEmails, setNormalizeEmails] = useState(true);
  const [requiredColsText, setRequiredColsText] = useState('name, email');
  const [submitting, setSubmitting] = useState(false);
  const [job, setJob] = useState<JobDetail | null>(null);

  useJobPoller(job, setJob);

  async function handleFileUpload(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    setCsvText((await file.text()).trim());
  }

  async function handleClean(e: FormEvent) {
    e.preventDefault();
    onError(null);
    setSubmitting(true);
    try {
      const requireColumns = requiredColsText
        .split(',')
        .map((c) => c.trim())
        .filter(Boolean);
      const { job: created } = await apiClient.createJob({
        type: 'DATA_CLEANING',
        priority: 'MEDIUM',
        maxAttempts: 3,
        payload: {
          csvText,
          deduplicate,
          trimWhitespace,
          normalizeEmails,
          requireColumns,
        },
      });
      setJob(created);
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to submit cleaning job.');
    } finally {
      setSubmitting(false);
    }
  }

  const res = job?.result ?? null;
  const cleanedCsv = typeof res?.csvContent === 'string' ? res.csvContent : '';
  const preview = cleanedCsv ? parseCsvRowsForPreview(cleanedCsv, 12) : { headers: [], rows: [] };

  return (
    <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
      <form
        onSubmit={handleClean}
        className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-5"
      >
        <div className="flex items-center justify-between">
          <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
            <Filter className="h-4 w-4 text-slate-700" />
            Messy CSV Input &amp; ETL Rules
          </h2>
          <label className="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100">
            <Upload className="h-3.5 w-3.5" />
            Upload CSV
            <input type="file" accept=".csv,.txt" onChange={handleFileUpload} className="sr-only" />
          </label>
        </div>

        <textarea
          rows={7}
          value={csvText}
          onChange={(e) => setCsvText(e.target.value)}
          className="w-full rounded-lg border border-slate-300 p-3 font-mono text-xs text-slate-800"
        />

        <div className="space-y-2 text-xs text-slate-700">
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={deduplicate} onChange={(e) => setDeduplicate(e.target.checked)} />
            Remove duplicate rows
          </label>
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={trimWhitespace} onChange={(e) => setTrimWhitespace(e.target.checked)} />
            Trim leading/trailing &amp; repeated spaces
          </label>
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={normalizeEmails} onChange={(e) => setNormalizeEmails(e.target.checked)} />
            Lowercase email columns
          </label>
        </div>

        <div>
          <label className="block text-xs font-medium text-slate-700">Drop Rows Missing Required Columns</label>
          <input
            type="text"
            value={requiredColsText}
            onChange={(e) => setRequiredColsText(e.target.value)}
            placeholder="e.g. name, email"
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-xs"
          />
        </div>

        <button
          type="submit"
          disabled={submitting}
          className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <Filter className="h-4 w-4" />
          {submitting ? 'Cleaning Dataset...' : 'Run ETL Cleaning Pipeline'}
        </button>
      </form>

      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-7">
        {!job ? (
          <div className="flex min-h-[300px] flex-col items-center justify-center text-center">
            <Filter className="h-10 w-10 text-slate-300" />
            <h3 className="mt-3 text-sm font-semibold text-slate-900">Ready to Clean Data</h3>
            <p className="mt-1 max-w-sm text-xs text-slate-500">
              Click <strong>Run ETL Cleaning Pipeline</strong> to remove duplicates, strip whitespace, drop incomplete records, and score dataset quality.
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div className="flex items-center gap-2">
                <span className="font-mono text-sm font-semibold text-slate-900">ETL #{shortId(job.id)}</span>
                <JobStatusBadge status={job.status} />
              </div>
              {job.status === 'COMPLETED' && cleanedCsv && (
                <button
                  type="button"
                  onClick={() => downloadCsvFile('cleaned-dataset', cleanedCsv)}
                  className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3.5 py-1.5 text-xs font-medium text-white hover:bg-emerald-700"
                >
                  <Download className="h-3.5 w-3.5" />
                  Download Clean CSV
                </button>
              )}
            </div>

            {job.status === 'COMPLETED' && res && (
              <>
                <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                  <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                    <div className="text-[11px] uppercase text-slate-500">Rows In / Clean</div>
                    <div className="mt-1 text-lg font-semibold text-slate-900">
                      {String(res.rowsIn)} &rarr; {String(res.rowsClean)}
                    </div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                    <div className="text-[11px] uppercase text-slate-500">Duplicates Removed</div>
                    <div className="mt-1 text-lg font-semibold text-amber-700">{String(res.duplicatesRemoved)}</div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                    <div className="text-[11px] uppercase text-slate-500">Invalid Dropped</div>
                    <div className="mt-1 text-lg font-semibold text-rose-700">{String(res.invalidRowsDropped)}</div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                    <div className="text-[11px] uppercase text-slate-500">Quality Yield</div>
                    <div className="mt-1 text-lg font-semibold text-emerald-700">{String(res.qualityScorePct)}%</div>
                  </div>
                </div>

                {preview.headers.length > 0 && (
                  <div className="overflow-hidden rounded-lg border border-slate-200">
                    <div className="bg-slate-50 px-3 py-2 text-xs font-semibold text-slate-700">
                      Cleaned Output Preview ({String(res.cellsTrimmed)} cells trimmed, {String(res.emailsNormalized)} emails normalized)
                    </div>
                    <div className="overflow-x-auto">
                      <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                        <thead className="bg-white text-slate-500">
                          <tr>
                            {preview.headers.map((h, i) => (
                              <th key={i} className="px-3 py-2 font-medium">{h}</th>
                            ))}
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-100">
                          {preview.rows.map((row, r) => (
                            <tr key={r}>
                              {row.map((cell, c) => (
                                <td key={c} className="px-3 py-2 text-slate-700">{cell}</td>
                              ))}
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </div>
                )}
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

export function ImageStudioPanel({ onError }: { onError: (msg: string | null) => void }) {
  const [imageDataUri, setImageDataUri] = useState<string>('');
  const [width, setWidth] = useState(320);
  const [outputFormat, setOutputFormat] = useState<'PNG' | 'JPEG'>('PNG');
  const [grayscale, setGrayscale] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [job, setJob] = useState<JobDetail | null>(null);

  useJobPoller(job, setJob);

  function generateSampleGraphic() {
    const canvas = document.createElement('canvas');
    canvas.width = 640;
    canvas.height = 360;
    const ctx = canvas.getContext('2d');
    if (ctx) {
      const grad = ctx.createLinearGradient(0, 0, 640, 360);
      grad.addColorStop(0, '#0f172a');
      grad.addColorStop(1, '#2563eb');
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, 640, 360);
      ctx.fillStyle = '#38bdf8';
      ctx.beginPath();
      ctx.arc(510, 120, 70, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = '#ffffff';
      ctx.font = 'bold 36px sans-serif';
      ctx.fillText('TaskMesh Image Studio', 48, 175);
      ctx.font = '20px sans-serif';
      ctx.fillStyle = '#cbd5e1';
      ctx.fillText('640x360 Sample Asset for Worker Resize / Filter', 48, 220);
      setImageDataUri(canvas.toDataURL('image/png'));
    }
  }

  function handleImageUpload(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setImageDataUri(reader.result);
      }
    };
    reader.readAsDataURL(file);
  }

  async function handleProcess(e: FormEvent) {
    e.preventDefault();
    if (!imageDataUri) {
      onError('Please upload an image or click "Generate Sample Graphic" first.');
      return;
    }
    onError(null);
    setSubmitting(true);
    try {
      const { job: created } = await apiClient.createJob({
        type: 'IMAGE_PROCESSING',
        priority: 'MEDIUM',
        maxAttempts: 3,
        payload: {
          imageBase64: imageDataUri,
          width,
          outputFormat,
          grayscale,
        },
      });
      setJob(created);
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to queue image job.');
    } finally {
      setSubmitting(false);
    }
  }

  const res = job?.result ?? null;
  const outputB64 = typeof res?.outputBase64 === 'string' ? res.outputBase64 : '';

  return (
    <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
      <form
        onSubmit={handleProcess}
        className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-5"
      >
        <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
          <ImageIcon className="h-4 w-4 text-slate-700" />
          Image Resize &amp; Format Studio
        </h2>

        <div className="flex flex-wrap gap-2">
          <label className="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-slate-300 bg-slate-50 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100">
            <Upload className="h-3.5 w-3.5" />
            Upload PNG / JPG
            <input type="file" accept="image/png,image/jpeg" onChange={handleImageUpload} className="sr-only" />
          </label>
          <button
            type="button"
            onClick={generateSampleGraphic}
            className="rounded-md bg-slate-100 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-200"
          >
            Generate Sample Graphic (640x360)
          </button>
        </div>

        {imageDataUri && (
          <img src={imageDataUri} alt="Input preview" className="max-h-40 rounded border border-slate-200" />
        )}

        <div className="grid grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-medium text-slate-700">Target Width (px)</label>
            <input
              type="number"
              min={16}
              max={4096}
              value={width}
              onChange={(e) => setWidth(Number(e.target.value))}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-700">Output Format</label>
            <select
              value={outputFormat}
              onChange={(e) => setOutputFormat(e.target.value as 'PNG' | 'JPEG')}
              className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm"
            >
              <option value="PNG">PNG</option>
              <option value="JPEG">JPEG</option>
            </select>
          </div>
        </div>

        <label className="flex items-center gap-2 text-xs text-slate-700">
          <input type="checkbox" checked={grayscale} onChange={(e) => setGrayscale(e.target.checked)} />
          Convert to Grayscale
        </label>

        <button
          type="submit"
          disabled={submitting}
          className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <ImageIcon className="h-4 w-4" />
          {submitting ? 'Processing Image...' : 'Resize & Convert in Background'}
        </button>
      </form>

      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-7">
        {!job ? (
          <div className="flex min-h-[280px] flex-col items-center justify-center text-center">
            <ImageIcon className="h-10 w-10 text-slate-300" />
            <h3 className="mt-3 text-sm font-semibold text-slate-900">Processed Output Appears Here</h3>
            <p className="mt-1 max-w-sm text-xs text-slate-500">
              Generate or upload an image on the left to resize and transform it inside a background worker.
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div className="flex items-center gap-2">
                <span className="font-mono text-sm font-semibold text-slate-900">Image #{shortId(job.id)}</span>
                <JobStatusBadge status={job.status} />
              </div>
              {job.status === 'COMPLETED' && outputB64 && (
                <button
                  type="button"
                  onClick={() =>
                    downloadBase64File(
                      outputB64,
                      String(res?.contentType ?? 'image/png'),
                      String(res?.fileName ?? 'processed.png')
                    )
                  }
                  className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3.5 py-1.5 text-xs font-medium text-white hover:bg-emerald-700"
                >
                  <Download className="h-3.5 w-3.5" />
                  Download {String(res?.outputFormat ?? 'PNG')}
                </button>
              )}
            </div>

            {job.status === 'COMPLETED' && res && (
              <>
                <div className="grid grid-cols-3 gap-3 text-xs">
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Original</div>
                    <div className="font-mono font-semibold text-slate-900">
                      {String(res.originalWidth)}x{String(res.originalHeight)} ({Number(res.inputByteSize).toLocaleString()} B)
                    </div>
                  </div>
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Processed</div>
                    <div className="font-mono font-semibold text-slate-900">
                      {String(res.outputWidth)}x{String(res.outputHeight)} ({Number(res.outputByteSize).toLocaleString()} B)
                    </div>
                  </div>
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Mode</div>
                    <div className="font-semibold text-slate-900">
                      {String(res.outputFormat)} {res.grayscale ? '(Grayscale)' : '(Color)'}
                    </div>
                  </div>
                </div>
                {outputB64 && (
                  <img
                    src={`data:${String(res.contentType ?? 'image/png')};base64,${outputB64}`}
                    alt="Processed output"
                    className="max-h-72 rounded border border-slate-200"
                  />
                )}
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

export function CommsStudioPanel({ onError }: { onError: (msg: string | null) => void }) {
  const [channel, setChannel] = useState<'email' | 'webhook'>('email');
  const [priority, setPriority] = useState<JobPriority>('HIGH');
  const [emailTo, setEmailTo] = useState('customer@example.com');
  const [emailTemplate, setEmailTemplate] = useState('ORDER_CONFIRMATION');
  const [orderId, setOrderId] = useState('ORD-2026-884');
  const [emailSubject, setEmailSubject] = useState('');
  const [emailBody, setEmailBody] = useState('');

  const [webhookUrl, setWebhookUrl] = useState('https://httpbin.org/post');
  const [webhookMethod, setWebhookMethod] = useState('POST');
  const [webhookBody, setWebhookBody] = useState('{\n  "event": "payout.settled",\n  "amount": 1250.00,\n  "currency": "USD"\n}');

  const [submitting, setSubmitting] = useState(false);
  const [job, setJob] = useState<JobDetail | null>(null);

  useJobPoller(job, setJob);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    onError(null);
    setSubmitting(true);
    try {
      if (channel === 'email') {
        const payload: Record<string, unknown> = {
          to: emailTo,
          template: emailTemplate,
          orderId,
        };
        if (emailSubject.trim()) payload.subject = emailSubject.trim();
        if (emailBody.trim()) payload.body = emailBody.trim();
        const { job: created } = await apiClient.createJob({
          type: 'EMAIL_NOTIFICATION',
          priority,
          maxAttempts: 3,
          payload,
        });
        setJob(created);
      } else {
        const parsedBody = webhookBody.trim() ? JSON.parse(webhookBody) : undefined;
        const { job: created } = await apiClient.createJob({
          type: 'WEBHOOK_DELIVERY',
          priority,
          maxAttempts: 3,
          payload: {
            url: webhookUrl,
            method: webhookMethod,
            body: parsedBody,
          },
        });
        setJob(created);
      }
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to dispatch notification job.');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
      <form
        onSubmit={handleSubmit}
        className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-6"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => { setChannel('email'); setJob(null); }}
              className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium ${
                channel === 'email' ? 'bg-slate-900 text-white' : 'bg-slate-100 text-slate-700'
              }`}
            >
              <Mail className="h-3.5 w-3.5" /> Transactional Email
            </button>
            <button
              type="button"
              onClick={() => { setChannel('webhook'); setJob(null); }}
              className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium ${
                channel === 'webhook' ? 'bg-slate-900 text-white' : 'bg-slate-100 text-slate-700'
              }`}
            >
              <Webhook className="h-3.5 w-3.5" /> HTTP Webhook
            </button>
          </div>
          {channel === 'email' && (
            <a
              href="http://localhost:8025"
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 text-xs font-medium text-sky-700 hover:underline"
            >
              Open Mailpit Inbox <ExternalLink className="h-3 w-3" />
            </a>
          )}
        </div>

        {channel === 'email' ? (
          <div className="space-y-3">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-slate-700">Recipient Email</label>
                <input
                  type="email"
                  required
                  value={emailTo}
                  onChange={(e) => setEmailTo(e.target.value)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700">Template</label>
                <select
                  value={emailTemplate}
                  onChange={(e) => setEmailTemplate(e.target.value)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm"
                >
                  <option value="ORDER_CONFIRMATION">Order Confirmation</option>
                  <option value="INVOICE_RECEIPT">Invoice Receipt</option>
                  <option value="GENERAL_ALERT">General Alert</option>
                </select>
              </div>
            </div>
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-slate-700">Order / Reference ID</label>
                <input
                  type="text"
                  value={orderId}
                  onChange={(e) => setOrderId(e.target.value)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700">Priority</label>
                <select
                  value={priority}
                  onChange={(e) => setPriority(e.target.value as JobPriority)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm"
                >
                  <option value="HIGH">HIGH</option>
                  <option value="MEDIUM">MEDIUM</option>
                  <option value="LOW">LOW</option>
                </select>
              </div>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700">Custom Subject <span className="text-slate-400">(optional)</span></label>
              <input
                type="text"
                value={emailSubject}
                onChange={(e) => setEmailSubject(e.target.value)}
                placeholder="Auto-generated from template if blank"
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700">Custom Message <span className="text-slate-400">(optional)</span></label>
              <textarea
                rows={4}
                value={emailBody}
                onChange={(e) => setEmailBody(e.target.value)}
                placeholder="Leave blank to use the template message..."
                className="mt-1 w-full rounded-md border border-slate-300 p-2.5 text-xs"
              />
            </div>
          </div>
        ) : (
          <div className="space-y-3">
            <div className="grid grid-cols-3 gap-3">
              <div className="col-span-2">
                <label className="block text-xs font-medium text-slate-700">Target Webhook URL</label>
                <input
                  type="url"
                  required
                  value={webhookUrl}
                  onChange={(e) => setWebhookUrl(e.target.value)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700">Method</label>
                <select
                  value={webhookMethod}
                  onChange={(e) => setWebhookMethod(e.target.value)}
                  className="mt-1 w-full rounded-md border border-slate-300 px-2 py-1.5 text-sm"
                >
                  <option value="POST">POST</option>
                  <option value="PUT">PUT</option>
                  <option value="GET">GET</option>
                </select>
              </div>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700">JSON Body</label>
              <textarea
                rows={5}
                value={webhookBody}
                onChange={(e) => setWebhookBody(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 p-2.5 font-mono text-xs"
              />
            </div>
          </div>
        )}

        <button
          type="submit"
          disabled={submitting}
          className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <Send className="h-4 w-4" />
          {submitting ? 'Queuing...' : channel === 'email' ? 'Send Background Email' : 'Dispatch Webhook'}
        </button>
      </form>

      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-6">
        {!job ? (
          <div className="flex min-h-[280px] flex-col items-center justify-center text-center">
            <Mail className="h-10 w-10 text-slate-300" />
            <h3 className="mt-3 text-sm font-semibold text-slate-900">Delivery Receipt Appears Here</h3>
            <p className="mt-1 max-w-sm text-xs text-slate-500">
              Emails sent locally arrive in Mailpit at <strong>http://localhost:8025</strong>; webhooks show live HTTP status codes and response latency.
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div className="flex items-center gap-2">
                <span className="font-mono text-sm font-semibold text-slate-900">{job.type}</span>
                <JobStatusBadge status={job.status} />
              </div>
              <Link to={`/jobs/${job.id}`} className="text-xs font-medium text-slate-700 underline">
                Execution Trace
              </Link>
            </div>
            {job.lastError && (
              <div className="rounded border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800">
                {job.lastError}
              </div>
            )}
            {job.status === 'COMPLETED' && job.result && (
              <div className="space-y-3 text-xs">
                <div className="flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-emerald-900">
                  <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-600" />
                  <span>
                    {channel === 'email'
                      ? `Email delivered to ${String(job.result.to)} in ${String(job.result.deliveryTimeMs)} ms`
                      : `HTTP ${String(job.result.statusCode)} response in ${String(job.result.responseTimeMs)} ms`}
                  </span>
                </div>
                <pre className="max-h-64 overflow-auto rounded-lg bg-slate-900 p-3 font-mono text-[11px] text-slate-100">
                  {JSON.stringify(job.result, null, 2)}
                </pre>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
