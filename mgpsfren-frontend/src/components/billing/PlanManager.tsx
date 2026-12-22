import { useEffect, useState } from 'react';
import { Check, Plus } from 'lucide-react';
import { createSubscriptionPlan, fetchPlanOptions, fetchSubscriptionPlans, updateSubscriptionPlan } from '../../api';
import type { BillingCycle, PlanOptions, SubscriptionPlan, SubscriptionPlanDraft } from '../../types';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { CYCLE, rupees, rupeesShort } from './shared';

export default function PlanManager({ canEdit, onPlansChanged }: { canEdit: boolean; onPlansChanged?: () => void }) {
  const [plans, setPlans] = useState<SubscriptionPlan[] | null>(null);
  const [options, setOptions] = useState<PlanOptions | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [editing, setEditing] = useState<SubscriptionPlan | 'new' | null>(null);

  useEffect(() => {
    let live = true;
    setError(null);
    Promise.all([fetchSubscriptionPlans(true), fetchPlanOptions()])
      .then(([p, o]) => { if (live) { setPlans(p); setOptions(o); } })
      .catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load plans'); });
    return () => { live = false; };
  }, [attempt]);

  if (error && !plans) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;
  if (!plans) return <SkeletonRows rows={4} label="Loading plans" />;

  return (
    <div className="plan-manager">
      {canEdit && (
        <div className="plan-toolbar">
          <p className="muted small">Prices are per branch, before GST. Invoices use the plan's GST rate.</p>
          <button type="button" className="primary" onClick={() => setEditing('new')}><Plus size={16} aria-hidden /> New plan</button>
        </div>
      )}
      <div className="plan-cards">
        {plans.map((p) => {
          const cyc = CYCLE[(p.billingCycle ?? 'MONTHLY') as BillingCycle];
          const price = Number(p.monthlyPrice ?? 0);
          return (
            <article key={p.planId} className={`plan-card ${p.isActive === false ? 'retired' : ''}`}>
              <div className="plan-card-head">
                <h4>{p.planName}</h4>
                {p.isActive === false ? <span className="status-pill inactive">Retired</span> : <span className="muted small">{p.branchCount ?? 0} {p.branchCount === 1 ? 'branch' : 'branches'}</span>}
              </div>
              <div className="plan-price">
                {price === 0 ? <strong>Free</strong> : <><strong>{rupeesShort(price)}</strong><span className="muted"> / month + {p.gstRate}% GST</span></>}
              </div>
              {price > 0 && <div className="muted small">Billed {cyc.label.toLowerCase()}{cyc.months > 1 ? ` · ${rupees(price * cyc.months)} per ${cyc.per}` : ''}{p.trialDays ? ` · ${p.trialDays}-day free trial` : ''}</div>}
              {p.description && <p className="plan-desc">{p.description}</p>}
              <dl className="plan-limits">
                <div><dt>Children</dt><dd>{p.maxStudents?.toLocaleString('en-IN')}</dd></div>
                <div><dt>Staff</dt><dd>{p.maxStaff?.toLocaleString('en-IN')}</dd></div>
                <div><dt>App users</dt><dd>{p.maxUsers?.toLocaleString('en-IN')}</dd></div>
              </dl>
              {(p.modules ?? []).length > 0 ? (
                <ul className="plan-modules">{p.modules!.map((m) => <li key={m}><Check size={14} aria-hidden /> {m}</li>)}</ul>
              ) : <p className="muted small">No modules listed yet.</p>}
              {canEdit && <button type="button" className="secondary small" onClick={() => setEditing(p)}>Edit plan</button>}
            </article>
          );
        })}
      </div>
      {editing && options && (
        <PlanDialog plan={editing === 'new' ? null : editing} options={options} onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); setAttempt((n) => n + 1); onPlansChanged?.(); }} />
      )}
    </div>
  );
}

