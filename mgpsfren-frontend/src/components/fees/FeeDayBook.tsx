import { useEffect, useState } from 'react';
import { ChevronLeft, ChevronRight, Eye, Printer } from 'lucide-react';
import { ledgerApi, type DayBook } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { inr } from '../ui/charts';
import { modeLabel, previewReceipt } from './receipts';

const iso = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
const shift = (day: string, n: number) => { const d = new Date(`${day}T00:00:00`); d.setDate(d.getDate() + n); return iso(d); };
const time = (s: string) => new Date(s).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });

/** One day's collections by mode, refunds, and the cash count at closing. */
export default function FeeDayBook({ schoolId, schoolName }: { schoolId: string; schoolName?: string }) {
  const [day, setDay] = useState(iso(new Date()));
  const [book, setBook] = useState<DayBook | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [cash, setCash] = useState('');
  const [upiOk, setUpiOk] = useState(false);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [saveError, setSaveError] = useState('');

  useEffect(() => {
    setBook(null);
    setError('');
    ledgerApi.dayBook(schoolId, day).then((b) => {
      setBook(b);
      setCash(b.closing ? String(b.closing.cashCounted) : '');
      setUpiOk(b.closing?.upiMatched ?? false);
      setNote(b.closing?.note ?? '');
    }).catch((e) => setError(e.message || 'Could not load the day book'));
  }, [schoolId, day, attempt]);

  const counted = cash === '' ? null : Number(cash);
  const diff = book && counted != null ? counted - book.cashExpected : 0;

  async function close(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setSaveError('');
    try {
      setBook(await ledgerApi.closeDay({ schoolId, date: day, cashCounted: counted ?? 0, upiMatched: upiOk, note: note || undefined }));
    } catch (err: any) {
      setSaveError(err.message || 'Could not close the day');
    } finally {
      setBusy(false);
    }
  }

  const school = { name: schoolName };
  return (
    <div className="layout daybook" style={{ gap: 12 }}>
      <div className="diary-toolbar">
        <div className="month-nav" style={{ margin: 0 }}>
          <button type="button" className="icon-button" aria-label="Previous day" onClick={() => setDay((d) => shift(d, -1))}><ChevronLeft size={18} /></button>
          <input type="date" value={day} max={iso(new Date())} onChange={(e) => e.target.value && setDay(e.target.value)} aria-label="Day" />
          <button type="button" className="icon-button" aria-label="Next day" disabled={day >= iso(new Date())} onClick={() => setDay((d) => shift(d, 1))}><ChevronRight size={18} /></button>
        </div>
        <button type="button" className="secondary small hide-narrow" onClick={() => window.print()}><Printer size={14} aria-hidden /> Print</button>
      </div>
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : !book ? <SkeletonRows rows={5} height={30} label="Loading the day book" /> : (
        <>
          <div className="summary-strip">
            <div className="ok"><span>Received</span><strong>{inr(book.received)}</strong><span>{book.byMode.reduce((n, m) => n + m.count, 0)} receipts</span></div>
            <div><span>Cash in hand</span><strong>{inr(book.cashExpected)}</strong></div>
            <div><span>UPI</span><strong>{inr(book.upiExpected)}</strong></div>
            {book.otherExpected > 0 && <div><span>Bank / cheque / card</span><strong>{inr(book.otherExpected)}</strong></div>}
            {book.refunded > 0 && <div className="due"><span>Refunded</span><strong>{inr(book.refunded)}</strong></div>}
          </div>
          {book.claimsPending > 0 && <p className="note info" style={{ margin: 0 }}>{book.claimsPending} UPI payment{book.claimsPending === 1 ? '' : 's'} from parents still to check under <strong>UPI payments</strong>.</p>}

          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Time</th><th>Receipt</th><th>Student</th><th>Mode</th><th className="num">Amount</th><th></th></tr></thead>
              <tbody>
                {book.receipts.length === 0 && <tr><td colSpan={6} className="muted" style={{ textAlign: 'center' }}>No receipts on this day.</td></tr>}
                {book.receipts.map((r) => (
                  <tr key={r.receiptId} className={r.status === 'REVERSED' ? 'row-reversed' : ''}>
                    <td className="nowrap">{time(r.date)}</td>
                    <td className="nowrap"><div>{r.receiptNumber}{r.status === 'REVERSED' && <div className="fee-line-sub">{r.refundMode ? 'Refunded' : 'Cancelled'}</div>}</div></td>
                    <td><div>{r.studentName}<div className="fee-line-sub">{r.className}</div></div></td>
                    <td><div>{modeLabel(r.paymentMode)}{r.transactionId && <div className="fee-line-sub">{r.transactionId}</div>}{r.source === 'PARENT_UPI' && <div className="fee-line-sub">Reported by parent</div>}</div></td>
                    <td className="num">{inr(r.total)}</td>
                    <td><button type="button" className="icon-button" aria-label={`Preview ${r.receiptNumber}`} onClick={() => previewReceipt(r, school)}><Eye size={15} /></button></td>
                  </tr>
                ))}
              </tbody>
              {book.byMode.length > 0 && (
                <tfoot>
                  {book.byMode.map((m) => <tr key={m.mode}><td colSpan={4}>{modeLabel(m.mode)} · {m.count} receipt{m.count === 1 ? '' : 's'}</td><td className="num"><strong>{inr(m.total)}</strong></td><td /></tr>)}
                </tfoot>
              )}
            </table>
          </div>

          {book.reversed.length > 0 && (
            <section className="card layout" style={{ gap: 6 }}>
              <h3 style={{ margin: 0 }}>Cancelled or refunded on this day</h3>
              {book.reversed.map((r) => (
                <p key={r.receiptId} style={{ margin: 0 }}>{r.receiptNumber} · {r.studentName} · {inr(r.total)} · {r.refundMode ? `refunded by ${modeLabel(r.refundMode)}` : 'cancelled'}: <span className="muted">{r.reversalReason}</span></p>
              ))}
            </section>
          )}

          <form className="card layout" style={{ gap: 10 }} onSubmit={close}>
            <h3 style={{ margin: 0 }}>Close the day</h3>
            {book.closing && (
              <p className={`note ${book.closing.difference === 0 ? 'info' : ''}`} style={{ margin: 0 }}>
                Closed by {book.closing.closedByName} at {time(book.closing.closedAt)}: cash counted {inr(book.closing.cashCounted)}
                {book.closing.difference === 0 ? ', matches.' : `, ${inr(Math.abs(book.closing.difference))} ${book.closing.difference > 0 ? 'over' : 'short'}.`}
                {book.closing.upiMatched ? ' UPI matched with the bank.' : ' UPI not yet matched.'}
                {book.closing.note ? ` Note: ${book.closing.note}` : ''}
              </p>
            )}
            <div className="form-row-2">
              <label className="field">Cash counted (₹)
                <input type="number" min={0} step="0.01" inputMode="decimal" required value={cash} onChange={(e) => setCash(e.target.value)} placeholder={String(book.cashExpected)} />
                {counted != null && <span className={diff === 0 ? 'help' : 'error-text small'}>{diff === 0 ? 'Matches the receipts.' : `${inr(Math.abs(diff))} ${diff > 0 ? 'over' : 'short'}: add a note.`}</span>}
              </label>
              <label className="field">Note{diff !== 0 && counted != null ? ' (required)' : ' (optional)'}
                <input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} required={diff !== 0 && counted != null} />
              </label>
            </div>
            <label className="switch-row"><input type="checkbox" checked={upiOk} onChange={(e) => setUpiOk(e.target.checked)} />
              <span>UPI receipts ({inr(book.upiExpected)}) match the bank statement for this day</span></label>
            {saveError && <p className="error" style={{ margin: 0 }}>{saveError}</p>}
            <div className="actions" style={{ justifyContent: 'flex-end' }}>
              <button type="submit" className="primary" disabled={busy || cash === ''}>{busy ? 'Saving…' : book.closing ? 'Update closing' : 'Close the day'}</button>
            </div>
          </form>
        </>
      )}
    </div>
  );
}
