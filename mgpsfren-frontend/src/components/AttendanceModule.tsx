import { useEffect, useMemo, useState } from 'react';
import {
  fetchVisibleClasses,
  fetchClassAttendance,
  saveClassAttendance,
  type AttendanceStatus,
  type ClassAttendanceRow
} from '../api';

const STATUSES: { value: AttendanceStatus; label: string; short: string }[] = [
  { value: 'PRESENT', label: 'Present', short: 'P' },
  { value: 'ABSENT', label: 'Absent', short: 'A' },
  { value: 'LEAVE', label: 'Leave', short: 'L' }
];

function todayIso(): string {
  const now = new Date();
  const offset = now.getTimezoneOffset() * 60000;
  return new Date(now.getTime() - offset).toISOString().slice(0, 10);
}

type Draft = Record<string, { status: AttendanceStatus | null; remarks: string }>;

export default function AttendanceModule({ schoolId, canMark = true }: { schoolId: string; canMark?: boolean }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classId, setClassId] = useState('');
  const [date, setDate] = useState(todayIso());
  const [rows, setRows] = useState<ClassAttendanceRow[]>([]);
  const [draft, setDraft] = useState<Draft>({});
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchVisibleClasses(schoolId)
      .then((list) => {
        setClasses(list);
        if (list.length > 0) setClassId((current) => current || list[0].classId);
      })
      .catch((err) => setError(err.message || 'Could not load classes'));
  }, [schoolId]);

  useEffect(() => {
    if (!classId || !date) return;
    setLoading(true);
    setMessage(null);
    setError(null);
    fetchClassAttendance(schoolId, classId, date)
      .then((sheet) => {
        setRows(sheet.rows);
        const next: Draft = {};
        sheet.rows.forEach((row) => {
          next[row.studentId] = { status: row.status ?? null, remarks: row.remarks ?? '' };
        });
        setDraft(next);
      })
      .catch((err) => setError(err.message || 'Could not load attendance'))
      .finally(() => setLoading(false));
  }, [schoolId, classId, date]);

  const counts = useMemo(() => {
    const values = Object.values(draft);
    return {
      present: values.filter((v) => v.status === 'PRESENT').length,
      absent: values.filter((v) => v.status === 'ABSENT').length,
      leave: values.filter((v) => v.status === 'LEAVE').length,
      unmarked: values.filter((v) => !v.status).length
    };
  }, [draft]);

  const isFuture = date > todayIso();
  const locked = isFuture || !canMark;

  function setStatus(studentId: string, status: AttendanceStatus) {
    setDraft((d) => ({ ...d, [studentId]: { ...d[studentId], status } }));
  }

  function setRemarks(studentId: string, remarks: string) {
    setDraft((d) => ({ ...d, [studentId]: { ...d[studentId], remarks } }));
  }

  function markAllPresent() {
    setDraft((d) => {
      const next: Draft = { ...d };
      rows.forEach((row) => {
        next[row.studentId] = { ...next[row.studentId], status: 'PRESENT' };
      });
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
      setError('Mark at least one student before saving.');
      return;
    }
    setSaving(true);
    setError(null);
    setMessage(null);
    try {
      const sheet = await saveClassAttendance({ schoolId, classId, attendanceDate: date, entries });
      setRows(sheet.rows);
      setMessage(`Saved attendance for ${entries.length} student${entries.length === 1 ? '' : 's'}.`);
    } catch (err: any) {
      setError(err.message || 'Could not save attendance');
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Attendance</p>
          <h2>{canMark ? 'Daily class register' : 'Class attendance (view only)'}</h2>
        </div>
        <span className="badge">{date}</span>
      </div>

      <div className="form-grid" style={{ marginBottom: 20 }}>
        <label>Class
          <select value={classId} onChange={(e) => setClassId(e.target.value)}>
            {classes.length === 0 && <option value="">No classes yet</option>}
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
        </label>
        <label>Date
          <input type="date" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
        </label>
      </div>

      <div className="stats-grid attendance-stats" style={{ marginBottom: 20 }}>
        <div className="stat"><span>Present</span><strong className="stat-value">{counts.present}</strong></div>
        <div className="stat"><span>Absent</span><strong className="stat-value">{counts.absent}</strong></div>
        <div className="stat"><span>Leave</span><strong className="stat-value">{counts.leave}</strong></div>
        <div className="stat"><span>Not marked</span><strong className="stat-value">{counts.unmarked}</strong></div>
      </div>

      {error && <p className="error-text">{error}</p>}
      {message && <p className="hint">{message}</p>}

      {loading ? (
        <p className="hint">Loading register…</p>
      ) : rows.length === 0 ? (
        <div className="empty-state">
          <strong>No students in this class.</strong>
          <p>Admit students and assign them to this class in Student Management.</p>
        </div>
      ) : (
        <>
          {canMark ? (
            <div className="actions" style={{ marginBottom: 12 }}>
              <button type="button" className="secondary" onClick={markAllPresent} disabled={isFuture}>Mark all present</button>
            </div>
          ) : (
            <p className="hint" style={{ marginBottom: 12 }}>Attendance is taken by class teachers. You can review it here.</p>
          )}
          <div className="table-wrap">
            <table className="module-table">
              <thead>
                <tr>
                  <th>Student</th>
                  <th>Section</th>
                  <th>Status</th>
                  <th>Remarks</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => {
                  const current = draft[row.studentId];
                  return (
                    <tr key={row.studentId}>
                      <td>
                        <strong>{row.studentName}</strong>
                        {row.admissionNumber && <div className="hint">{row.admissionNumber}</div>}
                      </td>
                      <td>{row.sectionName ?? '-'}</td>
                      <td>
                        <div className="attendance-toggle" role="radiogroup" aria-label={`Attendance for ${row.studentName}`}>
                          {STATUSES.map((s) => (
                            <button
                              key={s.value}
                              type="button"
                              role="radio"
                              aria-checked={current?.status === s.value}
                              title={s.label}
                              disabled={locked}
                              className={`attendance-choice ${s.value.toLowerCase()} ${current?.status === s.value ? 'selected' : ''}`}
                              onClick={() => setStatus(row.studentId, s.value)}
                            >
                              {s.short}
                            </button>
                          ))}
                        </div>
                      </td>
                      <td>
                        <input
                          value={current?.remarks ?? ''}
                          placeholder="Optional"
                          disabled={locked}
                          onChange={(e) => setRemarks(row.studentId, e.target.value)}
                        />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {canMark && (
            <button type="button" className="primary" style={{ marginTop: 20 }} onClick={handleSave} disabled={saving || isFuture}>
              {saving ? 'Saving…' : 'Save attendance'}
            </button>
          )}
        </>
      )}
    </section>
  );
}
