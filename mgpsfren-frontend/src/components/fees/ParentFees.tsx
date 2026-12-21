import { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import { Copy, Check, Smartphone, ChevronDown, ChevronUp, Download, Eye, Share2, Clock, XCircle, CheckCircle2 } from 'lucide-react';
import { ledgerApi, type FeeLedger, type FileUpload, type LedgerLine, type ReceiptView, type UpiClaim } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { inr } from '../ui/charts';
import { readAttachment } from '../communication/templates';
import { PrivateImage } from '../daily/shared';
import { downloadReceipt, modeLabel, previewReceipt, shareReceipt } from './receipts';

const today = () => {
  const d = new Date();
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
};
const fmt = (iso?: string | null) => (iso ? new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '');
const INST_LABEL: Record<string, string> = { PAID: 'Paid', PART: 'Part paid', OVERDUE: 'Overdue', DUE: 'Due', UPCOMING: 'Upcoming' };
const INST_CLASS: Record<string, string> = { PAID: 'paid', PART: 'partial', OVERDUE: 'due', DUE: 'pending', UPCOMING: 'inactive' };

/** A parent's fees: what is due and when, paying the school by UPI, reporting the payment, and receipts. */
export default function ParentFees({ studentId }: { studentId: string }) {
  const [ledger, setLedger] = useState<FeeLedger | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    setLedger(null);
    setError('');
    ledgerApi.myChild(studentId).then((l) => live && setLedger(l)).catch((e) => live && setError(e.message || 'Could not load fees'));
    return () => { live = false; };
  }, [studentId, attempt]);

  if (error) return <section className="card"><ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /></section>;
  if (!ledger) return <section className="card"><SkeletonRows rows={5} height={24} label="Loading fees" /></section>;
  if (ledger.lines.length === 0) return <div className="empty-state"><strong>No fees yet</strong>Fees appear here once the school adds them.</div>;

  const t = ledger.totals;
  const pending = ledger.claims.filter((c) => c.status === 'SUBMITTED');
  const school = { name: ledger.schoolName, logo: ledger.schoolLogo };
  return (
    <div className="layout" style={{ gap: 14 }}>
      <section className="card layout" style={{ gap: 12 }}>
        <div className="summary-strip">
          <div className={t.dueNow > 0 ? 'due' : 'ok'}><span>Due now</span><strong>{t.dueNow > 0 ? inr(t.dueNow) : 'Nothing'}</strong></div>
          <div><span>Next due</span><strong>{t.nextDue ? `${inr(t.nextDue.amount - t.nextDue.paid)}` : '—'}</strong>{t.nextDue && <span>{t.nextDue.label} · by {fmt(t.nextDue.dueDate)}</span>}</div>
          <div className="ok"><span>Paid</span><strong>{inr(t.paid)}</strong>{t.discount > 0 && <span>+ {inr(t.discount)} discount</span>}</div>
        </div>
        {t.fine > 0 && <p className="note" style={{ margin: 0 }}>Includes a late fee of {inr(t.fine)}.</p>}
        {pending.length > 0 && (
          <p className="note info" style={{ margin: 0 }}>
            <Clock size={15} aria-hidden style={{ verticalAlign: -2 }} /> {pending.length === 1 ? 'One payment' : `${pending.length} payments`} of {inr(pending.reduce((s, c) => s + c.amount, 0))} waiting for the school to confirm. The balance updates once confirmed.
          </p>
        )}
      </section>

      {ledger.upi ? <PayByUpi ledger={ledger} studentId={studentId} onReported={() => setAttempt((n) => n + 1)} />
        : t.dueNow > 0 && <p className="note info" style={{ margin: 0 }}>Please pay at the school office. You’ll get a receipt here for every payment.</p>}

      <ClaimsList claims={ledger.claims} />

      <section className="card layout" style={{ gap: 10 }}>
        <h3 style={{ margin: 0 }}>Fees and due dates</h3>
        {ledger.lines.map((l) => <FeeLine key={l.studentFeeId} line={l} />)}
      </section>

      <ReceiptList receipts={ledger.receipts} school={school} />
    </div>
  );
}

