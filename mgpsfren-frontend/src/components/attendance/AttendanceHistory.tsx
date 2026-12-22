import { useEffect, useMemo, useState } from 'react';
import { ChevronLeft, ChevronRight, Printer, AlertTriangle, FileSpreadsheet } from 'lucide-react';
import {
  attendanceApi, fetchVisibleClasses,
  type AbsenceReason, type AttendanceStatus, type ChildAttendanceHistory, type ClassAttendanceRow, type ClassMonth
} from '../../api';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { ATT, ATT_ORDER, REASONS, reasonLabel, timeLabel } from './status';

const shortDate = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });
const stamp = (iso: string) => new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
const monthNow = () => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; };
const shiftMonth = (m: string, n: number) => { const [y, mo] = m.split('-').map(Number); const d = new Date(y, mo - 1 + n, 1); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; };
const monthLabel = (m: string) => new Date(`${m}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
const pctClass = (p: number, marked: number) => (marked === 0 ? '' : p >= 90 ? 'good' : p >= 75 ? '' : 'low');

/** One child's marks for the last two months, with every change made after a mark was first saved. */
export function ChildHistoryDrawer({ studentId, name, onClose }: { studentId: string; name: string; onClose: () => void }) {
  const [h, setH] = useState<ChildAttendanceHistory | null>(null);
  const [error, setError] = useState('');
  useEffect(() => { attendanceApi.history(studentId).then(setH).catch((e) => setError(e.message || 'Could not load the history')); }, [studentId]);
  return (
    <Dialog variant="drawer" title={name} subtitle={h ? `${h.className ?? ''} · ${shortDate(h.from)} – ${shortDate(h.to)}` : 'Attendance history'} onClose={onClose}>
      {error ? <ErrorState message={error} /> : !h ? <SkeletonRows rows={8} height={22} label="Loading history" /> : (
        <div className="layout" style={{ gap: 14 }}>
          <div className="summary-strip">
            <div className={h.percent >= 75 ? 'ok' : 'due'}><span>Attended</span><strong>{h.percent}%</strong></div>
            <div><span>Present</span><strong>{h.present}</strong></div>
            <div><span>Late</span><strong>{h.late}</strong></div>
            <div><span>Absent</span><strong>{h.absent}</strong></div>
            <div><span>Leave</span><strong>{h.leave}</strong></div>
            {h.halfDay > 0 && <div><span>Half day</span><strong>{h.halfDay}</strong></div>}
          </div>
          {h.changes.length > 0 && (
            <section className="layout" style={{ gap: 6 }}>
              <h4 style={{ margin: 0 }}>Changes</h4>
              <ul className="change-list">
                {h.changes.map((c, i) => (
                  <li key={i}>
                    <strong>{shortDate(c.date)}</strong>: {c.oldStatus ? ATT[c.oldStatus].label : 'not marked'}{c.oldReason ? ` (${reasonLabel(c.oldReason)})` : ''} → {ATT[c.newStatus].label}{c.newReason ? ` (${reasonLabel(c.newReason)})` : ''}
                    <div className="muted small">{c.changedByName ?? 'Someone'} · {stamp(c.changedAt)}{c.afterWindow ? ' · after the register locked' : ''}{c.note ? ` · “${c.note}”` : ''}</div>
                  </li>
                ))}
              </ul>
            </section>
          )}
          <section className="layout" style={{ gap: 6 }}>
            <h4 style={{ margin: 0 }}>Day by day</h4>
            {h.days.length === 0 ? <p className="muted" style={{ margin: 0 }}>No attendance marked in this period.</p> : (
              <ul className="day-list">
                {h.days.map((d) => (
                  <li key={d.date}>
                    <span className="nowrap">{shortDate(d.date)}</span>
                    <span className={`att-chip ${ATT[d.status].cls}`}>{ATT[d.status].label}{d.arrivedAt ? ` ${timeLabel(d.arrivedAt)}` : ''}</span>
                    <span className="muted small">{[d.reasonLabel, d.remarks, d.markedByName && `by ${d.markedByName}`].filter(Boolean).join(' · ')}</span>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>
      )}
    </Dialog>
  );
}

/** The principal or admin corrects a mark (any past school day); the reason is kept in the history. */
export function CorrectDialog({ row, date, onClose, onDone }: { row: ClassAttendanceRow; date: string; onClose: () => void; onDone: () => void }) {
  const [status, setStatus] = useState<AttendanceStatus>(row.status ?? 'PRESENT');
  const [reason, setReason] = useState<AbsenceReason | null>(row.absenceReason ?? null);
  const [arrivedAt, setArrivedAt] = useState(row.arrivedAt?.slice(0, 5) ?? '');
  const [why, setWhy] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const away = status === 'ABSENT' || status === 'LEAVE' || status === 'HALF_DAY';
  async function save() {
    setBusy(true);
    setError('');
    try {
      await attendanceApi.correct({ studentId: row.studentId, date, status, absenceReason: away ? reason : null,
        arrivedAt: status === 'LATE' && arrivedAt ? `${arrivedAt}:00` : null, remarks: row.remarks ?? undefined, reason: why.trim() });
      onDone();
    } catch (e: any) {
      setError(e.message || 'Could not save');
      setBusy(false);
    }
  }
  return (
    <Dialog size="sm" title={`Correct ${row.studentName}`} subtitle={`${shortDate(date)} · now ${row.status ? ATT[row.status].label : 'not marked'}`} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || why.trim().length < 5 || status === row.status && reason === (row.absenceReason ?? null)} onClick={save}>{busy ? 'Saving…' : 'Save correction'}</button>
      </>}>
      <div className="chips" role="radiogroup" aria-label="Mark">
        {ATT_ORDER.map((s) => (
          <button key={s} type="button" role="radio" aria-checked={status === s} className={`chip ${status === s ? 'on' : ''}`} onClick={() => setStatus(s)}>{ATT[s].label}</button>
        ))}
      </div>
      {away && (
        <div className="chips" role="radiogroup" aria-label="Reason">
          {REASONS.map((r) => (
            <button key={r.value} type="button" role="radio" aria-checked={reason === r.value} className={`chip small ${reason === r.value ? 'on' : ''}`} onClick={() => setReason(reason === r.value ? null : r.value)}>{r.label}</button>
          ))}
        </div>
      )}
      {status === 'LATE' && <label className="field">Arrived at<input type="time" value={arrivedAt} min="06:00" max="18:00" onChange={(e) => setArrivedAt(e.target.value)} /></label>}
      <label className="field">Why are you correcting it?
        <textarea rows={2} maxLength={300} value={why} onChange={(e) => setWhy(e.target.value)} placeholder="e.g. Parent showed the doctor's note; child was at the school trip" />
        <span className="help">Kept in the child’s attendance history with your name.</span>
      </label>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}

/** A class's month: one row per child, one column per day, with each child's attendance. */
export function ClassMonthView({ schoolId }: { schoolId: string }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classId, setClassId] = useState(() => sessionStorage.getItem('mgps-att-class') || '');
  const [month, setMonth] = useState(monthNow());
  const [data, setData] = useState<ClassMonth | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [historyFor, setHistoryFor] = useState<{ id: string; name: string } | null>(null);

  useEffect(() => {
    fetchVisibleClasses(schoolId).then((list) => {
      setClasses(list);
      setClassId((c) => (c && list.some((x: any) => x.classId === c) ? c : list[0]?.classId ?? ''));
    }).catch((e) => setError(e.message || 'Could not load classes'));
  }, [schoolId]);

  useEffect(() => {
    if (!classId) return;
    setData(null);
    setError('');
    attendanceApi.month(schoolId, classId, month).then(setData).catch((e) => setError(e.message || 'Could not load the month'));
  }, [schoolId, classId, month, attempt]);

  const today = (() => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); })();
  const days = useMemo(() => (data?.days ?? []).filter((d) => d.date <= today || !d.open), [data, today]);
  const watch = (data?.rows ?? []).filter((r) => r.absentRun >= 3 || (r.marked >= 5 && r.percent < 75));

  /** The month register as a spreadsheet: one row per child, one column per day, totals first. */
  function exportCsv() {
    if (!data) return;
    const cell = (v: unknown) => { const t = String(v ?? ''); return /[",\n]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t; };
    const className = classes.find((c) => c.classId === classId)?.name ?? data.className ?? '';
    const head = ['Child', 'Adm. no', 'Attendance %', 'Present', 'Late', 'Half day', 'Absent', 'Leave',
      ...days.map((d) => new Date(`${d.date}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }))];
    const body = data.rows.map((r) => [r.name, r.admissionNumber ?? '', r.marked ? r.percent : '', r.present, r.late, r.halfDay, r.absent, r.leave,
      ...days.map((d) => (d.open ? (r.marks[d.date] ? ATT[r.marks[d.date]].short : '') : 'Closed'))]);
    const key = ['Key: ' + ATT_ORDER.map((st) => `${ATT[st].short} = ${ATT[st].label}`).join(', ')];
    const csv = '\ufeff' + [[`${className} attendance, ${monthLabel(month)}`], head, ...body, [], key].map((r) => r.map(cell).join(',')).join('\n');
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }));
    const a = document.createElement('a');
    a.href = url; a.download = `${className}_attendance_${month}.csv`.replace(/\s+/g, '_');
    a.click();
    URL.revokeObjectURL(url);
  }

  return (
    <div className="layout" style={{ gap: 12 }}>
      <section className="card reg-toolbar month-toolbar">
        <label className="field" style={{ minWidth: 200 }}>Class
          <select value={classId} onChange={(e) => { setClassId(e.target.value); sessionStorage.setItem('mgps-att-class', e.target.value); }}>
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
        </label>
        <div className="month-nav" style={{ margin: 0 }}>
          <button type="button" className="icon-button" aria-label="Previous month" onClick={() => setMonth((m) => shiftMonth(m, -1))}><ChevronLeft size={18} /></button>
          <strong>{monthLabel(month)}</strong>
          <button type="button" className="icon-button" aria-label="Next month" disabled={month >= monthNow()} onClick={() => setMonth((m) => shiftMonth(m, 1))}><ChevronRight size={18} /></button>
        </div>
        <div className="actions" style={{ margin: 0, gap: 8 }}>
          <button type="button" className="secondary small" disabled={!data || data.rows.length === 0} onClick={exportCsv}><FileSpreadsheet size={14} aria-hidden /> Excel</button>
          <button type="button" className="secondary small hide-narrow" onClick={() => window.print()}><Printer size={14} aria-hidden /> Print</button>
        </div>
      </section>
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : !data ? <section className="card"><SkeletonRows rows={8} height={22} label="Loading the month" /></section> : (
        <>
          <div className="summary-strip">
            <div className={data.classPercent >= 75 ? 'ok' : 'due'}><span>Class attendance</span><strong>{data.rows.some((r) => r.marked) ? `${data.classPercent}%` : '—'}</strong></div>
            <div><span>School days so far</span><strong>{data.schoolDays}</strong></div>
            <div><span>Children</span><strong>{data.rows.length}</strong></div>
          </div>
          {watch.length > 0 && (
            <p className="note" style={{ margin: 0 }}><AlertTriangle size={15} aria-hidden style={{ verticalAlign: -2 }} /> Worth a call: {watch.map((r) => `${r.name} (${r.absentRun >= 3 ? `absent ${r.absentRun} days running` : `${r.percent}%`})`).join(', ')}.</p>
          )}
          <div className="month-grid-wrap">
            <table className="month-grid keep-table">
              <thead>
                <tr>
                  <th className="mg-name">Child</th>
                  <th className="num mg-sum" title="Attendance this month">%</th><th className="num mg-sum" title="Days absent">A</th><th className="num mg-sum mg-last" title="Days late">LT</th>
                  {days.map((d) => <th key={d.date} className={d.open ? '' : 'off'} title={d.closedReason ?? undefined}>{Number(d.date.slice(8))}<span>{new Date(`${d.date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'narrow' })}</span></th>)}
                </tr>
              </thead>
              <tbody>
                {data.rows.map((r) => (
                  <tr key={r.studentId}>
                    <th className="mg-name"><button type="button" className="link-button" onClick={() => setHistoryFor({ id: r.studentId, name: r.name })}>{r.name}</button></th>
                    <td className={`num mg-pct mg-sum ${pctClass(r.percent, r.marked)}`}>{r.marked ? r.percent : '—'}</td>
                    <td className="num mg-sum">{r.absent || ''}</td>
                    <td className="num mg-sum mg-last">{r.late || ''}</td>
                    {days.map((d) => {
                      const m = r.marks[d.date];
                      return <td key={d.date} className={!d.open ? 'off' : m ? ATT[m].cls : 'none'} title={m ? ATT[m].label : d.open ? 'Not marked' : d.closedReason ?? 'Closed'}>{m ? ATT[m].short : ''}</td>;
                    })}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="legend">
            {ATT_ORDER.map((s) => <span key={s}><i className={`cal-key ${ATT[s].cls}`} />{ATT[s].short} {ATT[s].label}</span>)}
            <span><i className="cal-key closed" />School closed</span>
          </div>
        </>
      )}
      {historyFor && <ChildHistoryDrawer studentId={historyFor.id} name={historyFor.name} onClose={() => setHistoryFor(null)} />}
    </div>
  );
}
