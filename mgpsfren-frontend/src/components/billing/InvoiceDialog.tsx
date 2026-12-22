import { useEffect, useState } from 'react';
import { Printer } from 'lucide-react';
import { billingApi } from '../../api';
import type { InvoiceDetail } from '../../types';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { CYCLE, INV_STATUS, METHODS, day, period, rupees, todayIso } from './shared';

/** One invoice: printable, with its payments; finance can record a payment or cancel it. */
export default function InvoiceDialog({ invoiceId, canManage, onClose, onChanged }: {
  invoiceId: string;
  canManage: boolean;
  onClose: () => void;
  onChanged?: () => void;
}) {
  const [inv, setInv] = useState<InvoiceDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [mode, setMode] = useState<'view' | 'pay' | 'void'>('view');

  useEffect(() => {
    let live = true;
    billingApi.invoice(invoiceId).then((d) => { if (live) setInv(d); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load the invoice'); });
    return () => { live = false; };
  }, [invoiceId]);

  function print() {
    document.body.classList.add('print-invoice');
    const done = () => { document.body.classList.remove('print-invoice'); window.removeEventListener('afterprint', done); };
    window.addEventListener('afterprint', done);
    window.print();
  }

  const open = inv && ['DUE', 'PARTIAL', 'OVERDUE'].includes(inv.displayStatus);
  const st = inv ? INV_STATUS[inv.displayStatus] : null;

  return (
    <Dialog title={inv ? `Invoice ${inv.number}` : 'Invoice'} subtitle={inv ? inv.schoolName : undefined} size="lg" onClose={onClose}
      footer={inv && mode === 'view' ? <>
        {canManage && open && inv.paid === 0 && <button type="button" className="secondary" onClick={() => setMode('void')}>Cancel invoice</button>}
        <button type="button" className="secondary" onClick={print}><Printer size={16} aria-hidden /> Print / PDF</button>
        {canManage && open && <button type="button" className="primary" onClick={() => setMode('pay')}>Record payment</button>}
      </> : undefined}>
      {error ? <ErrorState message={error} /> : !inv ? <SkeletonRows rows={6} label="Loading invoice" /> : (
        <>
          {mode === 'pay' && <PaymentForm inv={inv} onCancel={() => setMode('view')} onSaved={(d) => { setInv(d); setMode('view'); onChanged?.(); }} />}
          {mode === 'void' && <VoidForm inv={inv} onCancel={() => setMode('view')} onSaved={(d) => { setInv(d); setMode('view'); onChanged?.(); }} />}

          <div className="invoice-sheet">
            <div className="inv-head">
              <div>
                <strong className="inv-seller">{inv.seller.name}</strong>
                {inv.seller.address && <div className="muted small">{inv.seller.address}</div>}
                {inv.seller.gstin && <div className="muted small">GSTIN {inv.seller.gstin}</div>}
              </div>
              <div className="inv-meta">
                <div className="inv-title">Tax invoice</div>
                <div><span className="muted">No.</span> {inv.number}</div>
                <div><span className="muted">Date</span> {day(inv.issuedOn)}</div>
                <div><span className="muted">Due</span> {day(inv.dueOn)}</div>
                {st && <span className={`status-pill ${st.pill}`}>{st.label}{inv.displayStatus === 'OVERDUE' ? ` · ${inv.daysOverdue} days` : ''}</span>}
              </div>
            </div>

            <div className="inv-to">
              <div className="muted small">Billed to</div>
              <strong>{inv.schoolName}</strong>
              {inv.schoolAddress && <div className="small">{inv.schoolAddress}</div>}
              <div className="small">{inv.schoolGstin ? `GSTIN ${inv.schoolGstin}` : 'Unregistered (no GSTIN)'}</div>
            </div>

            <div className="table-wrap">
              <table className="module-table inv-lines">
                <thead><tr><th>Description</th><th>Period</th><th className="num">Amount</th></tr></thead>
                <tbody>
                  <tr>
                    <td>Franchise &amp; software subscription — {inv.planName} plan ({CYCLE[inv.cycle]?.label ?? inv.cycle}){inv.seller.sac ? <div className="muted small">SAC {inv.seller.sac}</div> : null}</td>
                    <td>{period(inv.periodStart, inv.periodEnd)}</td>
                    <td className="num">{rupees(inv.taxable)}</td>
                  </tr>
                </tbody>
              </table>
            </div>

            <dl className="inv-totals">
              <div><dt>Taxable value</dt><dd>{rupees(inv.taxable)}</dd></div>
              {inv.igst > 0 ? <div><dt>IGST {inv.gstRate}%</dt><dd>{rupees(inv.igst)}</dd></div> : <>
                <div><dt>CGST {Number(inv.gstRate) / 2}%</dt><dd>{rupees(inv.cgst)}</dd></div>
                <div><dt>SGST {Number(inv.gstRate) / 2}%</dt><dd>{rupees(inv.sgst)}</dd></div>
              </>}
              <div className="inv-grand"><dt>Total</dt><dd>{rupees(inv.total)}</dd></div>
              {inv.paid > 0 && <div><dt>Received</dt><dd>− {rupees(inv.paid)}</dd></div>}
              {inv.displayStatus !== 'VOID' && <div className="inv-grand"><dt>Balance due</dt><dd>{rupees(inv.outstanding)}</dd></div>}
            </dl>

            {inv.displayStatus === 'VOID' && <p className="error-inline">Cancelled: {inv.voidReason}</p>}

            {inv.payments.length > 0 && (
              <>
                <h4 className="inv-sub">Payments received</h4>
                <div className="table-wrap">
                  <table className="module-table">
                    <thead><tr><th>Date</th><th>How</th><th>Transaction no.</th><th className="num">Amount</th><th>Recorded by</th></tr></thead>
                    <tbody>
                      {inv.payments.map((p) => (
                        <tr key={p.id}><td>{day(p.paidOn)}</td><td>{p.methodLabel}</td><td><code>{p.reference ?? '—'}</code></td><td className="num">{rupees(p.amount)}</td><td>{p.recordedBy ?? '—'}</td></tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </>
            )}
            <p className="muted small inv-foot">Pay by UPI or bank transfer and share the transaction / UTR number with head office. Amounts are in Indian rupees.</p>
          </div>
        </>
      )}
    </Dialog>
  );
}

function PaymentForm({ inv, onCancel, onSaved }: { inv: InvoiceDetail; onCancel: () => void; onSaved: (d: InvoiceDetail) => void }) {
  const [amount, setAmount] = useState(String(inv.outstanding));
  const [paidOn, setPaidOn] = useState(todayIso());
  const [method, setMethod] = useState('UPI');
  const [reference, setReference] = useState('');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const needRef = method !== 'CASH';

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setErr(null);
    const a = Number(amount);
    if (!(a > 0)) { setErr('Enter the amount received'); return; }
    if (a > inv.outstanding) { setErr(`That is more than the ${rupees(inv.outstanding)} still due`); return; }
    if (needRef && reference.trim().length < 6) { setErr(method === 'CHEQUE' ? 'Enter the cheque number' : 'Enter the transaction / UTR number'); return; }
    setBusy(true);
    try {
      onSaved(await billingApi.recordPayment(inv.id, { amount: a, paidOn, method, reference: reference.trim() || undefined, note: note.trim() || undefined }));
    } catch (e2) {
      setErr(e2 instanceof Error ? e2.message : 'Could not record the payment');
      setBusy(false);
    }
  }

  return (
    <form className="inv-action" onSubmit={save}>
      <h4>Record a payment received</h4>
      <div className="form-grid">
        <label>Amount (₹)
          <input type="number" inputMode="decimal" step="0.01" min="0.01" max={inv.outstanding} value={amount} onChange={(e) => setAmount(e.target.value)} />
          <small className="hint">Balance due {rupees(inv.outstanding)}</small>
        </label>
        <label>Received on
          <input type="date" value={paidOn} max={todayIso()} onChange={(e) => setPaidOn(e.target.value)} />
        </label>
        <label>How
          <select value={method} onChange={(e) => setMethod(e.target.value)}>
            {METHODS.map((m) => <option key={m.value} value={m.value}>{m.label}</option>)}
          </select>
        </label>
        <label>{method === 'CHEQUE' ? 'Cheque number' : method === 'CASH' ? 'Receipt number (optional)' : 'Transaction / UTR number'}
          <input value={reference} onChange={(e) => setReference(e.target.value)} autoComplete="off" placeholder={method === 'UPI' ? 'e.g. 412345678901' : ''} />
        </label>
        <label className="full">Note (optional)
          <input value={note} maxLength={300} onChange={(e) => setNote(e.target.value)} />
        </label>
      </div>
      {err && <p className="error" role="alert">{err}</p>}
      <div className="inv-action-buttons">
        <button type="button" className="secondary" onClick={onCancel}>Back</button>
        <button type="submit" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save payment'}</button>
      </div>
    </form>
  );
}

function VoidForm({ inv, onCancel, onSaved }: { inv: InvoiceDetail; onCancel: () => void; onSaved: (d: InvoiceDetail) => void }) {
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (reason.trim().length < 5) { setErr('Say why the invoice is being cancelled'); return; }
    setBusy(true);
    try { onSaved(await billingApi.voidInvoice(inv.id, reason.trim())); }
    catch (e2) { setErr(e2 instanceof Error ? e2.message : 'Could not cancel the invoice'); setBusy(false); }
  }
  return (
    <form className="inv-action" onSubmit={save}>
      <h4>Cancel invoice {inv.number}?</h4>
      <p className="muted small">The number stays used. If this was the latest invoice, the period can be invoiced again.</p>
      <label>Reason
        <input value={reason} maxLength={300} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Wrong plan; reissued" />
      </label>
      {err && <p className="error" role="alert">{err}</p>}
      <div className="inv-action-buttons">
        <button type="button" className="secondary" onClick={onCancel}>Back</button>
        <button type="submit" className="danger-button" disabled={busy}>{busy ? 'Cancelling…' : 'Cancel invoice'}</button>
      </div>
    </form>
  );
}
