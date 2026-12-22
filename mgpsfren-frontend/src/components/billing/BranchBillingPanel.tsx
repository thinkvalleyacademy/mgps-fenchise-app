import { useEffect, useState } from 'react';
import { AlertTriangle } from 'lucide-react';
import { billingApi, fetchSubscriptionPlans } from '../../api';
import type { BranchBilling, SubscriptionPlan } from '../../types';
import { Meter } from '../ui/charts';
import { ErrorState, SkeletonRows } from '../ui/States';
import InvoiceDialog from './InvoiceDialog';
import { CYCLE, INV_STATUS, SUB_STATUS, day, period, rupees, rupeesShort } from './shared';

/** Usage of one limit as a bar: amber from 90%, red over the limit. */
export function UsageBar({ label, used, max }: { label: string; used?: number; max?: number }) {
  if (used == null || !max) return <div className="usage-row"><span>{label}</span><span className="muted small">—</span></div>;
  const pct = (used / max) * 100;
  return (
    <div className="usage-row">
      <div className="usage-label"><span>{label}</span><span className={pct > 100 ? 'error-inline' : 'muted small'}>{used} of {max}{pct > 100 ? ' — over the limit' : ''}</span></div>
      <Meter value={used} max={max} status={pct > 100 ? 'critical' : pct >= 90 ? 'warning' : 'good'} label={`${label}: ${used} of ${max}`} />
    </div>
  );
}

