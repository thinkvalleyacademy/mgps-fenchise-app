import { SkeletonRows } from './ui/States';
import { useEffect, useMemo, useState } from 'react';
import {
  applyStaffLeave,
  calendarApi,
  decideStaffLeave,
  fetchSchoolLeaves,
  fetchStaff,
  fetchStaffRegister,
  markStaffAttendance,
  type SchoolLeaveRow,
  type StaffAttendanceStatus,
  type StaffRegisterRow
} from '../api';

function todayIso(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

const STAFF_STATUSES: { value: StaffAttendanceStatus; label: string; short: string; css: string }[] = [
  { value: 'PRESENT', label: 'Present', short: 'P', css: 'present' },
  { value: 'ABSENT', label: 'Absent', short: 'A', css: 'absent' },
  { value: 'HALF_DAY', label: 'Half day', short: 'H', css: 'leave' },
  { value: 'ON_LEAVE', label: 'On leave', short: 'L', css: 'leave' }
];

/** Daily staff register: the school office marks every staff member for a date. */
export function StaffAttendanceRegister({ schoolId }: { schoolId: string }) {
  const [date, setDate] = useState(todayIso());
  const [rows, setRows] = useState<StaffRegisterRow[]>([]);
  const [draft, setDraft] = useState<Record<string, { status: StaffAttendanceStatus | null; remarks: string }>>({});
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [closedReason, setClosedReason] = useState<string | null>(null);

  useEffect(() => {
    setLoading(true);
    setMessage(null);
    setError(null);
    setClosedReason(null);
    calendarApi.day(schoolId, date).then((d) => setClosedReason(d.open ? null : (d.reason || 'Closed'))).catch(() => setClosedReason(null));
    fetchStaffRegister(schoolId, date)
      .then((list) => {
        setRows(list);
        const next: typeof draft = {};
        list.forEach((r) => { next[r.staffId] = { status: r.status, remarks: r.remarks ?? '' }; });
        setDraft(next);
      })
      .catch((err) => setError(err.message || 'Could not load the staff register'))
      .finally(() => setLoading(false));
  }, [schoolId, date]);

  const counts = useMemo(() => {
    const values = Object.values(draft);
    const count = (s: StaffAttendanceStatus) => values.filter((v) => v.status === s).length;
    return { present: count('PRESENT'), absent: count('ABSENT'), half: count('HALF_DAY'), leave: count('ON_LEAVE'), unmarked: values.filter((v) => !v.status).length };
  }, [draft]);

  const isFuture = date > todayIso();

  async function save() {
    const changed = rows.filter((r) => {
      const d = draft[r.staffId];
      return d?.status && (d.status !== r.status || (d.remarks ?? '') !== (r.remarks ?? ''));
    });
    if (changed.length === 0) {
      setMessage('Nothing to save.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      for (const r of changed) {
        const d = draft[r.staffId];
        await markStaffAttendance(r.staffId, { attendanceDate: date, status: d.status!, remarks: d.remarks || undefined });
      }
      setRows((current) => current.map((r) => (draft[r.staffId]?.status ? { ...r, status: draft[r.staffId].status, remarks: draft[r.staffId].remarks } : r)));
      setMessage(`Saved attendance for ${changed.length} staff member${changed.length === 1 ? '' : 's'}.`);
    } catch (err: any) {
      setError(err.message || 'Could not save attendance');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div>
      <div className="form-grid" style={{ marginBottom: 16 }}>
        <label>Date
          <input type="date" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
        </label>
      </div>
      {!loading && !closedReason && rows.length > 0 && <div className="stats-grid attendance-stats" style={{ marginBottom: 16 }}>
        <div className="stat"><span>Present</span><strong className="stat-value">{counts.present}</strong></div>
        <div className="stat"><span>Absent</span><strong className="stat-value">{counts.absent}</strong></div>
        <div className="stat"><span>Half day / Leave</span><strong className="stat-value">{counts.half + counts.leave}</strong></div>
        <div className="stat"><span>Not marked</span><strong className="stat-value">{counts.unmarked}</strong></div>
      </div>}
      {error && <p className="error-text">{error}</p>}
      {message && <p className="hint">{message}</p>}
      {closedReason && !loading ? (
        <section className="card closed-day" role="status">
          <div>
            <strong>School closed · {closedReason}</strong>
            <span className="muted">No staff register is taken on a closed day. Weekly days off, holidays and breaks come from the School calendar.</span>
          </div>
        </section>
      ) : loading ? <SkeletonRows rows={5} label="Loading register" /> : rows.length === 0 ? (
        <div className="empty-state"><strong>No staff yet.</strong><p>Onboard staff in the Directory tab first.</p></div>
      ) : (
        <>
          <div className="actions" style={{ marginBottom: 12 }}>
            <button type="button" className="secondary" disabled={isFuture}
              onClick={() => setDraft((d) => Object.fromEntries(Object.entries(d).map(([k, v]) => [k, { ...v, status: v.status ?? 'PRESENT' }])))}>
              Mark unmarked as present
            </button>
          </div>
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Staff</th><th>Designation</th><th>Status</th><th>Remarks</th></tr></thead>
              <tbody>
                {rows.map((r) => {
                  const d = draft[r.staffId];
                  return (
                    <tr key={r.staffId}>
                      <td><strong>{r.name}</strong>{r.employeeCode && <div className="hint">{r.employeeCode}</div>}</td>
                      <td>{r.designation ?? '-'}</td>
                      <td>
                        <div className="attendance-toggle" role="radiogroup" aria-label={`Attendance for ${r.name}`}>
                          {STAFF_STATUSES.map((s) => (
                            <button key={s.value} type="button" role="radio" title={s.label} disabled={isFuture}
                              aria-checked={d?.status === s.value}
                              className={`attendance-choice ${s.css} ${d?.status === s.value ? 'selected' : ''}`}
                              onClick={() => setDraft((cur) => ({ ...cur, [r.staffId]: { ...cur[r.staffId], status: s.value } }))}>
                              {s.short}
                            </button>
                          ))}
                        </div>
                      </td>
                      <td>
                        <input value={d?.remarks ?? ''} placeholder="Optional" disabled={isFuture}
                          onChange={(e) => setDraft((cur) => ({ ...cur, [r.staffId]: { ...cur[r.staffId], remarks: e.target.value } }))} />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <button type="button" className="primary" style={{ marginTop: 16 }} onClick={save} disabled={saving || isFuture}>
            {saving ? 'Saving…' : 'Save staff attendance'}
          </button>
        </>
      )}
    </div>
  );
}

const LEAVE_TYPES = ['CASUAL', 'SICK', 'EARNED', 'UNPAID', 'OTHER'];

/** Record leave requests for staff and approve / reject them. */
export function StaffLeavePanel({ schoolId, approverName }: { schoolId: string; approverName: string }) {
  const [rows, setRows] = useState<SchoolLeaveRow[]>([]);
  const [staff, setStaff] = useState<any[]>([]);
  const [filter, setFilter] = useState('PENDING');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ staffId: '', leaveType: 'CASUAL', startDate: todayIso(), endDate: todayIso(), reason: '' });

  function load() {
    setLoading(true);
    setError(null);
    fetchSchoolLeaves(schoolId, filter || undefined)
      .then(setRows)
      .catch((err) => setError(err.message || 'Could not load leave applications'))
      .finally(() => setLoading(false));
  }

  useEffect(load, [schoolId, filter]);
  useEffect(() => { fetchStaff(schoolId).then(setStaff).catch(() => setStaff([])); }, [schoolId]);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (!form.staffId) { setError('Choose the staff member.'); return; }
    if (form.endDate < form.startDate) { setError('End date is before the start date.'); return; }
    try {
      await applyStaffLeave(form.staffId, { schoolId, ...form });
      setShowForm(false);
      setForm({ staffId: '', leaveType: 'CASUAL', startDate: todayIso(), endDate: todayIso(), reason: '' });
      setFilter('PENDING');
      load();
    } catch (err: any) {
      setError(err.message || 'Could not save the leave request');
    }
  }

  async function decide(leaveId: string, decision: 'approve' | 'reject') {
    const remarks = decision === 'reject' ? window.prompt('Reason for rejecting (optional)') ?? undefined : undefined;
    try {
      await decideStaffLeave(leaveId, decision, { approvedBy: approverName, remarks });
      load();
    } catch (err: any) {
      setError(err.message || 'Could not update the leave request');
    }
  }

  const days = (a: string, b: string) => Math.round((new Date(b).getTime() - new Date(a).getTime()) / 86400000) + 1;

  return (
    <div>
      <div className="actions" style={{ marginBottom: 16, justifyContent: 'space-between' }}>
        <label style={{ minWidth: 200 }}>Show
          <select value={filter} onChange={(e) => setFilter(e.target.value)}>
            <option value="PENDING">Pending</option>
            <option value="APPROVED">Approved</option>
            <option value="REJECTED">Rejected</option>
            <option value="">All</option>
          </select>
        </label>
        <button type="button" className="primary small" onClick={() => setShowForm((v) => !v)}>{showForm ? 'Cancel' : 'Record leave request'}</button>
      </div>

      {showForm && (
        <form onSubmit={submit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>Staff member
              <select value={form.staffId} onChange={(e) => setForm({ ...form, staffId: e.target.value })} required>
                <option value="">Select…</option>
                {staff.map((s) => <option key={s.staffId} value={s.staffId}>{s.firstName} {s.lastName} ({s.designation})</option>)}
              </select>
            </label>
            <label>Leave type
              <select value={form.leaveType} onChange={(e) => setForm({ ...form, leaveType: e.target.value })}>
                {LEAVE_TYPES.map((t) => <option key={t} value={t}>{t.charAt(0) + t.slice(1).toLowerCase()}</option>)}
              </select>
            </label>
            <label>From <input type="date" value={form.startDate} onChange={(e) => setForm({ ...form, startDate: e.target.value })} required /></label>
            <label>To <input type="date" value={form.endDate} onChange={(e) => setForm({ ...form, endDate: e.target.value })} required /></label>
            <label className="full">Reason <input value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} placeholder="e.g. Family function" required /></label>
          </div>
          <div className="actions" style={{ marginTop: 12 }}><button type="submit" className="primary">Save request</button></div>
        </form>
      )}

      {error && <p className="error-text">{error}</p>}
      {loading ? <SkeletonRows rows={4} /> : rows.length === 0 ? (
        <div className="empty-state"><strong>No {filter ? filter.toLowerCase() : ''} leave requests.</strong></div>
      ) : (
        <div className="table-wrap">
          <table className="module-table">
            <thead><tr><th>Staff</th><th>Type</th><th>Dates</th><th>Reason</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              {rows.map(({ leave, staffName, designation }) => (
                <tr key={leave.leaveId}>
                  <td><strong>{staffName}</strong>{designation && <div className="hint">{designation}</div>}</td>
                  <td>{leave.leaveType}</td>
                  <td>{leave.startDate} → {leave.endDate}<div className="hint">{days(leave.startDate, leave.endDate)} day(s)</div></td>
                  <td>{leave.reason ?? '-'}{leave.remarks && <div className="hint">Note: {leave.remarks}</div>}</td>
                  <td><span className={`status-pill ${leave.status === 'APPROVED' ? 'active' : leave.status === 'REJECTED' ? 'locked' : 'inactive'}`}>{leave.status}</span>
                    {leave.approvedBy && <div className="hint">by {leave.approvedBy}</div>}</td>
                  <td>
                    {leave.status === 'PENDING' ? (
                      <>
                        <button type="button" className="secondary small" onClick={() => decide(leave.leaveId, 'approve')}>Approve</button>
                        <button type="button" className="secondary small error-text" style={{ marginLeft: 6 }} onClick={() => decide(leave.leaveId, 'reject')}>Reject</button>
                      </>
                    ) : '-'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