function PlanDialog({ plan, options, onClose, onSaved }: { plan: SubscriptionPlan | null; options: PlanOptions; onClose: () => void; onSaved: () => void }) {
  const [f, setF] = useState<SubscriptionPlanDraft>(plan ? {
    planName: plan.planName, description: plan.description ?? '', maxStudents: plan.maxStudents, maxStaff: plan.maxStaff, maxUsers: plan.maxUsers,
    monthlyPrice: plan.monthlyPrice ?? '0', billingCycle: plan.billingCycle ?? 'MONTHLY', trialDays: plan.trialDays ?? 0, gstRate: plan.gstRate ?? '18',
    modules: plan.modules ?? [], isActive: plan.isActive !== false
  } : { planName: '', description: '', maxStudents: 200, maxStaff: 25, maxUsers: 50, monthlyPrice: '', billingCycle: 'MONTHLY', trialDays: 0, gstRate: '18', modules: [...options.modules], isActive: true });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const set = <K extends keyof SubscriptionPlanDraft>(k: K, v: SubscriptionPlanDraft[K]) => setF((c) => ({ ...c, [k]: v }));
  const toggle = (m: string) => set('modules', (f.modules ?? []).includes(m) ? (f.modules ?? []).filter((x) => x !== m) : [...(f.modules ?? []), m]);

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setErr(null);
    if ((f.planName ?? '').trim().length < 2) { setErr('Give the plan a name'); return; }
    if (f.monthlyPrice === '' || Number(f.monthlyPrice) < 0) { setErr('Enter the monthly price (0 for a free plan)'); return; }
    setBusy(true);
    try {
      const body = { ...f, modules: options.modules.filter((m) => (f.modules ?? []).includes(m)) };
      if (plan) await updateSubscriptionPlan(plan.planId, body);
      else await createSubscriptionPlan(body);
      onSaved();
    } catch (e2) {
      setErr(e2 instanceof Error ? e2.message : 'Could not save the plan');
      setBusy(false);
    }
  }

  return (
    <Dialog title={plan ? `Edit ${plan.planName}` : 'New plan'} size="lg" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="submit" form="plan-form" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save plan'}</button></>}>
      <form id="plan-form" onSubmit={save} className="plan-form">
        <div className="form-grid">
          <label>Plan name<input value={f.planName} onChange={(e) => set('planName', e.target.value)} placeholder="e.g. Standard" /></label>
          <label>Price per month (₹, before GST)<input type="number" min={0} step="1" inputMode="numeric" value={f.monthlyPrice ?? ''} onChange={(e) => set('monthlyPrice', e.target.value)} placeholder="4999" /></label>
          <label>Billed
            <select value={f.billingCycle} onChange={(e) => set('billingCycle', e.target.value as BillingCycle)}>
              {options.cycles.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
            </select>
          </label>
          <label>GST %
            <select value={String(Number(f.gstRate ?? 18))} onChange={(e) => set('gstRate', e.target.value)}>
              {['0', '5', '12', '18', '28'].map((r) => <option key={r} value={r}>{r}%</option>)}
            </select>
          </label>
          <label>Free trial (days)<input type="number" min={0} max={90} value={f.trialDays ?? 0} onChange={(e) => set('trialDays', Number(e.target.value))} /></label>
          <label>Most children<input type="number" min={1} value={f.maxStudents ?? ''} onChange={(e) => set('maxStudents', Number(e.target.value))} /></label>
          <label>Most staff<input type="number" min={1} value={f.maxStaff ?? ''} onChange={(e) => set('maxStaff', Number(e.target.value))} /></label>
          <label>Most app users<input type="number" min={1} value={f.maxUsers ?? ''} onChange={(e) => set('maxUsers', Number(e.target.value))} /></label>
          <label className="full">Description<textarea rows={2} value={f.description ?? ''} onChange={(e) => set('description', e.target.value)} /></label>
        </div>
        <fieldset className="acct-fieldset">
          <legend>Included modules</legend>
          <div className="module-picks">
            {options.modules.map((m) => (
              <label key={m} className="check"><input type="checkbox" checked={(f.modules ?? []).includes(m)} onChange={() => toggle(m)} /> {m}</label>
            ))}
          </div>
        </fieldset>
        {plan && (
          <label className="check"><input type="checkbox" checked={f.isActive !== false} onChange={(e) => set('isActive', e.target.checked)} /> Offered to branches (untick to retire the plan)</label>
        )}
        {err && <p className="error" role="alert">{err}</p>}
      </form>
    </Dialog>
  );
}