export default function BranchBillingPanel({ schoolId, onChanged }: { schoolId: string; onChanged?: () => void }) {
  const [b, setB] = useState<BranchBilling | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [openInvoice, setOpenInvoice] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    setError(null);
    billingApi.branch(schoolId).then((d) => { if (live) setB(d); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load billing'); });
    return () => { live = false; };
  }, [schoolId, attempt]);

  const reload = () => { setAttempt((n) => n + 1); onChanged?.(); };

  async function issueNow() {
    setBusy(true); setMsg(null);
    try {
      const inv = await billingApi.issueNext(schoolId);
      setMsg(`Invoice ${inv.number} issued.`);
      reload();
      setOpenInvoice(inv.id);
    } catch (e) {
      setMsg(e instanceof Error ? e.message : 'Could not issue the invoice');
    } finally { setBusy(false); }
  }

  if (error && !b) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;
  if (!b) return <SkeletonRows rows={6} label="Loading billing" />;

  const s = b.subscription;
  const st = SUB_STATUS[s.displayStatus];
  const free = !b.plan.monthlyPrice;

  return (
    <div className="branch-billing">
      {b.suggestHold && (
        <div className="callout danger"><AlertTriangle size={16} aria-hidden /> An invoice is over 30 days late. Decide whether to put the branch on hold from School Management.</div>
      )}
      {b.usage.overLimit && (
        <div className="callout warn"><AlertTriangle size={16} aria-hidden /> The branch is over its plan's limits. Move it to a bigger plan or raise the limits.</div>
      )}

      <div className="bb-grid">
        <section className="bb-card">
          <div className="bb-card-head">
            <h4>Subscription</h4>
            <span className={`status-pill ${st.pill}`}>{st.label}</span>
          </div>
          <dl className="bb-facts">
            <div><dt>Plan</dt><dd>{b.plan.planName ?? '—'} {b.plan.monthlyPrice != null && <span className="muted">· {free ? 'free' : `${rupeesShort(b.plan.monthlyPrice)} a month + ${b.plan.gstRate}% GST`}</span>}</dd></div>
            <div><dt>Billed</dt><dd>{s.cycle ? CYCLE[s.cycle].label : '—'}</dd></div>
            {s.displayStatus === 'TRIAL' ? <div><dt>Trial ends</dt><dd>{day(s.trialEndsOn)}</dd></div>
              : <div><dt>Current period</dt><dd>{period(s.currentPeriodStart, s.currentPeriodEnd)}</dd></div>}
            {s.nextInvoiceOn && <div><dt>Next invoice</dt><dd>{day(s.nextInvoiceOn)} · {rupees(s.nextAmount)}</dd></div>}
            {free && s.displayStatus !== 'CANCELLED' && <div><dt>Next invoice</dt><dd className="muted">None — free plan</dd></div>}
            <div><dt>Outstanding</dt><dd className={b.overdue > 0 ? 'error-inline' : ''}>{rupees(b.outstanding)}{b.overdue > 0 ? ` · ${rupees(b.overdue)} overdue (${b.daysOverdue} days)` : ''}</dd></div>
            {s.notes && <div><dt>Notes</dt><dd>{s.notes}</dd></div>}
          </dl>
          {b.canManage && !editing && (
            <div className="bb-actions">
              <button type="button" className="secondary small" onClick={() => setEditing(true)}>Change plan or billing</button>
              {!free && s.displayStatus !== 'CANCELLED' && s.displayStatus !== 'TRIAL' && (
                <button type="button" className="secondary small" disabled={busy} onClick={issueNow}>Invoice next period now</button>
              )}
            </div>
          )}
          {msg && <p className="muted small" role="status">{msg}</p>}
          {editing && <SubscriptionForm b={b} onCancel={() => setEditing(false)} onSaved={(d) => { setB(d); setEditing(false); onChanged?.(); }} />}
        </section>

        <section className="bb-card">
          <div className="bb-card-head"><h4>Usage against the plan</h4></div>
          {b.usage.unavailable ? <p className="muted small">Usage couldn't be read from the branch right now.</p> : <>
            <UsageBar label="Children" used={b.usage.students} max={b.usage.maxStudents} />
            <UsageBar label="Staff" used={b.usage.staff} max={b.usage.maxStaff} />
            <UsageBar label="App users" used={b.usage.users} max={b.usage.maxUsers} />
          </>}
        </section>
      </div>

      <section className="bb-card">
        <div className="bb-card-head"><h4>Invoices</h4></div>
        {(b.invoices ?? []).length === 0 ? <p className="muted small">No invoices yet.{s.nextInvoiceOn ? ` The first is issued on ${day(s.nextInvoiceOn)}.` : ''}</p> : (
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Invoice</th><th>Period</th><th>Due</th><th className="num">Total</th><th className="num">Balance</th><th>Status</th></tr></thead>
              <tbody>
                {b.invoices!.map((i) => (
                  <tr key={i.id} className="clickable" onClick={() => setOpenInvoice(i.id)}>
                    <td><button type="button" className="reg-name" onClick={(e) => { e.stopPropagation(); setOpenInvoice(i.id); }}>{i.number}</button></td>
                    <td>{period(i.periodStart, i.periodEnd)}</td>
                    <td className="nowrap">{day(i.dueOn)}</td>
                    <td className="num">{rupees(i.total)}</td>
                    <td className="num">{i.displayStatus === 'VOID' ? '—' : rupees(i.outstanding)}</td>
                    <td><span className={`status-pill ${INV_STATUS[i.displayStatus].pill}`}>{INV_STATUS[i.displayStatus].label}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="bb-card">
        <div className="bb-card-head"><h4>Payments received</h4></div>
        {(b.payments ?? []).length === 0 ? <p className="muted small">No payments recorded yet.</p> : (
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Date</th><th>Invoice</th><th>How</th><th>Transaction no.</th><th className="num">Amount</th></tr></thead>
              <tbody>
                {b.payments!.map((p) => (
                  <tr key={p.id}><td className="nowrap">{day(p.paidOn)}</td><td>{p.invoiceNumber}</td><td>{p.methodLabel}</td><td><code>{p.reference ?? '—'}</code></td><td className="num">{rupees(p.amount)}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {openInvoice && <InvoiceDialog invoiceId={openInvoice} canManage={Boolean(b.canManage)} onClose={() => setOpenInvoice(null)} onChanged={reload} />}
    </div>
  );
}

function SubscriptionForm({ b, onCancel, onSaved }: { b: BranchBilling; onCancel: () => void; onSaved: (d: BranchBilling) => void }) {
  const [plans, setPlans] = useState<SubscriptionPlan[]>([]);
  const [planId, setPlanId] = useState(b.plan.planId ?? '');
  const [cycle, setCycle] = useState(b.subscription.cycle ?? 'MONTHLY');
  const [status, setStatus] = useState(b.subscription.status ?? 'ACTIVE');
  const [trialEndsOn, setTrialEndsOn] = useState(b.subscription.trialEndsOn ?? '');
  const [notes, setNotes] = useState(b.subscription.notes ?? '');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => { fetchSubscriptionPlans().then(setPlans).catch(() => undefined); }, []);

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setErr(null);
    if (status === 'TRIAL' && !trialEndsOn) { setErr('Choose when the trial ends'); return; }
    setBusy(true);
    try {
      onSaved(await billingApi.changeSubscription(b.schoolId, { planId, cycle, status, trialEndsOn: status === 'TRIAL' ? trialEndsOn : undefined, notes }));
    } catch (e2) {
      setErr(e2 instanceof Error ? e2.message : 'Could not save');
      setBusy(false);
    }
  }

  return (
    <form className="inv-action" onSubmit={save}>
      <div className="form-grid">
        <label>Plan
          <select value={planId} onChange={(e) => setPlanId(e.target.value)}>
            {plans.map((p) => <option key={p.planId} value={p.planId}>{p.planName} — {Number(p.monthlyPrice) ? `${rupeesShort(p.monthlyPrice)} a month` : 'free'}</option>)}
          </select>
        </label>
        <label>Billed
          <select value={cycle} onChange={(e) => setCycle(e.target.value as typeof cycle)}>
            {Object.entries(CYCLE).map(([k, v]) => <option key={k} value={k}>{v.label}</option>)}
          </select>
          <small className="hint">Applies from the next invoice.</small>
        </label>
        <label>Status
          <select value={status} onChange={(e) => setStatus(e.target.value as typeof status)}>
            <option value="ACTIVE">Active</option>
            <option value="TRIAL">Free trial</option>
            <option value="CANCELLED">Cancelled (no more invoices)</option>
          </select>
        </label>
        {status === 'TRIAL' && (
          <label>Trial ends
            <input type="date" value={trialEndsOn} onChange={(e) => setTrialEndsOn(e.target.value)} />
          </label>
        )}
        <label className="full">Notes (optional)
          <input value={notes} maxLength={300} onChange={(e) => setNotes(e.target.value)} placeholder="e.g. Agreed 10% off from April" />
        </label>
      </div>
      {err && <p className="error" role="alert">{err}</p>}
      <div className="inv-action-buttons">
        <button type="button" className="secondary" onClick={onCancel}>Cancel</button>
        <button type="submit" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
      </div>
    </form>
  );
}
