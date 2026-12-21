import { useEffect, useState } from 'react';
import { useRouteTab } from '../routes';
import { CalendarCheck, ChevronLeft, ChevronRight, Download, GraduationCap, Wallet, Check, X, Clock, Quote } from 'lucide-react';
import {
  fetchMyChildren,
  fetchChildAttendance,
  fetchChildFees,
  fetchChildProgress,
  type ChildRef,
  type PortalAttendance,
  type PortalProgress
} from '../api';
import { Kpi, Meter, StatusIcon, STATUS_LABEL, attendanceStatus, inr, pct } from './ui/charts';
import { initials } from './AppNav';
import { ErrorState, SkeletonRows } from './ui/States';
import InboxPrompt from './ui/InboxPrompt';
import { reportCardPdf } from './reportCard';
import { ChildHomework, ChildToday } from './daily/ChildDayView';

type Tab = 'today' | 'homework' | 'attendance' | 'fees' | 'progress';
const TABS: Tab[] = ['today', 'homework', 'attendance', 'fees', 'progress'];
const TAB_LABEL: Record<Tab, string> = { today: 'Today', homework: 'Homework', attendance: 'Attendance', fees: 'Fees', progress: 'Progress' };

function isoDate(d: Date): string {
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
const currentMonth = () => isoDate(new Date()).slice(0, 7);

function monthRange(month: string): { from: string; to: string } {
  const [y, m] = month.split('-').map(Number);
  const from = isoDate(new Date(y, m - 1, 1));
  const lastDay = isoDate(new Date(y, m, 0));
  const today = isoDate(new Date());
  return { from, to: lastDay > today ? today : lastDay };
}
function shiftMonth(month: string, n: number): string {
  const [y, m] = month.split('-').map(Number);
  return isoDate(new Date(y, m - 1 + n, 1)).slice(0, 7);
}
const monthLabel = (month: string) => new Date(`${month}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
const nameInitials = (name: string) => { const p = name.trim().split(/\s+/); return initials(p[0], p.length > 1 ? p[p.length - 1] : ''); };

const DAY_STATUS = {
  PRESENT: { label: 'Present', short: 'P', icon: Check, cls: 'present' },
  ABSENT: { label: 'Absent', short: 'A', icon: X, cls: 'absent' },
  LEAVE: { label: 'Leave', short: 'L', icon: Clock, cls: 'leave' }
} as const;

/** A parent's view of one child: attendance calendar, fees, and progress reports. */
export default function ParentPortalModule({ schoolName }: { schoolName?: string } = {}) {
  const [children, setChildren] = useState<ChildRef[] | null>(null);
  const [childId, setChildId] = useState('');
  const [tab, setTab] = useRouteTab<Tab>(TABS, 'today');
  const [month, setMonth] = useState(currentMonth());
  const [attendance, setAttendance] = useState<PortalAttendance | null>(null);
  const [fees, setFees] = useState<any[] | null>(null);
  const [progress, setProgress] = useState<PortalProgress[] | null>(null);
  const [loadingAtt, setLoadingAtt] = useState(false);
  // A failed load is not the same as "nothing to show": keep them apart.
  const [feesFailed, setFeesFailed] = useState(false);
  const [progressFailed, setProgressFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const retry = () => setAttempt((n) => n + 1);
  const [error, setError] = useState('');

  useEffect(() => {
    fetchMyChildren()
      .then((list) => { setChildren(list); if (list.length > 0) setChildId(list[0].studentId); })
      .catch((err) => { setChildren([]); setError(err instanceof Error ? err.message : 'Could not load your children'); });
  }, []);

  // Fees and progress feed the summary tiles, so load them up front for the chosen child.
  useEffect(() => {
    if (!childId) return;
    setFees(null);
    setProgress(null);
    setFeesFailed(false);
    setProgressFailed(false);
    fetchChildFees(childId).then(setFees).catch(() => setFeesFailed(true));
    fetchChildProgress(childId).then(setProgress).catch(() => setProgressFailed(true));
  }, [childId, attempt]);

  useEffect(() => {
    if (!childId) return;
    setLoadingAtt(true);
    setAttendance(null);
    setError('');
    const { from, to } = monthRange(month);
    fetchChildAttendance(childId, from, to)
      .then(setAttendance)
      .catch((err) => setError(err instanceof Error ? err.message : 'Could not load attendance'))
      .finally(() => setLoadingAtt(false));
  }, [childId, month, attempt]);

  if (children === null) return <div className="card"><SkeletonRows rows={4} label="Loading your child’s details" /></div>;

  if (children.length === 0) {
    return (
      <div className="empty-state">
        <strong>No child is linked to your account yet</strong>
        Please ask the school office to link your child to your login.
        {error && <p className="error" style={{ marginTop: 10 }}>{error}</p>}
      </div>
    );
  }

  const child = children.find((c) => c.studentId === childId);
  const feeTotals = (fees ?? []).reduce((t, f) => ({
    due: t.due + Number(f.totalDueTillDate ?? f.amountDue ?? 0) + Number(f.fineAccrued ?? 0),
    paid: t.paid + Number(f.amountPaid ?? 0),
    balance: t.balance + Number(f.outstandingBalance ?? 0)
  }), { due: 0, paid: 0, balance: 0 });
  const latest = (progress ?? []).find((p) => p.marksObtained != null && p.maxMarks) ?? (progress ?? [])[0];
  const marked = attendance ? attendance.presentDays + attendance.absentDays + attendance.leaveDays : 0;
  const attSt = marked ? attendanceStatus(attendance!.attendancePercent) : undefined;

  return (
    <div className="layout" style={{ gap: 16 }}>
      <InboxPrompt />
      <section className="card child-head">
        <span className="avatar lg" aria-hidden>{nameInitials(child?.studentName ?? '?')}</span>
        <div style={{ minWidth: 0 }}>
          <h2 style={{ margin: 0 }}>{child?.studentName ?? 'My Child'}</h2>
          <p className="muted" style={{ margin: '2px 0 0' }}>
            {[child?.className && `Class ${child.className}`, child?.admissionNumber && `Admission ${child.admissionNumber}`].filter(Boolean).join(' · ')}
          </p>
        </div>
        {children.length > 1 && (
          <div className="chips child-switch" role="radiogroup" aria-label="Child">
            {children.map((c) => (
              <button key={c.studentId} type="button" role="radio" aria-checked={c.studentId === childId}
                className={`chip ${c.studentId === childId ? 'on' : ''}`} onClick={() => setChildId(c.studentId)}>
                {c.studentName.split(' ')[0]}
              </button>
            ))}
          </div>
        )}
      </section>

      <div className="kpi-row">
        <Kpi label={`Attendance · ${monthLabel(month).split(' ')[0]}`} icon={<CalendarCheck size={18} />}
          loading={loadingAtt || (!attendance && !error)}
          value={marked ? `${attendance!.attendancePercent}%` : '—'}
          sub={attSt ? <span className="status-inline"><StatusIcon status={attSt} size={14} /> {STATUS_LABEL[attSt]} · {attendance!.presentDays} of {marked} days</span> : 'Not marked yet'}>
          {attSt && <Meter value={attendance!.attendancePercent} status={attSt} label="Attendance" />}
        </Kpi>
        <Kpi label="Fees" icon={<Wallet size={18} />} loading={fees === null && !feesFailed}
          value={feesFailed ? '—' : fees === null ? '' : feeTotals.balance > 0 ? <span className="amount-due">{inr(feeTotals.balance)}</span> : <span className="amount-ok">Paid up</span>}
          sub={feesFailed ? 'Could not load' : fees === null ? '' : feeTotals.balance > 0 ? `still due · ${inr(feeTotals.paid)} paid` : `${inr(feeTotals.paid)} paid this session`}>
          {fees !== null && feeTotals.due > 0 && <Meter value={pct(feeTotals.paid, feeTotals.due)} status={feeTotals.balance > 0 ? undefined : 'good'} label="Fees paid" />}
        </Kpi>
        <Kpi label="Latest result" icon={<GraduationCap size={18} />} loading={progress === null && !progressFailed}
          value={latest?.marksObtained != null && latest.maxMarks ? `${pct(latest.marksObtained, latest.maxMarks)}%` : latest ? 'Report ready' : '—'}
          sub={latest ? `${latest.examName}${latest.grade ? ` · Grade ${latest.grade}` : ''}` : progressFailed ? 'Could not load' : progress === null ? '' : 'Nothing published yet'} />
      </div>

      <div className="tabs" role="tablist" style={{ justifySelf: 'start' }}>
        {TABS.map((t) => (
          <button key={t} type="button" role="tab" aria-selected={tab === t} className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>
            {TAB_LABEL[t]}
          </button>
        ))}
      </div>

      {error && tab !== 'attendance' && !attendance && <p className="error" style={{ margin: 0 }}>{error}</p>}

      {tab === 'today' && childId && <ChildToday key={childId} studentId={childId} />}
      {tab === 'homework' && childId && <ChildHomework key={childId} studentId={childId} />}

      {tab === 'attendance' && (
        <section className="card">
          <div className="month-nav">
            <button type="button" className="icon-button" aria-label="Previous month" onClick={() => setMonth((m) => shiftMonth(m, -1))}><ChevronLeft size={18} /></button>
            <strong>{monthLabel(month)}</strong>
            <button type="button" className="icon-button" aria-label="Next month" disabled={month >= currentMonth()} onClick={() => setMonth((m) => shiftMonth(m, 1))}><ChevronRight size={18} /></button>
          </div>
          {error && !attendance ? <ErrorState message={error} onRetry={retry} /> : loadingAtt || !attendance ? <SkeletonRows rows={5} height={28} label="Loading attendance" /> : (
            <>
              <AttendanceCalendar month={month} days={attendance.days} closedDays={attendance.closedDays ?? []} />
              <div className="legend" style={{ marginTop: 12 }}>
                <span><i className="cal-key present" />Present {attendance.presentDays}</span>
                <span><i className="cal-key absent" />Absent {attendance.absentDays}</span>
                <span><i className="cal-key leave" />Leave {attendance.leaveDays}</span>
                <span><i className="cal-key closed" />School closed</span>
              </div>
              <ClosedList closedDays={attendance.closedDays ?? []} />
              {attendance.days.some((d) => d.remarks) && (
                <div className="list-rows" style={{ marginTop: 12 }}>
                  {attendance.days.filter((d) => d.remarks).map((d) => (
                    <div key={d.date}>
                      <span>{new Date(`${d.date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })} · {DAY_STATUS[d.status]?.label}</span>
                      <span className="muted">{d.remarks}</span>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
        </section>
      )}

      {tab === 'fees' && (
        <section className="card layout" style={{ gap: 14 }}>
          {feesFailed ? <ErrorState message="Could not load fees." onRetry={retry} /> : fees === null ? <SkeletonRows rows={4} height={22} label="Loading fees" /> : fees.length === 0 ? <p className="muted">No fees assigned yet.</p> : (
            <>
              <div className="summary-strip">
                <div><span>Due so far</span><strong>{inr(feeTotals.due)}</strong></div>
                <div className="ok"><span>Paid</span><strong>{inr(feeTotals.paid)}</strong></div>
                <div className={feeTotals.balance > 0 ? 'due' : 'ok'}><span>Balance</span><strong>{inr(feeTotals.balance)}</strong></div>
              </div>
              <div className="table-wrap">
                <table className="module-table">
                  <thead><tr><th>Fee</th><th className="num">Due so far</th><th className="num">Paid</th><th className="num">Balance</th><th>Status</th></tr></thead>
                  <tbody>
                    {fees.map((f) => {
                      const bal = Number(f.outstandingBalance ?? 0);
                      return (
                        <tr key={f.id}>
                          <td><strong>{f.feeCategoryName}</strong><div className="muted" style={{ fontSize: '0.78rem' }}>{f.recurrenceType === 'MONTHLY' ? 'Every month' : 'One-time'}{Number(f.fineAccrued) > 0 ? ` · late fine ${inr(f.fineAccrued)}` : ''}</div></td>
                          <td className="num">{inr(Number(f.totalDueTillDate ?? f.amountDue ?? 0) + Number(f.fineAccrued ?? 0))}</td>
                          <td className="num">{inr(f.amountPaid)}</td>
                          <td className="num">{bal > 0 ? <span className="amount-due">{inr(bal)}</span> : inr(0)}</td>
                          <td><span className={`status-pill ${bal > 0 ? 'due' : 'paid'}`}>{bal > 0 ? 'Due' : 'Paid'}</span></td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
              {feeTotals.balance > 0 && <p className="note info" style={{ margin: 0 }}>Pay at the school office by cash, UPI or card. You’ll get a receipt for every payment.</p>}
            </>
          )}
        </section>
      )}

      {tab === 'progress' && (
        <div className="layout" style={{ gap: 12 }}>
          {progressFailed ? <ErrorState message="Could not load progress reports." onRetry={retry} /> : progress === null ? <div className="card"><SkeletonRows rows={4} label="Loading reports" /></div>
            : progress.length === 0 ? <div className="empty-state"><strong>No reports yet</strong>Progress reports and results appear here once the teacher publishes them.</div>
            : progress.map((p) => {
              const score = p.marksObtained != null && p.maxMarks ? pct(p.marksObtained, p.maxMarks) : null;
              return (
                <section key={p.examId} className="card progress-card">
                  <div className="progress-card-head">
                    <div>
                      <h3 style={{ margin: 0 }}>{p.examName}</h3>
                      {p.examDate && <span className="muted" style={{ fontSize: '0.82rem' }}>{new Date(`${p.examDate}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'long', year: 'numeric' })}</span>}
                    </div>
                    <div className="progress-card-actions">
                      {p.grade && <span className="grade-badge lg">{p.grade}</span>}
                      <button type="button" className="secondary small" aria-label={`Download the ${p.examName} report card`}
                        onClick={() => { const c = (children ?? []).find((x) => x.studentId === childId); reportCardPdf({
                          schoolName, examName: p.examName, examDate: p.examDate, className: c?.className, studentName: c?.studentName ?? 'Child',
                          admissionNumber: c?.admissionNumber, marksObtained: p.marksObtained, maxMarks: p.maxMarks, grade: p.grade,
                          ratings: p.ratings, remarks: p.overallRemarks }); }}>
                        <Download size={14} aria-hidden /> <span className="hide-narrow">Report card</span>
                      </button>
                    </div>
                  </div>
                  {score != null && (
                    <div className="inline-meter">
                      <Meter value={score} label="Score" />
                      <span className="nowrap"><strong>{p.marksObtained}</strong> / {p.maxMarks} · {score}%</span>
                    </div>
                  )}
                  {p.ratings.length > 0 && (
                    <ul className="rating-list">
                      {p.ratings.map((r) => <li key={r.skillArea}><span>{r.skillArea}</span><span className="rating-pill">{r.rating}</span></li>)}
                    </ul>
                  )}
                  {p.overallRemarks && (
                    <blockquote className="teacher-note"><Quote size={16} aria-hidden /> {p.overallRemarks}</blockquote>
                  )}
                </section>
              );
            })}
        </div>
      )}
    </div>
  );
}

/** Month grid, Monday first. Each marked day shows a coloured cell and a letter (P / A / L). */
type ClosedDay = NonNullable<PortalAttendance['closedDays']>[number];

/** Holidays and breaks in the month (weekly days off are left out), consecutive days grouped. */
function ClosedList({ closedDays }: { closedDays: ClosedDay[] }) {
  // One row per holiday or break: a break stays one row even when a holiday or Sunday sits inside it.
  const closedSet = new Set(closedDays.map((d) => d.date));
  const nextDay = (isoDay: string) => isoDate(new Date(new Date(`${isoDay}T00:00:00`).getTime() + 86400000));
  const allClosedBetween = (a: string, b: string) => {
    for (let d = nextDay(a); d < b; d = nextDay(d)) if (!closedSet.has(d)) return false;
    return true;
  };
  const groups: { from: string; to: string; reason: string; kind: string }[] = [];
  closedDays.filter((d) => d.kind !== 'WEEKLY_OFF').forEach((d) => {
    const same = [...groups].reverse().find((g) => g.reason === d.reason);
    if (same && allClosedBetween(same.to, d.date)) same.to = d.date;
    else groups.push({ from: d.date, to: d.date, reason: d.reason, kind: d.kind });
  });
  groups.sort((a, b) => a.from.localeCompare(b.from));
  if (groups.length === 0) return null;
  const fmt = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
  return (
    <div className="list-rows" style={{ marginTop: 12 }}>
      {groups.map((g) => (
        <div key={g.from}>
          <span>{g.reason}</span>
          <span className="muted">{g.from === g.to ? fmt(g.from) : `${fmt(g.from)} – ${fmt(g.to)}`} · {g.kind === 'BREAK' ? 'Break' : 'Holiday'}</span>
        </div>
      ))}
    </div>
  );
}

function AttendanceCalendar({ month, days, closedDays = [] }: { month: string; days: PortalAttendance['days']; closedDays?: ClosedDay[] }) {
  const closedByDate = new Map(closedDays.map((d) => [d.date, d]));
  const [y, m] = month.split('-').map(Number);
  const first = new Date(y, m - 1, 1);
  const count = new Date(y, m, 0).getDate();
  const lead = (first.getDay() + 6) % 7;
  const byDate = new Map(days.map((d) => [d.date, d]));
  const today = isoDate(new Date());
  const cells: (number | null)[] = [...Array(lead).fill(null), ...Array.from({ length: count }, (_, i) => i + 1)];
  return (
    <div className="cal" role="grid" aria-label={`Attendance for ${monthLabel(month)}`}>
      {['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].map((d) => <span key={d} className="cal-dow">{d}</span>)}
      {cells.map((day, i) => {
        if (day == null) return <span key={`x${i}`} />;
        const iso = `${month}-${String(day).padStart(2, '0')}`;
        const rec = byDate.get(iso);
        const st = rec ? DAY_STATUS[rec.status] : null;
        const closed = !rec ? closedByDate.get(iso) : undefined;
        const label = st ? `${st.label}${rec?.remarks ? ` — ${rec.remarks}` : ''}` : closed ? `School closed: ${closed.reason}` : undefined;
        return (
          <span key={iso} role="gridcell" className={`cal-day ${st?.cls ?? ''} ${closed ? 'closed' : ''} ${iso === today ? 'today' : ''} ${iso > today ? 'future' : ''}`}
            title={label} aria-label={`${day}${label ? `: ${label}` : ''}`}>
            <span className="cal-num">{day}</span>
            {st && <span className="cal-mark">{st.short}</span>}
            {closed && closed.kind !== 'WEEKLY_OFF' && <span className="cal-mark">{closed.kind === 'BREAK' ? 'B' : 'H'}</span>}
          </span>
        );
      })}
    </div>
  );
}
