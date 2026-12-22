import { useEffect, useState } from 'react';
import { ClipboardCheck, Eye, IndianRupee, MessageCircleQuestion, ShieldAlert, Users } from 'lucide-react';
import { branchApi, enterSupport } from '../../api';
import type { BranchOperations as Ops, SupportSessionView } from '../../api';
import { navigate } from '../../routes';
import { Kpi, inr } from '../ui/charts';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';

const day = (iso?: string | null) => (iso ? new Date(`${String(iso).slice(0, 10)}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '—');
const when = (iso?: string | null) => (iso ? new Date(String(iso)).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) : '—');
const n = (v: unknown) => Number(v ?? 0);
const daysSince = (iso?: string | null) => (iso ? Math.max(0, Math.floor((Date.now() - new Date(String(iso)).getTime()) / 86400000)) : null);
const pct = (a: number, b: number) => (b ? `${Math.round((a * 100) / b)}%` : '—');

/**
 * Head office's read-only look into one branch (#40): how its classes and office are running, and the audited
 * support view a super admin can open with a reason.
 */
export default function BranchOperations({ schoolId, canSupport }: { schoolId: string; canSupport: boolean }) {
  const [ops, setOps] = useState<Ops | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [history, setHistory] = useState<SupportSessionView[] | null>(null);
  const [opening, setOpening] = useState(false);

  useEffect(() => {
    let live = true;
    setOps(null); setError(null);
    branchApi.operations(schoolId).then((o) => { if (live) setOps(o); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load'); });
    branchApi.supportHistory(schoolId).then((h) => { if (live) setHistory(h); }).catch(() => { if (live) setHistory([]); });
    return () => { live = false; };
  }, [schoolId, attempt]);

  if (error && !ops) return <ErrorState message={error} onRetry={() => setAttempt((x) => x + 1)} />;
  if (!ops) return <div className="layout"><div className="kpi-row">{[0, 1, 2, 3].map((i) => <Kpi key={i} loading label="" value="" />)}</div><section className="card"><SkeletonRows rows={5} label="Loading branch" /></section></div>;

  const p = ops.people, a = ops.attendance, f = ops.fees, q = ops.queries, l = ops.leave, c = ops.communication, e = ops.exams, enq = ops.enquiries;
  const oldest = daysSince(q?.oldestOpen);

  return (
    <div className="layout branch-ops">
      <p className="muted small" style={{ margin: 0 }}>Read-only figures from {ops.schoolName}'s own records{ops.session ? ` · session ${ops.session}` : ''}. Children's and parents' names are not shown here.</p>
      <div className="kpi-row">
        <Kpi label="Children" icon={<Users size={18} />} value={p ? n(p.children) : '—'} sub={p ? `${n(p.teachers)} teachers · ${n(p.staff)} staff · ${n(p.parents)} parents` : 'Not available'} />
        <Kpi label="Attendance, last 7 days" icon={<ClipboardCheck size={18} />} value={a?.rate7 != null ? `${a.rate7}%` : '—'} sub={a?.lastDay ? `Last register ${day(a.lastDay)}` : 'No registers yet'} />
        <Kpi label="Fees outstanding" icon={<IndianRupee size={18} />} value={f ? inr(n(f.outstanding)) : '—'}
          sub={f ? `${n(f.childrenWithDues)} children · ${n(f.childrenOverdue)} overdue · ${inr(n(f.collectedThisMonth))} in this month` : 'Not available'} />
        <Kpi label="Parent questions open" icon={<MessageCircleQuestion size={18} />} value={q ? n(q.open) : '—'}
          sub={q ? (n(q.open) ? `${n(q.unanswered)} unanswered · oldest ${oldest === 0 ? 'today' : `${oldest} day${oldest === 1 ? '' : 's'}`}` : `${n(q.last30)} asked in 30 days`) : 'Not available'} />
      </div>

      <section className="card">
        <h3 style={{ marginTop: 0 }}>Classes</h3>
        {ops.classes.length === 0 ? <div className="empty-state"><strong>No classes set up</strong></div> : (
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Class</th><th>Children</th><th>Teachers</th><th>Last register</th><th>Lessons done, 30 days</th><th>Timetable</th><th>Diary, 7 days</th><th>Dues</th></tr></thead>
              <tbody>
                {ops.classes.map((k) => (
                  <tr key={k.classId}>
                    <td><strong>{k.name}</strong><div className="muted small">{k.sections} section{k.sections === 1 ? '' : 's'}</div></td>
                    <td>{k.children}</td>
                    <td>{k.teachers || <span className="error-inline">None assigned</span>}</td>
                    <td>{k.register?.lastDay ? <>{day(k.register.lastDay)}<div className="muted small">{n(k.register.present)} of {n(k.register.marked)} present</div></> : <span className="muted">None yet</span>}</td>
                    <td>{k.lessons30 && n(k.lessons30.planned) ? <>{pct(n(k.lessons30.done), n(k.lessons30.planned))}<div className="muted small">{n(k.lessons30.done)} of {n(k.lessons30.planned)}</div></> : <span className="muted">No plans</span>}</td>
                    <td>{k.timetable && n(k.timetable.lessons) ? <>{n(k.timetable.lessons)} periods{n(k.timetable.noTeacher) ? <div className="muted small">{n(k.timetable.noTeacher)} without a teacher</div> : null}</> : <span className="muted">Not built</span>}</td>
                    <td>{k.diary7 ?? '—'}</td>
                    <td>{k.dues && n(k.dues.children) ? <>{inr(n(k.dues.amount))}<div className="muted small">{n(k.dues.children)} children</div></> : <span className="muted">None</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="card">
        <h3 style={{ marginTop: 0 }}>Office</h3>
        <dl className="ops-facts">
          <div><dt>Staff on leave today</dt><dd>{l ? n(l.staffOnLeaveToday) : '—'}</dd></div>
          <div><dt>Staff leave waiting</dt><dd>{l ? n(l.staffPending) : '—'}</dd></div>
          <div><dt>Children's leave waiting</dt><dd>{l ? n(l.childPending) : '—'}</dd></div>
          <div><dt>UPI payments to check</dt><dd>{f ? n(f.upiToCheck) : '—'}</dd></div>
          <div><dt>Open enquiries</dt><dd>{enq ? n(enq.open) : '—'}{enq && n(enq.overdue) ? <small> · {n(enq.overdue)} follow-ups late</small> : null}</dd></div>
          <div><dt>Notices, 30 days</dt><dd>{c ? n(c.notices30) : '—'}</dd></div>
          <div><dt>Diary entries, 7 days</dt><dd>{c ? n(c.diary7) : '—'}</dd></div>
          <div><dt>Next exams</dt><dd>{e && n(e.upcoming) ? `${n(e.upcoming)} from ${day(e.nextOn)}` : 'None scheduled'}</dd></div>
          <div><dt>Last activity</dt><dd>{c?.lastActivity ? when(c.lastActivity) : '—'}{c ? <small> · {n(c.actions7)} actions in 7 days</small> : null}</dd></div>
        </dl>
      </section>

      <section className="card" aria-labelledby="support-h">
        <div className="prio-head">
          <h3 id="support-h" style={{ margin: 0 }}><ShieldAlert size={17} aria-hidden /> Support view</h3>
          {canSupport && <button type="button" className="secondary small" onClick={() => setOpening(true)}><Eye size={15} aria-hidden /> Open support view</button>}
        </div>
        <p className="muted small">A super admin can see the branch's screens as its admin does, to help with a problem. It is read-only, needs a reason, ends by itself, and the branch's admins are told. Every view is listed here.</p>
        {!history ? <SkeletonRows rows={2} label="Loading support history" /> : history.length === 0 ? <p className="muted">No support views of this branch yet.</p> : (
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Opened</th><th>By</th><th>Reason</th><th>Length</th><th>Pages read</th><th>Status</th></tr></thead>
              <tbody>
                {history.map((s) => (
                  <tr key={s.id}>
                    <td className="nowrap">{when(s.startedAt)}</td>
                    <td>{s.userName}</td>
                    <td>{s.reason}</td>
                    <td>{s.minutes} min</td>
                    <td>{s.requests}{s.blockedWrites ? <div className="muted small">{s.blockedWrites} change{s.blockedWrites === 1 ? '' : 's'} refused</div> : null}</td>
                    <td>{s.active ? <span className="status-pill pending">Open until {when(s.expiresAt).split(', ').pop()}</span>
                      : <span className="status-pill inactive">{s.endReason === 'EXPIRED' ? 'Timed out' : s.endReason === 'REPLACED' ? 'Replaced' : 'Ended'}{s.endedAt ? ` ${when(s.endedAt).split(', ').pop()}` : ''}</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {opening && <StartSupportDialog ops={ops} onClose={() => setOpening(false)} />}
    </div>
  );
}

function StartSupportDialog({ ops, onClose }: { ops: Ops; onClose: () => void }) {
  const [reason, setReason] = useState('');
  const [minutes, setMinutes] = useState(30);
  const [ack, setAck] = useState(false);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const short = reason.trim().length < 15;

  async function start() {
    setBusy(true); setErr(null);
    try {
      const res = await branchApi.startSupport(ops.schoolId, reason.trim(), minutes);
      enterSupport(res);
      navigate('/dashboard', { replace: true });
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Could not open the support view');
      setBusy(false);
    }
  }

  return (
    <Dialog title={`Support view of ${ops.schoolName}`} subtitle="Read-only · logged · the branch is told" size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || short || !ack} onClick={start}>{busy ? 'Opening…' : 'Open support view'}</button></>}>
      <div className="tt-form">
        <label>Why do you need to see this branch?
          <textarea rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Branch reports fee receipts not printing for UKG (call on 22 Dec)" />
          <small className={short && reason ? 'error-inline' : 'muted'}>{short ? 'At least 15 characters. ' : ''}Kept in the audit log and shown to the branch's admins.</small>
        </label>
        <fieldset className="acct-fieldset">
          <legend>For how long</legend>
          <div className="chips">
            {[15, 30, 60].map((m) => <button key={m} type="button" className={`chip ${minutes === m ? 'on' : ''}`} aria-pressed={minutes === m} onClick={() => setMinutes(m)}>{m} minutes</button>)}
          </div>
        </fieldset>
        <label className="check"><input type="checkbox" checked={ack} onChange={(e) => setAck(e.target.checked)} /> I understand nothing can be changed in this view, and that it is recorded.</label>
        {err && <p className="error" role="alert">{err}</p>}
      </div>
    </Dialog>
  );
}
