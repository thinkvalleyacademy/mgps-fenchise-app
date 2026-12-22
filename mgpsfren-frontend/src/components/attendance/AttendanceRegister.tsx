import { useEffect, useMemo, useState } from 'react';
import { ChevronLeft, ChevronRight, Search, CheckCheck, Save, CalendarOff, Lock, History, MessageCircle, Pencil, BellRing } from 'lucide-react';
import {
  fetchVisibleClasses,
  fetchClassAttendance,
  saveClassAttendance,
  attendanceApi,
  type AbsenceReason,
  type AttendanceStatus,
  type ClassAttendanceRow,
  type ClassAttendanceSheet
} from '../../api';
import { ATT, ATT_ORDER, REASONS, reasonLabel, timeLabel } from './status';
import { ChildHistoryDrawer, CorrectDialog } from './AttendanceHistory';
import { LeaveBadge, LeaveDecisionDialog } from './LeaveRequests';
import { SegmentedBar, Legend } from '../ui/charts';
import { SkeletonRows } from '../ui/States';
import { initials } from '../AppNav';

const nameInitials = (name: string) => { const p = name.trim().split(/\s+/); return initials(p[0], p.length > 1 ? p[p.length - 1] : ''); };

const COLORS = { present: 'var(--good)', late: 'var(--late)', absent: 'var(--critical)', leave: 'var(--warning)', unmarked: 'var(--border-strong)' };
const needsReason = (st: AttendanceStatus | null) => st === 'ABSENT' || st === 'LEAVE' || st === 'HALF_DAY';
const nowTime = () => { const d = new Date(); return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };
const hhmm = (t?: string | null) => (t ? t.slice(0, 5) : '');
const shortDate = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });
const clock = (iso?: string | null) => (iso ? new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' }) : '');

export function todayIso(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

function shiftDay(iso: string, days: number): string {
  const d = new Date(`${iso}T00:00:00`);
  d.setDate(d.getDate() + days);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

const longDate = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

type DraftRow = { status: AttendanceStatus | null; remarks: string; reason: AbsenceReason | null; arrivedAt: string };
type Draft = Record<string, DraftRow>;
type Filter = 'all' | 'unmarked' | 'ABSENT' | 'LEAVE' | 'LATE';

/** The daily register: pick a class and day, tap Present / Absent / Leave per child, save. */
export default function AttendanceRegister({ schoolId, canMark, canDecideLeave = false, onLeaveChanged }: {
  schoolId: string; canMark: boolean; canDecideLeave?: boolean; onLeaveChanged?: () => void;
}) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classesLoaded, setClassesLoaded] = useState(false);
  const [classId, setClassId] = useState(() => sessionStorage.getItem('mgps-att-class') || '');
  const [date, setDate] = useState(todayIso());
  const [rows, setRows] = useState<ClassAttendanceRow[]>([]);
  const [draft, setDraft] = useState<Draft>({});
  const [filter, setFilter] = useState<Filter>('all');
  const [query, setQuery] = useState('');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchVisibleClasses(schoolId)
      .then((list) => {
        setClasses(list);
        setClassId((current) => (current && list.some((c: any) => c.classId === current) ? current : list[0]?.classId ?? ''));
      })
      .catch((err) => setError(err.message || 'Could not load classes'))
      .finally(() => setClassesLoaded(true));
  }, [schoolId]);

  useEffect(() => { if (classId) sessionStorage.setItem('mgps-att-class', classId); }, [classId]);

  const [closedReason, setClosedReason] = useState<string | null>(null);
  const [sheet, setSheet] = useState<ClassAttendanceSheet | null>(null);
  const [historyFor, setHistoryFor] = useState<ClassAttendanceRow | null>(null);
  const [correcting, setCorrecting] = useState<ClassAttendanceRow | null>(null);
  const [reviewing, setReviewing] = useState<ClassAttendanceRow | null>(null);
  const [reload, setReload] = useState(0);

  function loadSheet(next: ClassAttendanceSheet) {
    setSheet(next);
    setRows(next.rows);
    const d: Draft = {};
    next.rows.forEach((row) => {
      // Approved leave fills in Leave for a child not yet marked; the teacher still saves the register.
      const onLeave = !row.status && row.leave?.status === 'APPROVED' && canMark && next.editable !== false && !next.closed;
      d[row.studentId] = onLeave
        ? { status: 'LEAVE', remarks: '', reason: row.leave!.reason, arrivedAt: '' }
        : { status: row.status ?? null, remarks: row.remarks ?? '', reason: row.absenceReason ?? null, arrivedAt: hhmm(row.arrivedAt) };
    });
    setDraft(d);
  }

  useEffect(() => {
    if (!classId || !date) return;
    setLoading(true);
    setMessage(null);
    setError(null);
    fetchClassAttendance(schoolId, classId, date)
      .then((sh) => { setClosedReason(sh.closed ? (sh.closedReason || 'Closed') : null); loadSheet(sh); })
      .catch((err) => setError(err.message || 'Could not load attendance'))
      .finally(() => setLoading(false));
  }, [schoolId, classId, date, reload]);

  const counts = useMemo(() => {
    const values = Object.values(draft);
    return {
      present: values.filter((v) => v.status === 'PRESENT' || v.status === 'HALF_DAY').length,
      late: values.filter((v) => v.status === 'LATE').length,
      absent: values.filter((v) => v.status === 'ABSENT').length,
      leave: values.filter((v) => v.status === 'LEAVE').length,
      unmarked: values.filter((v) => !v.status).length,
      total: values.length
    };
  }, [draft]);

  const changed = useMemo(() => rows.filter((r) => {
    const d = draft[r.studentId];
    return d && ((d.status ?? null) !== (r.status ?? null) || (d.remarks ?? '') !== (r.remarks ?? '')
      || (needsReason(d.status) && (d.reason ?? null) !== (r.absenceReason ?? null)) || (d.status === 'LATE' && d.arrivedAt !== hhmm(r.arrivedAt)));
  }).length, [rows, draft]);

  const today = todayIso();
  const isFuture = date > today;
  const closed = closedReason != null;
  const windowOpen = sheet?.editable ?? true;
  const locked = isFuture || !canMark || closed || !windowOpen;
  const canCorrect = !!sheet?.canCorrect && !isFuture && !closed;
  const savedBefore = rows.some((r) => r.status);
  const followUp = rows.filter((r) => r.status === 'ABSENT' || r.status === 'LATE');

  const visible = rows.filter((r) => {
    const st = draft[r.studentId]?.status ?? null;
    if (filter === 'unmarked' && st) return false;
    if ((filter === 'ABSENT' || filter === 'LEAVE' || filter === 'LATE') && st !== filter) return false;
    const q = query.trim().toLowerCase();
    return !q || r.studentName.toLowerCase().includes(q) || (r.admissionNumber ?? '').toLowerCase().includes(q);
  });

  function setStatus(studentId: string, status: AttendanceStatus) {
    setMessage(null);
    setDraft((d) => {
      const cur = d[studentId];
      const arrivedAt = status === 'LATE' && !cur.arrivedAt && date === today ? nowTime() : cur.arrivedAt;
      return { ...d, [studentId]: { ...cur, status, arrivedAt } };
    });
  }

  function patch(studentId: string, p: Partial<DraftRow>) {
    setMessage(null);
    setDraft((d) => ({ ...d, [studentId]: { ...d[studentId], ...p } }));
  }

  function markRestPresent() {
    setMessage(null);
    setDraft((d) => {
      const next: Draft = { ...d };
      rows.forEach((row) => { if (!next[row.studentId]?.status) next[row.studentId] = { ...next[row.studentId], status: 'PRESENT' }; });
      return next;
    });
  }

  async function handleSave() {
    const entries = rows
      .filter((row) => draft[row.studentId]?.status)
      .map((row) => {
        const d = draft[row.studentId];
        return {
          studentId: row.studentId,
          status: d.status as AttendanceStatus,
          remarks: d.remarks || undefined,
          absenceReason: needsReason(d.status) ? d.reason : null,
          arrivedAt: d.status === 'LATE' && d.arrivedAt ? `${d.arrivedAt}:00` : null
        };
      });
    if (entries.length === 0) {
      setError('Mark at least one child before saving.');
      return;
    }
    setSaving(true);
    setError(null);
    setMessage(null);
    try {
      const saved = await saveClassAttendance({ schoolId, classId, attendanceDate: date, entries });
      loadSheet(saved);
      setMessage(`Saved · ${entries.length} of ${rows.length} children marked.`);
    } catch (err: any) {
      setError(err.message || 'Could not save attendance');
    } finally {
      setSaving(false);
    }
  }

  const filterChips: { id: Filter; label: string; n?: number }[] = [
    { id: 'all', label: 'Everyone', n: counts.total },
    { id: 'unmarked', label: 'Not marked', n: counts.unmarked },
    { id: 'ABSENT', label: 'Absent', n: counts.absent },
    { id: 'LATE', label: 'Late', n: counts.late },
    { id: 'LEAVE', label: 'On leave', n: counts.leave }
  ];
  const untilLabel = sheet?.editableUntil ? shortDate(sheet.editableUntil) : '';

  return (
    <div className="layout" style={{ gap: 16 }}>
      <section className="card reg-toolbar">
        <label className="field" style={{ minWidth: 200 }}>Class
          <select value={classId} onChange={(e) => setClassId(e.target.value)}>
            {classes.length === 0 && <option value="">{classesLoaded ? 'No classes yet' : 'Loading classes…'}</option>}
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
        </label>
        <div className="field">
          <span>Day</span>
          <div className="date-nav">
            <button type="button" className="icon-button" aria-label="Previous day" onClick={() => setDate((d) => shiftDay(d, -1))}><ChevronLeft size={18} /></button>
            <input type="date" value={date} max={today} onChange={(e) => e.target.value && setDate(e.target.value)} aria-label="Date" />
            <button type="button" className="icon-button" aria-label="Next day" disabled={date >= today} onClick={() => setDate((d) => shiftDay(d, 1))}><ChevronRight size={18} /></button>
            {date !== today && <button type="button" className="secondary" onClick={() => setDate(today)}>Today</button>}
          </div>
        </div>
        <div className="reg-day">
          <strong>{longDate(date)}</strong>
          <span className="muted">{loading ? 'Loading…' : closed ? `School closed · ${closedReason}` : !windowOpen && !isFuture ? 'Locked' : savedBefore ? `Taken · teachers can change it until ${untilLabel}` : 'Not taken yet'}</span>
        </div>
      </section>

      {!classesLoaded || (loading && rows.length === 0) ? (
        <section className="card"><SkeletonRows rows={6} label="Loading register" /></section>
      ) : closed ? (
        <section className="card closed-day" role="status">
          <CalendarOff size={22} aria-hidden />
          <div>
            <strong>School closed · {closedReason}</strong>
            <span className="muted">No register is taken on {longDate(date)}. The school calendar sets weekly days off, holidays and breaks.</span>
          </div>
        </section>
      ) : (<>
      <section className="card reg-progress">
        <div className="reg-progress-head">
          <div>
            <strong className="reg-count">{counts.total - counts.unmarked} of {counts.total}</strong>
            <span className="muted"> children marked</span>
          </div>
          <Legend items={[
            { name: `Present ${counts.present}`, color: COLORS.present },
            ...(counts.late ? [{ name: `Late ${counts.late}`, color: COLORS.late }] : []),
            { name: `Absent ${counts.absent}`, color: COLORS.absent },
            { name: `Leave ${counts.leave}`, color: COLORS.leave },
            { name: `Not marked ${counts.unmarked}`, color: COLORS.unmarked }
          ]} />
        </div>
        {counts.total > 0 && (
          <SegmentedBar segments={[
            { key: 'p', name: 'Present', value: counts.present, color: COLORS.present },
            { key: 't', name: 'Late', value: counts.late, color: COLORS.late },
            { key: 'a', name: 'Absent', value: counts.absent, color: COLORS.absent },
            { key: 'l', name: 'Leave', value: counts.leave, color: COLORS.leave, darkInk: true },
            { key: 'u', name: 'Not marked', value: counts.unmarked, color: COLORS.unmarked, darkInk: true }
          ]} />
        )}
      </section>

      {!canMark && <p className="note info" style={{ margin: 0 }}>Class teachers take attendance. You can review it here{canCorrect ? ', and correct a mark with “Correct” (your reason is kept in the record)' : ''}.</p>}
      {canMark && !windowOpen && !isFuture && !closed && (
        <p className="note reg-locked" style={{ margin: 0 }}><Lock size={15} aria-hidden /> This register is locked. Teachers can change a register for 3 days after the day. Ask the principal if a mark needs correcting.</p>
      )}
      {canMark && windowOpen && !isFuture && !closed && (
        <p className="muted small" style={{ margin: 0 }}>
          You can change this register until <strong>{untilLabel}</strong>. Parents of children marked absent or late get an app notice at {sheet?.noticeTime === '11:00' ? '11 am' : sheet?.noticeTime}{date === today ? ' (straight away if you save after that)' : ''}.
        </p>
      )}
      {isFuture && <p className="note" style={{ margin: 0 }}>This day hasn’t happened yet.</p>}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}

      <section className="card" style={{ padding: 0 }}>
        <div className="reg-filters">
          <div className="chips">
            {filterChips.map((f) => (
              <button key={f.id} type="button" className={`chip ${filter === f.id ? 'on' : ''}`} onClick={() => setFilter(f.id)}>
                {f.label}{f.n != null && <span className="chip-n">{f.n}</span>}
              </button>
            ))}
          </div>
          <label className="search-input" style={{ maxWidth: 280 }}>
            <Search size={16} aria-hidden />
            <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Find a child" aria-label="Find a child" />
          </label>
        </div>

        {loading ? (
          <p className="muted" style={{ padding: 20, margin: 0 }}>Loading register…</p>
        ) : rows.length === 0 ? (
          <div className="empty-state" style={{ margin: 20 }}>
            <strong>No children in this class.</strong>
            {canMark ? 'Ask the school office to add children to this class.' : 'Admit children and put them in this class from Student Management.'}
          </div>
        ) : visible.length === 0 ? (
          <p className="muted" style={{ padding: 20, margin: 0 }}>No one matches this filter.</p>
        ) : (
          <ul className="reg-list">
            {visible.map((row) => {
              const current = draft[row.studentId];
              const st = current?.status ?? null;
              const meta = [row.admissionNumber, row.sectionName].filter(Boolean).join(' · ');
              return (
                <li key={row.studentId} className={`reg-row ${st ? ATT[st].cls : 'unmarked'} ${locked && canCorrect ? 'with-correct' : ''}`}>
                  <span className="avatar" aria-hidden>{nameInitials(row.studentName)}</span>
                  <div className="reg-who">
                    <button type="button" className="reg-name" onClick={() => setHistoryFor(row)} title="Attendance history">
                      <strong>{row.studentName}</strong>
                    </button>
                    <span className="muted">
                      {meta}
                      {row.markedByName && <>{meta ? ' · ' : ''}{row.changed ? 'changed' : 'marked'} by {row.markedByName}{row.markedAt ? `, ${clock(row.markedAt)}` : ''}</>}
                    </span>
                    {row.leave && <LeaveBadge leave={row.leave} onReview={canDecideLeave ? () => setReviewing(row) : undefined} />}
                  </div>
                  <div className="att-toggle five" role="radiogroup" aria-label={`Attendance for ${row.studentName}`}>
                    {ATT_ORDER.map((value) => {
                      const s = ATT[value];
                      const Icon = s.icon;
                      return (
                        <button key={value} type="button" role="radio" aria-checked={st === value} disabled={locked}
                          className={`${s.cls} ${st === value ? 'on' : ''}`} onClick={() => setStatus(row.studentId, value)}>
                          <Icon size={15} aria-hidden /><span>{s.label}</span>
                        </button>
                      );
                    })}
                  </div>
                  {locked && canCorrect && (
                    <button type="button" className="link-button small reg-correct" onClick={() => setCorrecting(row)}><Pencil size={13} aria-hidden /> Correct</button>
                  )}
                  {st && locked && (current.reason || current.remarks || (st === 'LATE' && current.arrivedAt)) && (
                    <p className="reg-detail muted small" style={{ margin: 0 }}>
                      {[st === 'LATE' && current.arrivedAt ? `Arrived ${timeLabel(current.arrivedAt)}` : null, reasonLabel(current.reason), current.remarks].filter(Boolean).join(' · ')}
                    </p>
                  )}
                  {st && !locked && (needsReason(st) || st === 'LATE' || current?.remarks) && (
                    <div className="reg-detail">
                      {needsReason(st) && (
                        <div className="chips reason-chips" role="radiogroup" aria-label={`Reason for ${row.studentName}`}>
                          {REASONS.map((r) => (
                            <button key={r.value} type="button" role="radio" aria-checked={current.reason === r.value} disabled={locked}
                              className={`chip small ${current.reason === r.value ? 'on' : ''}`} onClick={() => patch(row.studentId, { reason: current.reason === r.value ? null : r.value })}>
                              {r.label}
                            </button>
                          ))}
                        </div>
                      )}
                      {st === 'LATE' && (
                        <label className="reg-time">Arrived at
                          <input type="time" value={current.arrivedAt} min="06:00" max="18:00" disabled={locked} onChange={(e) => patch(row.studentId, { arrivedAt: e.target.value })} />
                        </label>
                      )}
                      <input className="reg-note" value={current?.remarks ?? ''} disabled={locked} maxLength={300}
                        placeholder={st === 'LEAVE' ? 'Note (optional)' : st === 'LATE' ? 'Note (optional), e.g. came with grandfather' : 'Note for the record (optional)'}
                        onChange={(e) => patch(row.studentId, { remarks: e.target.value })} aria-label={`Note for ${row.studentName}`} />
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </section>

      {followUp.length > 0 && !closed && (
        <FollowUp rows={followUp} date={date} today={today} noticeTime={sheet?.noticeTime} onContacted={() => setReload((n) => n + 1)} />
      )}

      </>)}

      {reviewing?.leave && (
        <LeaveDecisionDialog request={{ ...reviewing.leave, studentName: reviewing.studentName }} onClose={() => setReviewing(null)}
          onDone={(m) => { setReviewing(null); setMessage(m); setReload((n) => n + 1); onLeaveChanged?.(); }} />
      )}
      {historyFor && <ChildHistoryDrawer studentId={historyFor.studentId} name={historyFor.studentName} onClose={() => setHistoryFor(null)} />}
      {correcting && (
        <CorrectDialog row={correcting} date={date} onClose={() => setCorrecting(null)}
          onDone={() => { setCorrecting(null); setMessage(null); setReload((n) => n + 1); }} />
      )}

      {canMark && windowOpen && rows.length > 0 && !isFuture && !closed && (
        <div className="save-bar">
          <span className="save-bar-msg">
            {message ? <span className="amount-ok">{message}</span>
              : changed > 0 ? <><strong>{changed}</strong> unsaved change{changed === 1 ? '' : 's'}{counts.unmarked > 0 && <> · {counts.unmarked} not marked</>}</>
              : counts.unmarked > 0 ? <>{counts.unmarked} not marked yet</> : <span className="muted">All saved</span>}
          </span>
          {counts.unmarked > 0 && (
            <button type="button" className="secondary" onClick={markRestPresent}><CheckCheck size={16} aria-hidden /> Mark the rest present</button>
          )}
          <button type="button" className="primary" onClick={handleSave} disabled={saving || (changed === 0 && savedBefore)}>
            <Save size={16} aria-hidden /> {saving ? 'Saving…' : 'Save attendance'}
          </button>
        </div>
      )}
    </div>
  );
}

/** Absent and late children after the register is saved: the app notice, and a ready WhatsApp message to the parent. */
function FollowUp({ rows, date, today, noticeTime, onContacted }: {
  rows: ClassAttendanceRow[]; date: string; today: string; noticeTime?: string; onContacted: () => void;
}) {
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  async function whatsapp(row: ClassAttendanceRow) {
    // Open the tab now (a tab opened after a network call is often blocked), then point it at WhatsApp.
    const tab = window.open('', '_blank');
    setBusy(row.studentId);
    setError(null);
    try {
      const r = await attendanceApi.whatsapp(row.studentId, date);
      if (tab) tab.location.href = r.link; else window.location.href = r.link;
      onContacted();
    } catch (e: any) {
      tab?.close();
      setError(e.message || 'Could not prepare the message');
    } finally {
      setBusy(null);
    }
  }
  const beforeNotice = date === today && noticeTime != null && new Date().toTimeString().slice(0, 5) < noticeTime;
  return (
    <section className="card layout follow-up" style={{ gap: 8 }}>
      <h3 style={{ margin: 0 }}><BellRing size={16} aria-hidden style={{ verticalAlign: -2 }} /> Tell parents</h3>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      <ul className="follow-list">
        {rows.map((r) => (
          <li key={r.studentId}>
            <span style={{ minWidth: 0 }}>
              <strong>{r.studentName}</strong> <span className={`status-pill ${r.status === 'ABSENT' ? 'due' : 'pending'}`}>{ATT[r.status!].label}{r.status === 'LATE' && r.arrivedAt ? ` ${timeLabel(r.arrivedAt)}` : ''}</span>
              <br />
              <span className="muted small">
                {r.absenceReason ? `${reasonLabel(r.absenceReason)} · ` : ''}
                {r.parentNotified ? 'App notice sent' : beforeNotice ? `App notice at ${noticeTime === '11:00' ? '11 am' : noticeTime}` : date === today ? 'No parent app login linked' : 'No app notice (past day)'}
                {r.parentContactedAt ? ` · WhatsApp opened ${clock(r.parentContactedAt)}` : ''}
              </span>
            </span>
            <button type="button" className="secondary small" disabled={busy === r.studentId} onClick={() => whatsapp(r)}>
              <MessageCircle size={15} aria-hidden /> {r.parentContactedAt ? 'Again' : 'WhatsApp'}
            </button>
          </li>
        ))}
      </ul>
      <p className="muted small" style={{ margin: 0 }}><History size={13} aria-hidden style={{ verticalAlign: -2 }} /> Tap a child’s name to see their attendance history.</p>
    </section>
  );
}