function FeeLine({ line }: { line: LedgerLine }) {
  const [open, setOpen] = useState(line.balance > 0 && line.recurrence === 'ONE_TIME');
  const monthly = line.recurrence === 'MONTHLY';
  const paidMonths = line.schedule.filter((i) => i.status === 'PAID').length;
  return (
    <div className="fee-ledger-line">
      <button type="button" className="fee-ledger-head" aria-expanded={open} onClick={() => setOpen(!open)}>
        <span style={{ minWidth: 0 }}>
          <strong>{line.category}</strong>
          <span className="muted small"> · {monthly ? `${inr(line.amount)} a month · ${paidMonths} of ${line.schedule.length} months paid` : `${inr(line.amount)} one-time`}{line.academicYearName ? ` · ${line.academicYearName}` : ''}</span>
          {line.discount > 0 && <span className="muted small"> · {inr(line.discount)} off{line.discountReason ? ` (${line.discountReason})` : ''}</span>}
        </span>
        <span className="fee-ledger-tail">
          {line.balance > 0 ? <span className="amount-due">{inr(line.balance)} due</span> : <span className="amount-ok">Up to date</span>}
          {open ? <ChevronUp size={16} aria-hidden /> : <ChevronDown size={16} aria-hidden />}
        </span>
      </button>
      {open && (
        <>
          {line.fineRule && <p className="muted small" style={{ margin: '4px 0' }}>{line.fineRule}.</p>}
          <ul className="instalments">
            {line.schedule.map((i) => (
              <li key={i.number}>
                <span>{monthly ? i.label : 'Due'}{i.dueDate ? <span className="muted small"> · by {fmt(i.dueDate)}</span> : null}</span>
                <span className="nowrap">{i.status === 'PART' ? `${inr(i.paid)} of ${inr(i.amount)}` : inr(i.amount)}</span>
                <span className={`status-pill ${INST_CLASS[i.status]}`}>{INST_LABEL[i.status]}</span>
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}

/** The school's UPI: a QR with the amount filled in, the UPI ID to copy, a button to open the UPI app, then the form to report the payment. */
function PayByUpi({ ledger, studentId, onReported }: { ledger: FeeLedger; studentId: string; onReported: () => void }) {
  const upi = ledger.upi!;
  const t = ledger.totals;
  const nextAmount = t.nextDue ? t.nextDue.amount - t.nextDue.paid : 0;
  const options = useMemo(() => {
    const o: { key: string; label: string; amount: number }[] = [];
    if (t.dueNow > 0) o.push({ key: 'due', label: 'Due now', amount: t.dueNow });
    if (nextAmount > 0 && t.dueNow === 0) o.push({ key: 'next', label: t.nextDue!.label, amount: nextAmount });
    return o;
  }, [t.dueNow, nextAmount, t.nextDue]);
  const [choice, setChoice] = useState(options[0]?.key ?? 'other');
  const [other, setOther] = useState('');
  const amount = choice === 'other' ? Number(other || 0) : options.find((o) => o.key === choice)?.amount ?? 0;
  const [qr, setQr] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [showPrinted, setShowPrinted] = useState(false);
  const [reporting, setReporting] = useState(false);

  const link = useMemo(() => {
    const p = new URLSearchParams({ pa: upi.upiId, pn: upi.payeeName || ledger.schoolName || 'School', cu: 'INR', tn: `Fees ${ledger.admissionNumber ?? ''} ${ledger.studentName}`.slice(0, 70) });
    if (amount > 0) p.set('am', amount.toFixed(2));
    return `upi://pay?${p.toString().replace(/\+/g, '%20')}`;
  }, [upi, ledger, amount]);

  useEffect(() => {
    QRCode.toDataURL(link, { margin: 1, width: 220, errorCorrectionLevel: 'M' }).then(setQr).catch(() => setQr(null));
  }, [link]);

  const tooMuch = amount > t.maxPayable;
  async function copy() {
    try { await navigator.clipboard.writeText(upi.upiId); setCopied(true); setTimeout(() => setCopied(false), 2000); } catch { /* ignore */ }
  }

  return (
    <section className="card layout pay-upi" style={{ gap: 12 }}>
      <h3 style={{ margin: 0 }}>Pay by UPI</h3>
      <div className="chips" role="radiogroup" aria-label="Amount">
        {options.map((o) => (
          <button key={o.key} type="button" role="radio" aria-checked={choice === o.key} className={`chip ${choice === o.key ? 'on' : ''}`} onClick={() => setChoice(o.key)}>
            {o.label} · {inr(o.amount)}
          </button>
        ))}
        <button type="button" role="radio" aria-checked={choice === 'other'} className={`chip ${choice === 'other' ? 'on' : ''}`} onClick={() => setChoice('other')}>Other amount</button>
      </div>
      {choice === 'other' && (
        <label className="field">Amount (₹)
          <input type="number" min={1} max={t.maxPayable} inputMode="decimal" value={other} onChange={(e) => setOther(e.target.value)} placeholder={`Up to ${inr(t.maxPayable)}`} />
          {tooMuch && <span className="error-text small">That is more than is left for the session ({inr(t.maxPayable)}).</span>}
        </label>
      )}
      <div className="pay-upi-body">
        <div className="pay-qr">
          {showPrinted && upi.hasQr ? <PrivateImage path={ledgerApi.childQrPath(studentId)} alt="The school's UPI QR code" className="qr-img" />
            : qr ? <img src={qr} alt={`UPI QR code to pay ${amount > 0 ? inr(amount) : ''} to ${upi.payeeName || upi.upiId}`} className="qr-img" />
            : <span className="muted small">QR unavailable</span>}
          {upi.hasQr && (
            <button type="button" className="link-button small" onClick={() => setShowPrinted(!showPrinted)}>{showPrinted ? 'QR with the amount filled in' : "The school's printed QR"}</button>
          )}
        </div>
        <div className="layout" style={{ gap: 8, alignContent: 'start' }}>
          <p style={{ margin: 0 }}>Scan with any UPI app (Google Pay, PhonePe, Paytm, BHIM){amount > 0 && !showPrinted ? <> — <strong>{inr(amount)}</strong> is filled in</> : ''}.</p>
          <div className="upi-id-row">
            <span className="muted small">UPI ID</span>
            <code>{upi.upiId}</code>
            <button type="button" className="icon-button" onClick={copy} aria-label="Copy UPI ID">{copied ? <Check size={16} /> : <Copy size={16} />}</button>
          </div>
          {upi.payeeName && <span className="muted small">Paying: {upi.payeeName}</span>}
          <a className={`primary button-link upi-open ${amount <= 0 || tooMuch ? 'disabled' : ''}`} href={amount > 0 && !tooMuch ? link : undefined} aria-disabled={amount <= 0 || tooMuch}>
            <Smartphone size={16} aria-hidden /> Open UPI app
          </a>
          {upi.note && <p className="muted small" style={{ margin: 0 }}>{upi.note}</p>}
        </div>
      </div>
      <div className="pay-step2">
        <strong>Paid? Tell the school</strong>
        <p className="muted small" style={{ margin: 0 }}>After paying, enter the transaction number (UTR) from your UPI app. The school checks it against the bank and your receipt appears here.</p>
        {!reporting ? <button type="button" className="secondary" onClick={() => setReporting(true)}>I’ve paid: enter transaction number</button>
          : <ReportForm studentId={studentId} defaultAmount={amount > 0 && !tooMuch ? amount : undefined} max={t.maxPayable}
              onCancel={() => setReporting(false)} onDone={() => { setReporting(false); onReported(); }} />}
      </div>
    </section>
  );
}

function ReportForm({ studentId, defaultAmount, max, onCancel, onDone }: { studentId: string; defaultAmount?: number; max: number; onCancel: () => void; onDone: () => void }) {
  const [amount, setAmount] = useState(defaultAmount ? String(defaultAmount) : '');
  const [ref, setRef] = useState('');
  const [paidOn, setPaidOn] = useState(today());
  const [note, setNote] = useState('');
  const [proof, setProof] = useState<FileUpload | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const clean = ref.replace(/[\s-]/g, '').toUpperCase();
  const refOk = /^[A-Z0-9]{6,30}$/.test(clean);
  const value = Number(amount || 0);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await ledgerApi.report(studentId, { amount: value, transactionRef: clean, paidOn, note: note || undefined, proof });
      onDone();
    } catch (err: any) {
      setError(err.message || 'Could not send');
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="layout report-form" style={{ gap: 10 }} onSubmit={submit}>
      <div className="form-row-2">
        <label className="field">Amount paid (₹)<input required type="number" min={1} max={max} step="0.01" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} /></label>
        <label className="field">Paid on<input required type="date" value={paidOn} max={today()} onChange={(e) => setPaidOn(e.target.value)} /></label>
      </div>
      <label className="field">UPI transaction number (UTR)
        <input required value={ref} onChange={(e) => setRef(e.target.value)} placeholder="12 digits, e.g. 412356789012" inputMode="text" autoComplete="off" />
        <span className="help">In your UPI app, open the payment: it is called UTR, UPI Ref No. or Transaction ID.</span>
        {ref && !refOk && <span className="error-text small">6 to 30 letters or digits.</span>}
      </label>
      <label className="field">Note (optional)<input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="e.g. paid from my wife's account" /></label>
      <div>
        {proof ? <span className="chip on">{proof.name} <button type="button" className="link-button" onClick={() => setProof(null)}>Remove</button></span> : (
          <label className="secondary small file-label">Add a screenshot (optional)
            <input type="file" accept="image/png,image/jpeg,application/pdf" hidden onChange={(e) => {
              const f = e.target.files?.[0];
              e.target.value = '';
              if (f) readAttachment(f).then(setProof).catch((err) => setError(err.message));
            }} />
          </label>
        )}
      </div>
      {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      <div className="actions" style={{ justifyContent: 'flex-end', gap: 8 }}>
        <button type="button" className="secondary" onClick={onCancel}>Cancel</button>
        <button type="submit" className="primary" disabled={busy || !refOk || value <= 0 || value > max}>{busy ? 'Sending…' : 'Send to the school'}</button>
      </div>
    </form>
  );
}

function ClaimsList({ claims }: { claims: UpiClaim[] }) {
  const recent = claims.slice(0, 6);
  if (recent.length === 0) return null;
  return (
    <section className="card layout" style={{ gap: 8 }}>
      <h3 style={{ margin: 0 }}>UPI payments you reported</h3>
      <ul className="claim-list">
        {recent.map((c) => (
          <li key={c.claimId}>
            {c.status === 'SUBMITTED' ? <Clock size={18} aria-hidden className="claim-icon wait" /> : c.status === 'VERIFIED' ? <CheckCircle2 size={18} aria-hidden className="claim-icon ok" /> : <XCircle size={18} aria-hidden className="claim-icon bad" />}
            <span style={{ minWidth: 0 }}>
              <strong>{inr(c.amount)}</strong> <span className="muted small">· {fmt(c.paidOn)} · {c.transactionRef}</span><br />
              <span className="small">{c.status === 'SUBMITTED' ? 'Waiting for the school to confirm' : c.status === 'VERIFIED' ? `Confirmed · receipt ${c.receiptNumber ?? ''}` : `Not confirmed: ${c.reviewNote ?? ''}`}</span>
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}

export function ReceiptList({ receipts, school, onReverse }: { receipts: ReceiptView[]; school: { name?: string | null; logo?: string | null }; onReverse?: (r: ReceiptView) => void }) {
  const [msg, setMsg] = useState('');
  if (receipts.length === 0) return <section className="card"><h3 style={{ marginTop: 0 }}>Receipts</h3><p className="muted" style={{ margin: 0 }}>No payments yet.</p></section>;
  return (
    <section className="card layout" style={{ gap: 8 }}>
      <h3 style={{ margin: 0 }}>Receipts</h3>
      {msg && <p className="muted small" role="status" style={{ margin: 0 }}>{msg}</p>}
      <ul className="receipt-list">
        {receipts.map((r) => (
          <li key={r.receiptId} className={r.status === 'REVERSED' ? 'reversed' : ''}>
            <span style={{ minWidth: 0 }}>
              <strong>{inr(r.total)}</strong> <span className="muted small">· {fmt(r.date)} · {modeLabel(r.paymentMode)}</span>
              {r.status === 'REVERSED' && <span className="status-pill due" style={{ marginLeft: 6 }}>{r.refundMode ? 'Refunded' : 'Cancelled'}</span>}
              <br />
              <span className="muted small">{r.receiptNumber} · {r.lines.map((l) => l.period ? `${l.category} ${l.period}` : l.category).join(', ')}</span>
              {r.status === 'REVERSED' && r.reversalReason && <><br /><span className="small">{r.reversalReason}</span></>}
            </span>
            <span className="receipt-actions">
              <button type="button" className="icon-button" aria-label={`Preview receipt ${r.receiptNumber}`} title="Preview" onClick={() => previewReceipt(r, school)}><Eye size={16} /></button>
              <button type="button" className="icon-button" aria-label={`Share receipt ${r.receiptNumber}`} title="Share" onClick={() => shareReceipt(r, school).then((how) => how === 'downloaded' && setMsg('Sharing isn’t available here, so the receipt was downloaded.'))}><Share2 size={16} /></button>
              <button type="button" className="icon-button" aria-label={`Download receipt ${r.receiptNumber}`} title="Download" onClick={() => downloadReceipt(r, school)}><Download size={16} /></button>
              {onReverse && r.status === 'ACTIVE' && <button type="button" className="link-button small" onClick={() => onReverse(r)}>Cancel / refund</button>}
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}
