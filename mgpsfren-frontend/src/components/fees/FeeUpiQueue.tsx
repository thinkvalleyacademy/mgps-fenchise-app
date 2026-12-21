import { useEffect, useState } from 'react';
import { CheckCircle2, XCircle, Paperclip } from 'lucide-react';
import { ledgerApi, openPrivateFile, type UpiClaim } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { inr } from '../ui/charts';
import Dialog from '../ui/Dialog';

const fmt = (iso?: string | null) => (iso ? new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '');

/**
 * Parents' UPI payments to check. Find each in the bank statement or UPI app by its reference,
 * then confirm (a receipt is issued and the parent told) or send it back with a reason.
 */
export default function FeeUpiQueue({ schoolId, onChanged }: { schoolId: string; onChanged?: () => void }) {
  const [view, setView] = useState<'pending' | 'done'>('pending');
  const [list, setList] = useState<UpiClaim[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [acting, setActing] = useState<{ claim: UpiClaim; kind: 'verify' | 'reject' } | null>(null);
  const [done, setDone] = useState('');

  useEffect(() => {
    setList(null);
    setError('');
    ledgerApi.claims(schoolId, view).then(setList).catch((e) => setError(e.message || 'Could not load'));
  }, [schoolId, view, attempt]);

  return (
    <div className="layout" style={{ gap: 12 }}>
      <div className="chips" role="radiogroup" aria-label="Show">
        <button type="button" role="radio" aria-checked={view === 'pending'} className={`chip ${view === 'pending' ? 'on' : ''}`} onClick={() => setView('pending')}>To check</button>
        <button type="button" role="radio" aria-checked={view === 'done'} className={`chip ${view === 'done' ? 'on' : ''}`} onClick={() => setView('done')}>Checked</button>
      </div>
      {view === 'pending' && <p className="muted small" style={{ margin: 0 }}>Look up each reference in the school’s bank statement or UPI business app. Confirm only when the money has arrived.</p>}
      {done && <p className="success" role="status" style={{ margin: 0 }}>{done}</p>}
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : list === null ? <SkeletonRows rows={4} height={40} label="Loading UPI payments" />
        : list.length === 0 ? <div className="empty-state"><strong>{view === 'pending' ? 'Nothing to check' : 'Nothing checked yet'}</strong>{view === 'pending' ? 'When a parent reports a UPI payment it appears here.' : ''}</div>
        : (
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Child</th><th>Reported by</th><th className="num">Amount</th><th>UPI reference</th><th>Paid on</th><th>{view === 'pending' ? '' : 'Result'}</th></tr></thead>
              <tbody>
                {list.map((c) => (
                  <tr key={c.claimId}>
                    <td><strong>{c.studentName}</strong><div className="fee-line-sub">{c.className}{c.balanceDue != null ? ` · ${inr(c.balanceDue)} due` : ''}</div></td>
                    <td><div>{c.parentName}{c.note && <div className="fee-line-sub">{c.note}</div>}</div></td>
                    <td className="num"><strong>{inr(c.amount)}</strong></td>
                    <td><div><code>{c.transactionRef}</code>{c.hasProof && <div><button type="button" className="link-button small" onClick={() => openPrivateFile(ledgerApi.proofPath(c.claimId)).catch((e) => setError(e.message))}><Paperclip size={13} aria-hidden /> Screenshot</button></div>}</div></td>
                    <td className="nowrap">{fmt(c.paidOn)}</td>
                    <td>
                      {c.status === 'SUBMITTED' ? (
                        <span className="row-actions">
                          <button type="button" className="primary small" onClick={() => setActing({ claim: c, kind: 'verify' })}><CheckCircle2 size={14} aria-hidden /> Confirm</button>
                          <button type="button" className="secondary small" onClick={() => setActing({ claim: c, kind: 'reject' })}><XCircle size={14} aria-hidden /> Not found</button>
                        </span>
                      ) : c.status === 'VERIFIED' ? <div><span className="status-pill paid">Confirmed</span><div className="fee-line-sub">{c.receiptNumber}{c.reviewNote ? ` · ${c.reviewNote}` : ''}</div></div>
                        : <div><span className="status-pill due">Sent back</span><div className="fee-line-sub">{c.reviewNote}</div></div>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      {acting && (
        <ReviewDialog claim={acting.claim} kind={acting.kind} onClose={() => setActing(null)} onDone={(c) => {
          setActing(null);
          setDone(c.status === 'VERIFIED' ? `Confirmed ${inr(c.amount)} for ${c.studentName}. Receipt ${c.receiptNumber} issued and the parent told.` : `Sent back to ${c.parentName} with your reason.`);
          setAttempt((n) => n + 1);
          onChanged?.();
        }} />
      )}
    </div>
  );
}

function ReviewDialog({ claim, kind, onClose, onDone }: { claim: UpiClaim; kind: 'verify' | 'reject'; onClose: () => void; onDone: (c: UpiClaim) => void }) {
  const [amount, setAmount] = useState(String(claim.amount));
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const value = Number(amount || 0);
  async function go() {
    setBusy(true);
    setError('');
    try {
      onDone(kind === 'verify' ? await ledgerApi.verify(claim.claimId, value, note || undefined) : await ledgerApi.reject(claim.claimId, note));
    } catch (e: any) {
      setError(e.message || 'Could not save');
      setBusy(false);
    }
  }
  const verify = kind === 'verify';
  return (
    <Dialog size="sm" title={verify ? 'Confirm UPI payment' : 'Payment not found'} subtitle={`${claim.studentName} · ${claim.transactionRef}`} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className={verify ? 'primary' : 'danger-button'} disabled={busy || (verify ? value <= 0 : note.trim().length < 5)} onClick={go}>
          {busy ? 'Saving…' : verify ? `Confirm ${inr(value)} and issue receipt` : 'Send back to parent'}
        </button>
      </>}>
      {verify ? (
        <>
          <p style={{ marginTop: 0 }}>Reported: <strong>{inr(claim.amount)}</strong> on {fmt(claim.paidOn)} by {claim.parentName}.</p>
          <label className="field">Amount that arrived in the bank (₹)
            <input type="number" min={1} step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} />
            {value !== claim.amount && value > 0 && <span className="help">Different from what the parent reported: they’ll see the amount you confirm.</span>}
          </label>
          <label className="field">Note (optional)<input value={note} maxLength={300} onChange={(e) => setNote(e.target.value)} /></label>
          <p className="muted small" style={{ margin: 0 }}>The amount settles what’s due first, oldest first. A numbered receipt is issued and the parent can download it.</p>
        </>
      ) : (
        <label className="field">Why (the parent sees this)
          <textarea rows={3} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="e.g. No payment with this reference reached the school account by 21 Dec." />
        </label>
      )}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
