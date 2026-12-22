import { useEffect, useMemo, useState } from 'react';
import { AlarmClock, CalendarClock, IndianRupee, Wallet } from 'lucide-react';
import { billingApi } from '../../api';
import type { BillingOverview, BranchBilling, InvoiceSummary } from '../../types';
import { Kpi } from '../ui/charts';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import BranchBillingPanel from './BranchBillingPanel';
import InvoiceDialog from './InvoiceDialog';
import PlanManager from './PlanManager';
import { CYCLE, INV_STATUS, SUB_STATUS, day, period, rupees, rupeesShort, shortBranch } from './shared';

type Tab = 'branches' | 'invoices' | 'plans';
type BranchFilter = 'ALL' | 'OVERDUE' | 'TRIAL' | 'OVER_LIMIT' | 'CANCELLED';

export default function BillingModule({ canEditPlans, onPlansChanged }: { canEditPlans: boolean; onPlansChanged?: () => void }) {
  const [tab, setTab] = useState<Tab>('branches');
  const [data, setData] = useState<BillingOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [openBranch, setOpenBranch] = useState<BranchBilling | null>(null);
  const [filter, setFilter] = useState<BranchFilter>('ALL');

  useEffect(() => {
    let live = true;
    setError(null);
    billingApi.overview().then((d) => { if (live) setData(d); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load billing'); });
    return () => { live = false; };
  }, [attempt]);

  const k = data?.kpis;
  const counts = useMemo(() => {
    const b = data?.branches ?? [];
    return {
      ALL: b.length,
      OVERDUE: b.filter((x) => x.overdue > 0).length,
      TRIAL: b.filter((x) => x.subscription.displayStatus === 'TRIAL').length,
      OVER_LIMIT: b.filter((x) => x.usage.overLimit).length,
      CANCELLED: b.filter((x) => x.subscription.displayStatus === 'CANCELLED').length
    };
  }, [data]);
  const rows = (data?.branches ?? []).filter((x) => filter === 'ALL' ? true
    : filter === 'OVERDUE' ? x.overdue > 0 : filter === 'TRIAL' ? x.subscription.displayStatus === 'TRIAL'
    : filter === 'OVER_LIMIT' ? Boolean(x.usage.overLimit) : x.subscription.displayStatus === 'CANCELLED');

  if (error && !data) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;

  return (
    <div className="layout billing-module">
      <div className="kpi-row">
        <Kpi label="Monthly recurring" icon={<IndianRupee size={17} />} loading={!k} value={k ? rupeesShort(k.monthlyRecurring) : '—'} sub="Paying branches, before GST" />
        <Kpi label="Outstanding" icon={<Wallet size={17} />} loading={!k} value={k ? rupeesShort(k.outstanding) : '—'}
          sub={k ? (k.overdue > 0 ? <span className="error-inline">{rupeesShort(k.overdue)} overdue · {k.overdueBranches} {k.overdueBranches === 1 ? 'branch' : 'branches'}</span> : 'Nothing overdue') : undefined} />
        <Kpi label="Collected this month" icon={<IndianRupee size={17} />} loading={!k} value={k ? rupeesShort(k.collectedThisMonth) : '—'} sub="Payments recorded" />
        <Kpi label="Coming up" icon={<CalendarClock size={17} />} loading={!k} value={k ? k.renewalsNext30Days : '—'}
          sub={k ? `renewals in 30 days${k.trialsEndingSoon ? ` · ${k.trialsEndingSoon} trial${k.trialsEndingSoon > 1 ? 's' : ''} ending` : ''}` : undefined} />
      </div>

      <div className="tabs" role="tablist" style={{ justifySelf: 'start' }}>
        {([['branches', 'Branches'], ['invoices', 'Invoices'], ['plans', 'Plans']] as [Tab, string][]).map(([t, l]) => (
          <button key={t} type="button" role="tab" aria-selected={tab === t} className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>{l}</button>
        ))}
      </div>

      {tab === 'plans' && <section className="card"><PlanManager canEdit={canEditPlans} onPlansChanged={() => { setAttempt((n) => n + 1); onPlansChanged?.(); }} /></section>}

      {tab === 'invoices' && <InvoiceList canManage={Boolean(data?.canManage)} reloadKey={attempt} onChanged={() => setAttempt((n) => n + 1)} />}

      {tab === 'branches' && (
        <section className="card">
          <div className="chips" role="tablist" aria-label="Show">
            {([['ALL', 'All'], ['OVERDUE', 'Overdue'], ['TRIAL', 'On trial'], ['OVER_LIMIT', 'Over limit'], ['CANCELLED', 'Cancelled']] as [BranchFilter, string][]).map(([f, l]) => (
              <button key={f} type="button" role="tab" aria-selected={filter === f} className={`chip ${filter === f ? 'on' : ''} ${f === 'OVERDUE' && counts.OVERDUE ? 'absent-chip' : ''}`} onClick={() => setFilter(f)}>
                {l}<span className="chip-n">{data ? counts[f] : '·'}</span>
              </button>
            ))}
          </div>
          {!data ? <SkeletonRows rows={4} label="Loading branches" /> : rows.length === 0 ? (
            <div className="empty-state" style={{ marginTop: 12 }}><strong>No branches here</strong>Try another filter.</div>
          ) : (
            <div className="table-wrap">
              <table className="module-table billing-table">
                <thead><tr><th>Branch</th><th>Plan</th><th>Subscription</th><th>Next invoice</th><th>Usage</th><th className="num">Still due</th></tr></thead>
                <tbody>
                  {rows.map((b) => {
                    const s = b.subscription;
                    const st = SUB_STATUS[s.displayStatus];
                    const u = b.usage;
                    return (
                      <tr key={b.schoolId} className="clickable" onClick={() => setOpenBranch(b)}>
                        <td>
                          <div>
                            <button type="button" className="reg-name" onClick={(e) => { e.stopPropagation(); setOpenBranch(b); }}><strong>{shortBranch(b.name)}</strong></button>
                            <div className="muted small">{[b.code, b.city].filter(Boolean).join(' · ')}{b.branchStatus !== 'ACTIVE' ? ` · branch ${b.branchStatus.toLowerCase()}` : ''}</div>
                          </div>
                        </td>
                        <td>
                          <div>{b.plan.planName ?? '—'}</div>
                          <div className="muted small">{b.plan.monthlyPrice ? `${rupeesShort(b.plan.monthlyPrice)} a month · ${s.cycle ? CYCLE[s.cycle].label.toLowerCase() : ''}` : 'Free'}</div>
                        </td>
                        <td>
                          <span className={`status-pill ${st.pill}`}>{st.label}</span>
                          <div className="muted small">{s.displayStatus === 'TRIAL' ? `until ${day(s.trialEndsOn)}` : s.currentPeriodEnd ? `period ends ${day(s.currentPeriodEnd)}` : ''}</div>
                        </td>
                        <td>{s.nextInvoiceOn ? <><div className="nowrap">{day(s.nextInvoiceOn)}</div><div className="muted small">{rupees(s.nextAmount)}</div></> : <span className="muted">—</span>}</td>
                        <td>
                          {u.unavailable ? <span className="muted small">—</span> : (
                            <div className={`muted small ${u.overLimit ? 'error-inline' : ''}`}>
                              {u.students ?? 0}/{u.maxStudents ?? '—'} children
                              <div>{u.staff ?? 0}/{u.maxStaff ?? '—'} staff · {u.users ?? 0}/{u.maxUsers ?? '—'} users</div>
                            </div>
                          )}
                        </td>
                        <td className="num">
                          <div className={b.overdue > 0 ? 'error-inline' : ''}>{rupees(b.outstanding)}</div>
                          {b.overdue > 0 && <div className="error-inline small"><AlarmClock size={12} aria-hidden /> {b.daysOverdue} days late</div>}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {openBranch && (
        <Dialog variant="drawer" size="lg" title={openBranch.name} subtitle={[openBranch.code, openBranch.city].filter(Boolean).join(' · ')} onClose={() => setOpenBranch(null)}>
          <BranchBillingPanel schoolId={openBranch.schoolId} onChanged={() => setAttempt((n) => n + 1)} />
        </Dialog>
      )}
    </div>
  );
}

function InvoiceList({ canManage, reloadKey, onChanged }: { canManage: boolean; reloadKey: number; onChanged: () => void }) {
  const [status, setStatus] = useState('UNPAID');
  const [list, setList] = useState<InvoiceSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [open, setOpen] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    setList(null);
    setError(null);
    billingApi.invoices(status === 'ALL' ? undefined : status).then((d) => { if (live) setList(d); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load invoices'); });
    return () => { live = false; };
  }, [status, reloadKey, attempt]);

  return (
    <section className="card">
      <div className="chips" role="tablist" aria-label="Invoices">
        {([['UNPAID', 'Unpaid'], ['OVERDUE', 'Overdue'], ['PAID', 'Paid'], ['VOID', 'Cancelled'], ['ALL', 'All']] as [string, string][]).map(([s, l]) => (
          <button key={s} type="button" role="tab" aria-selected={status === s} className={`chip ${status === s ? 'on' : ''}`} onClick={() => setStatus(s)}>{l}</button>
        ))}
      </div>
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : !list ? <SkeletonRows rows={4} label="Loading invoices" /> : list.length === 0 ? (
        <div className="empty-state" style={{ marginTop: 12 }}>
          <strong>{status === 'UNPAID' ? 'Nothing unpaid' : status === 'OVERDUE' ? 'Nothing overdue' : 'No invoices here'}</strong>
          Renewal invoices are issued automatically a week before each period starts.
        </div>
      ) : (
        <div className="table-wrap">
          <table className="module-table">
            <thead><tr><th>Invoice</th><th>Branch</th><th>Period</th><th>Due</th><th className="num">Total</th><th className="num">Balance</th><th>Status</th></tr></thead>
            <tbody>
              {list.map((i) => (
                <tr key={i.id} className="clickable" onClick={() => setOpen(i.id)}>
                  <td><button type="button" className="reg-name" onClick={(e) => { e.stopPropagation(); setOpen(i.id); }}>{i.number}</button></td>
                  <td>{shortBranch(i.schoolName)}</td>
                  <td>{period(i.periodStart, i.periodEnd)}</td>
                  <td className="nowrap">{day(i.dueOn)}</td>
                  <td className="num">{rupees(i.total)}</td>
                  <td className="num">{i.displayStatus === 'VOID' ? '—' : rupees(i.outstanding)}</td>
                  <td><span className={`status-pill ${INV_STATUS[i.displayStatus].pill}`}>{INV_STATUS[i.displayStatus].label}{i.displayStatus === 'OVERDUE' ? ` · ${i.daysOverdue}d` : ''}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {open && <InvoiceDialog invoiceId={open} canManage={canManage} onClose={() => setOpen(null)} onChanged={() => { setAttempt((n) => n + 1); onChanged(); }} />}
    </section>
  );
}
