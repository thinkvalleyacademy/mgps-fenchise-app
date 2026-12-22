import { useEffect, useState } from 'react';
import { useRouteRest, useRouteTab } from '../routes';
import { CalendarCheck, ChevronLeft, ChevronRight, Download, GraduationCap, Wallet, Check, X, Clock, Quote, Share2 } from 'lucide-react';
import {
  fetchMyChildren,
  fetchChildAttendance,
  fetchChildFees,
  fetchChildProgress,
  type ChildRef,
  type PortalAttendance,
  type PortalProgress
} from '../api';
import { ledgerApi } from '../api';
import { ATT, timeLabel } from './attendance/status';
import { Kpi, Meter, StatusIcon, STATUS_LABEL, attendanceStatus, inr, pct } from './ui/charts';
import { initials } from './AppNav';
import { ErrorState, SkeletonRows } from './ui/States';
import InboxPrompt from './ui/InboxPrompt';
import { reportCardFileName, reportCardPdf, type ReportCard } from './reportCard';
import { ChildHomework, ChildToday, ChildTodayPeriods } from './daily/ChildDayView';
import ParentFees from './fees/ParentFees';
import { ParentLeaveCard } from './attendance/LeaveRequests';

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

const DAY_STATUS = ATT;

/** A parent's view of one child: attendance calendar, fees, and progress reports. */
export default function ParentPortalModule({ schoolName }: { schoolName?: string } = {}) {
  const [children, setChildren] = useState<ChildRef[] | null>(null);
  const [childId, setChildId] = useState('');
  const [tab] = useRouteTab<Tab>(TABS, 'today');
  // The address names the tab and the child (by admission number), so a link opens the right page (#87).
  const [rest, setRest] = useRouteRest();
  const childKey = rest[1];
  const keyOf = (id: string) => children?.find((c) => c.studentId === id)?.admissionNumber ?? undefined;
  const setTab = (t: Tab) => setRest([t, keyOf(childId)]);
  const pickChild = (id: string) => { setChildId(id); setRest([tab, keyOf(id)], { replace: true }); };
  const [month, setMonth] = useState(currentMonth());
  const [attendance, setAttendance] = useState<PortalAttendance | null>(null);
  const [fees, setFees] = useState<any[] | null>(null);
  const [progress, setProgress] = useState<PortalProgress[] | null>(null);
  const [loadingAtt, setLoadingAtt] = useState(false);
  // A failed load is not the same as "nothing to show": keep them apart.
  const [feesFailed, setFeesFailed] = useState(false);
  const [progressFailed, setProgressFailed] = useState(false);

  function cardOf(p: PortalProgress): ReportCard {
    const c = (children ?? []).find((x) => x.studentId === childId);
    return {
      schoolName, examName: p.examName, examDate: p.examDate, className: c?.className, studentName: c?.studentName ?? 'Child',
      admissionNumber: c?.admissionNumber, marksObtained: p.marksObtained, maxMarks: p.maxMarks, percentage: p.percentage, grade: p.grade,
      ratings: p.ratings, remarks: p.overallRemarks,
      subjects: (p.subjects ?? []).map((x) => ({ subject: x.subject, marks: x.marks, maxMarks: x.maxMarks, absent: x.absent }))
    };
  }

  /** Share the PDF through the phone's share sheet (WhatsApp, email…); where that isn't possible, download it. */
  async function shareCard(p: PortalProgress) {
    const card = cardOf(p);
    const doc = reportCardPdf(card, false);
    const file = new File([doc.output('blob')], reportCardFileName(card), { type: 'application/pdf' });
    const nav = navigator as Navigator & { canShare?: (d: ShareData) => boolean };
    if (nav.share && nav.canShare?.({ files: [file] })) {
      try { await nav.share({ files: [file], title: `${card.studentName}: ${card.examName}` }); } catch { /* closed the sheet */ }
      return;
    }
    doc.save(reportCardFileName(card));
  }
  const [attempt, setAttempt] = useState(0);
  const retry = () => setAttempt((n) => n + 1);
  const [error, setError] = useState('');

  useEffect(() => {
    fetchMyChildren()
      .then((list) => { setChildren(list); if (list.length > 0) setChildId((list.find((c) => c.admissionNumber && c.admissionNumber === childKey) ?? list[0]).studentId); })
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

  // Oldest instalment still unpaid and past its date, from the fee ledger.
  const [dueSince, setDueSince] = useState<string | undefined>();
  useEffect(() => {
    setDueSince(undefined);
    if (!childId) return;
    let live = true;
    ledgerApi.myChild(childId).then((l) => {
      const dates = l.lines.flatMap((x) => x.schedule).filter((i) => i.status === 'OVERDUE' || i.status === 'PART').map((i) => i.dueDate).filter((d): d is string => !!d).sort();
      if (live) setDueSince(dates[0]);
    }).catch(() => {});
    return () => { live = false; };
  }, [childId, attempt]);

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
  // The oldest unpaid due date, so the card says since when money is owed (#86).
  const latest = (progress ?? []).find((p) => p.marksObtained != null && p.maxMarks) ?? (progress ?? [])[0];
  const marked = attendance ? attendance.presentDays + attendance.absentDays + attendance.leaveDays + (attendance.lateDays ?? 0) + (attendance.halfDays ?? 0) : 0;
  const attended = attendance ? attendance.presentDays + (attendance.lateDays ?? 0) + (attendance.halfDays ?? 0) : 0;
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
                className={`chip ${c.studentId === childId ? 'on' : ''}`} onClick={() => pickChild(c.studentId)}>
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
          sub={attSt ? <span className="status-inline"><StatusIcon status={attSt} size={14} /> {STATUS_LABEL[attSt]} · {attended} of {marked} days</span> : 'Not marked yet'}>
          {attSt && <Meter value={attendance!.attendancePercent} status={attSt} label="Attendance" />}
        </Kpi>
        <Kpi label="Fees" icon={<Wallet size={18} />} loading={fees === null && !feesFailed}
          value={feesFailed ? '—' : fees === null ? '' : feeTotals.balance > 0 ? <span className="amount-due">{inr(feeTotals.balance)}</span> : <span className="amount-ok">Paid up</span>}
          sub={feesFailed ? 'Could not load' : fees === null ? '' : feeTotals.balance > 0 ? (dueSince ? `due since ${new Date(`${dueSince}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })} · ${inr(feeTotals.paid)} paid` : `still due · ${inr(feeTotals.paid)} paid`) : `${inr(feeTotals.paid)} paid this session`}>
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

      {tab === 'today' && childId && <div className="layout" style={{ gap: 12 }}><ChildTodayPeriods key={`p${childId}`} studentId={childId} /><ChildToday key={childId} studentId={childId} /></div>}
      {tab === 'homework' && childId && <ChildHomework key={childId} studentId={childId} />}

      {tab === 'attendance' && (
        <div className="layout" style={{ gap: 14 }}>
        {childId && <ParentLeaveCard key={childId} studentId={childId} childName={child?.studentName ?? ''} onChanged={retry} />}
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
                {(attendance.lateDays ?? 0) > 0 && <span><i className="cal-key late" />Late {attendance.lateDays}</span>}
                {(attendance.halfDays ?? 0) > 0 && <span><i className="cal-key halfday" />Half day {attendance.halfDays}</span>}
                <span><i className="cal-key closed" />School closed</span>
              </div>
              <ClosedList closedDays={attendance.closedDays ?? []} />
              {attendance.days.some((d) => d.remarks || d.reason || d.arrivedAt) && (
                <div className="list-rows" style={{ marginTop: 12 }}>
                  {attendance.days.filter((d) => d.remarks || d.reason || d.arrivedAt).map((d) => (
                    <div key={d.date}>
                      <span>{new Date(`${d.date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })} · {DAY_STATUS[d.status]?.label}{d.arrivedAt ? ` at ${timeLabel(d.arrivedAt)}` : ''}</span>
                      <span className="muted">{[d.reason, d.remarks].filter(Boolean).join(' · ')}</span>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
        </section>
        </div>
      )}

      {tab === 'fees' && childId && <ParentFees key={childId} studentId={childId} />}

      {tab === 'progress' && (
        <div className="layout" style={{ gap: 12 }}>
          {progressFailed ? <ErrorState message="Could not load progress reports." onRetry={retry} /> : progress === null ? <div className="card"><SkeletonRows rows={4} label="Loading reports" /></div>
            : progress.length === 0 ? <div className="empty-state"><strong>No reports yet</strong>Progress reports and results appear here once the teacher publishes them.</div>
            : <>
            {progress.filter((p) => p.marksObtained != null && p.maxMarks).length > 1 && (
              <section className="card term-history" aria-label="Results over the year">
                <h3 style={{ margin: 0 }}>Over the year</h3>
                <ol>
                  {[...progress].filter((p) => p.marksObtained != null && p.maxMarks).reverse().map((p) => {
                    const sc = pct(p.marksObtained!, p.maxMarks!);
                    return (
                      <li key={p.examId}>
                        <span className="term-name">{p.examName}</span>
                        <Meter value={sc} label={`${p.examName} score`} />
                        <span className="nowrap"><strong>{sc}%</strong>{p.grade ? ` · ${p.grade}` : ''}</span>
                      </li>
                    );
                  })}
                </ol>
              </section>
            )}
            {progress.map((p) => {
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
                        onClick={() => reportCardPdf(cardOf(p))}>
                        <Download size={14} aria-hidden /> <span className="hide-narrow">Report card</span>
                      </button>
                      <button type="button" className="secondary small" aria-label={`Share the ${p.examName} report card`} onClick={() => void shareCard(p)}>
                        <Share2 size={14} aria-hidden /> <span className="hide-narrow">Share</span>
                      </button>
                    </div>
                  </div>
                  {score != null && (
                    <div className="inline-meter">
                      <Meter value={score} label="Score" />
                      <span className="nowrap"><strong>{p.marksObtained}</strong> / {p.maxMarks} · {score}%</span>
                    </div>
                  )}
                  {(p.subjects ?? []).length > 0 && (
                    <table className="subject-marks keep-table">
                      <thead><tr><th>Subject</th><th className="num">Marks</th>{p.subjects!.some((x) => x.remarks) && <th>Teacher’s note</th>}</tr></thead>
                      <tbody>
                        {p.subjects!.map((x) => (
                          <tr key={x.subject}>
                            <td>{x.subject}</td>
                            <td className="num nowrap">{x.absent ? <span className="muted">Absent</span> : <><strong>{x.marks ?? '—'}</strong>{x.maxMarks != null ? ` / ${x.maxMarks}` : ''}</>}</td>
                            {p.subjects!.some((y) => y.remarks) && <td className="muted">{x.remarks || ''}</td>}
                          </tr>
                        ))}
                      </tbody>
                    </table>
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
            </>}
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
