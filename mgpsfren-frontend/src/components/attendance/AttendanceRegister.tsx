import { useEffect, useMemo, useState } from 'react';
import { Check, ChevronLeft, ChevronRight, Clock, Search, X, CheckCheck, Save, CalendarOff } from 'lucide-react';
import {
  fetchVisibleClasses,
  fetchClassAttendance,
  saveClassAttendance,
  type AttendanceStatus,
  type ClassAttendanceRow
} from '../../api';
import { SegmentedBar, Legend } from '../ui/charts';
import { SkeletonRows } from '../ui/States';
import { initials } from '../AppNav';

const nameInitials = (name: string) => { const p = name.trim().split(/\s+/); return initials(p[0], p.length > 1 ? p[p.length - 1] : ''); };

const STATUSES: { value: AttendanceStatus; label: string; icon: typeof Check }[] = [
  { value: 'PRESENT', label: 'Present', icon: Check },
  { value: 'ABSENT', label: 'Absent', icon: X },
  { value: 'LEAVE', label: 'Leave', icon: Clock }
];

const COLORS = { present: 'var(--good)', absent: 'var(--critical)', leave: 'var(--warning)', unmarked: 'var(--border-strong)' };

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

type Draft = Record<string, { status: AttendanceStatus | null; remarks: string }>;
type Filter = 'all' | 'unmarked' | 'ABSENT' | 'LEAVE';

/** The daily register: pick a class and day, tap Present / Absent / Leave per child, save. */
export default function AttendanceRegister({ schoolId, canMark }: { schoolId: string; canMark: boolean }) {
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

  function loadSheet(sheetRows: ClassAttendanceRow[]) {
    setRows(sheetRows);
    const next: Draft = {};
    sheetRows.forEach((row) => { next[row.studentId] = { status: row.status ?? null, remarks: row.remarks ?? '' }; });
    setDraft(next);
  }

  useEffect(() => {
    if (!classId || !date) return;
    setLoading(true);
    setMessage(null);
    setError(null);
    fetchClassAttendance(schoolId, classId, date)
      .then((sheet) => { setClosedReason(sheet.closed ? (sheet.closedReason || 'Closed') : null); loadSheet(sheet.rows); })
      .catch((err) => setError(err.message || 'Could not load attendance'))
      .finally(() => setLoading(false));
  }, [schoolId, classId, date]);

  const counts = useMemo(() => {
    const values = Object.values(draft);
    return {
      present: values.filter((v) => v.status === 'PRESENT').length,
      absent: values.filter((v) => v.status === 'ABSENT').length,
      leave: values.filter((v) => v.status === 'LEAVE').length,
      unmarked: values.filter((v) => !v.status).length,
      total: values.length
    };
  }, [draft]);

  const changed = useMemo(() => rows.filter((r) => {
    const d = draft[r.studentId];
    return d && ((d.status ?? null) !== (r.status ?? null) || (d.remarks ?? '') !== (r.remarks ?? ''));
  }).length, [rows, draft]);

  const today = todayIso();
  const isFuture = date > today;
  const closed = closedReason != null;
  const locked = isFuture || !canMark || closed;
  const savedBefore = rows.some((r) => r.status);

  const visible = rows.filter((r) => {
    const st = draft[r.studentId]?.status ?? null;
    if (filter === 'unmarked' && st) return false;
    if ((filter === 'ABSENT' || filter === 'LEAVE') && st !== filter) return false;
    const q = query.trim().toLowerCase();
    return !q || r.studentName.toLowerCase().includes(q) || (r.admissionNumber ?? '').toLowerCase().includes(q);
  });

  function setStatus(studentId: string, status: AttendanceStatus) {
    setMessage(null);
    setDraft((d) => ({ ...d, [studentId]: { ...d[studentId], status } }));
  }

  function setRemarks(studentId: string, remarks: string) {
    setDraft((d) => ({ ...d, [studentId]: { ...d[studentId], remarks } }));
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
      .map((row) => ({
        studentId: row.studentId,
        status: draft[row.studentId].status as AttendanceStatus,
        remarks: draft[row.studentId].remarks || undefined
      }));
    if (entries.length === 0) {
      setError('Mark at least one child before saving.');
      return;
    }
    setSaving(true);
    setError(null);
    setMessage(null);
    try {
      const sheet = await saveClassAttendance({ schoolId, classId, attendanceDate: date, entries });
      loadSheet(sheet.rows);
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
    { id: 'LEAVE', label: 'On leave', n: counts.leave }
  ];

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
          <span className="muted">{loading ? 'Loading…' : closed ? `School closed · ${closedReason}` : savedBefore ? 'Register already taken — you can correct it' : 'Not taken yet'}</span>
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
            { name: `Absent ${counts.absent}`, color: COLORS.absent },
            { name: `Leave ${counts.leave}`, color: COLORS.leave },
            { name: `Not marked ${counts.unmarked}`, color: COLORS.unmarked }
          ]} />
        </div>
        {counts.total > 0 && (
          <SegmentedBar segments={[
            { key: 'p', name: 'Present', value: counts.present, color: COLORS.present },
            { key: 'a', name: 'Absent', value: counts.absent, color: COLORS.absent },
            { key: 'l', name: 'Leave', value: counts.leave, color: COLORS.leave, darkInk: true },
            { key: 'u', name: 'Not marked', value: counts.unmarked, color: COLORS.unmarked, darkInk: true }
          ]} />
        )}
      </section>

      {!canMark && <p className="note info" style={{ margin: 0 }}>Class teachers take attendance. You can review it here.</p>}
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
              const showNote = st === 'ABSENT' || st === 'LEAVE' || !!current?.remarks;
              return (
                <li key={row.studentId} className={`reg-row ${st ? st.toLowerCase() : 'unmarked'}`}>
                  <span className="avatar" aria-hidden>{nameInitials(row.studentName)}</span>
                  <div className="reg-who">
                    <strong>{row.studentName}</strong>
                    <span className="muted">{[row.admissionNumber, row.sectionName].filter(Boolean).join(' · ')}</span>
                  </div>
                  <div className="att-toggle" role="radiogroup" aria-label={`Attendance for ${row.studentName}`}>
                    {STATUSES.map((s) => {
                      const Icon = s.icon;
                      return (
                        <button key={s.value} type="button" role="radio" aria-checked={st === s.value} disabled={locked}
                          className={`${s.value.toLowerCase()} ${st === s.value ? 'on' : ''}`} onClick={() => setStatus(row.studentId, s.value)}>
                          <Icon size={15} aria-hidden /><span>{s.label}</span>
                        </button>
                      );
                    })}
                  </div>
                  {showNote && (
                    <input className="reg-note" value={current?.remarks ?? ''} disabled={locked}
                      placeholder={st === 'LEAVE' ? 'Reason for leave (optional)' : 'Note for the record (optional)'}
                      onChange={(e) => setRemarks(row.studentId, e.target.value)} aria-label={`Note for ${row.studentName}`} />
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </section>

      </>)}

      {canMark && rows.length > 0 && !isFuture && !closed && (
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
