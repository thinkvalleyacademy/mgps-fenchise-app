import { useEffect, useState } from 'react';
import {
  fetchMyChildren,
  fetchChildAttendance,
  fetchChildFees,
  fetchChildProgress,
  type ChildRef,
  type PortalAttendance,
  type PortalProgress
} from '../api';

type Tab = 'attendance' | 'fees' | 'progress';

function isoDate(d: Date): string {
  const offset = d.getTimezoneOffset() * 60000;
  return new Date(d.getTime() - offset).toISOString().slice(0, 10);
}

function currentMonth(): string {
  return isoDate(new Date()).slice(0, 7);
}

function monthRange(month: string): { from: string; to: string } {
  const [y, m] = month.split('-').map(Number);
  const from = isoDate(new Date(y, m - 1, 1));
  const lastDay = isoDate(new Date(y, m, 0));
  const today = isoDate(new Date());
  return { from, to: lastDay > today ? today : lastDay };
}

function money(value: unknown): string {
  const n = Number(value ?? 0);
  return `₹${n.toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;
}

const STATUS_LABEL: Record<string, string> = { PRESENT: 'Present', ABSENT: 'Absent', LEAVE: 'Leave' };

export default function ParentPortalModule() {
  const [children, setChildren] = useState<ChildRef[] | null>(null);
  const [childId, setChildId] = useState('');
  const [tab, setTab] = useState<Tab>('attendance');
  const [month, setMonth] = useState(currentMonth());
  const [attendance, setAttendance] = useState<PortalAttendance | null>(null);
  const [fees, setFees] = useState<any[]>([]);
  const [progress, setProgress] = useState<PortalProgress[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    fetchMyChildren()
      .then(list => {
        setChildren(list);
        if (list.length > 0) setChildId(list[0].studentId);
      })
      .catch(err => {
        setChildren([]);
        setError(err instanceof Error ? err.message : 'Could not load your children');
      });
  }, []);

  useEffect(() => {
    if (!childId) return;
    setLoading(true);
    setError('');
    const load = async () => {
      if (tab === 'attendance') {
        const { from, to } = monthRange(month);
        setAttendance(await fetchChildAttendance(childId, from, to));
      } else if (tab === 'fees') {
        setFees(await fetchChildFees(childId));
      } else {
        setProgress(await fetchChildProgress(childId));
      }
    };
    load()
      .catch(err => setError(err instanceof Error ? err.message : 'Could not load details'))
      .finally(() => setLoading(false));
  }, [childId, tab, month]);

  if (children === null) {
    return <section className="module-panel"><p className="muted">Loading…</p></section>;
  }

  if (children.length === 0) {
    return (
      <section className="module-panel">
        <p className="section-label">My Child</p>
        {error && <p className="error-text">{error}</p>}
        <div className="empty-state">
          <strong>No child is linked to your account yet</strong>
          <p>Please ask the school office to link your child to your login.</p>
        </div>
      </section>
    );
  }

  const child = children.find(c => c.studentId === childId);
  const totalOutstanding = fees.reduce((sum, f) => sum + Number(f.outstandingBalance ?? 0), 0);

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">My Child</p>
          <h2>{child?.studentName ?? 'My Child'}</h2>
          <p className="muted">
            {child?.className ? `Class ${child.className}` : ''}
            {child?.admissionNumber ? ` · Admission ${child.admissionNumber}` : ''}
          </p>
        </div>
        {children.length > 1 && (
          <label>
            Child
            <select value={childId} onChange={e => setChildId(e.target.value)}>
              {children.map(c => (
                <option key={c.studentId} value={c.studentId}>{c.studentName}</option>
              ))}
            </select>
          </label>
        )}
      </div>

      <div className="tabs" role="tablist">
        {(['attendance', 'fees', 'progress'] as Tab[]).map(t => (
          <button key={t} type="button" className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>
            {t === 'attendance' ? 'Attendance' : t === 'fees' ? 'Fees' : 'Progress'}
          </button>
        ))}
      </div>

      {error && <p className="error-text">{error}</p>}
      {loading && <p className="muted">Loading…</p>}

      {!loading && tab === 'attendance' && attendance && (
        <div>
          <label>
            Month
            <input type="month" value={month} max={currentMonth()} onChange={e => e.target.value && setMonth(e.target.value)} />
          </label>
          <div className="stats-grid attendance-stats">
            <div className="stat"><span>Present</span><strong className="stat-value">{attendance.presentDays}</strong></div>
            <div className="stat"><span>Absent</span><strong className="stat-value">{attendance.absentDays}</strong></div>
            <div className="stat"><span>Leave</span><strong className="stat-value">{attendance.leaveDays}</strong></div>
            <div className="stat"><span>Attendance</span><strong className="stat-value">{attendance.attendancePercent}%</strong></div>
          </div>
          {attendance.days.length === 0 ? (
            <p className="muted">No attendance marked for this month yet.</p>
          ) : (
            <div className="table-wrap"><table className="module-table">
              <thead><tr><th>Date</th><th>Status</th><th>Remarks</th></tr></thead>
              <tbody>
                {attendance.days.map(d => (
                  <tr key={d.date}>
                    <td>{new Date(d.date + 'T00:00:00').toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })}</td>
                    <td><span className="badge">{STATUS_LABEL[d.status] ?? d.status}</span></td>
                    <td>{d.remarks ?? ''}</td>
                  </tr>
                ))}
              </tbody>
            </table></div>
          )}
        </div>
      )}

      {!loading && tab === 'fees' && (
        <div>
          <p><strong>Total outstanding:</strong> {money(totalOutstanding)}</p>
          {fees.length === 0 ? (
            <p className="muted">No fees assigned.</p>
          ) : (
            <div className="table-wrap"><table className="module-table">
              <thead><tr><th>Fee</th><th>Due</th><th>Paid</th><th>Fine</th><th>Outstanding</th><th>Status</th></tr></thead>
              <tbody>
                {fees.map(f => (
                  <tr key={f.id}>
                    <td>{f.feeCategoryName}{f.recurrenceType === 'MONTHLY' ? ' (monthly)' : ''}</td>
                    <td>{money(f.totalDueTillDate ?? f.amountDue)}</td>
                    <td>{money(f.amountPaid)}</td>
                    <td>{money(f.fineAccrued)}</td>
                    <td>{money(f.outstandingBalance)}</td>
                    <td><span className={`status-pill ${String(f.status ?? '').toLowerCase()}`}>{f.status}</span></td>
                  </tr>
                ))}
              </tbody>
            </table></div>
          )}
        </div>
      )}

      {!loading && tab === 'progress' && (
        <div>
          {progress.length === 0 ? (
            <p className="muted">No progress reports or results published yet.</p>
          ) : (
            progress.map(p => (
              <div key={p.examId} className="card" style={{ marginBottom: 12 }}>
                <h3>{p.examName}{p.examDate ? ` · ${new Date(p.examDate + 'T00:00:00').toLocaleDateString('en-IN')}` : ''}</h3>
                {p.marksObtained != null && (
                  <p><strong>Marks:</strong> {p.marksObtained}{p.maxMarks != null ? ` / ${p.maxMarks}` : ''}{p.grade ? ` · Grade ${p.grade}` : ''}</p>
                )}
                {p.ratings.length > 0 && (
                  <div className="table-wrap"><table className="module-table">
                    <thead><tr><th>Skill area</th><th>Rating</th></tr></thead>
                    <tbody>
                      {p.ratings.map(r => (
                        <tr key={r.skillArea}><td>{r.skillArea}</td><td>{r.rating}</td></tr>
                      ))}
                    </tbody>
                  </table></div>
                )}
                {p.overallRemarks && <p><strong>Teacher's remarks:</strong> {p.overallRemarks}</p>}
              </div>
            ))
          )}
        </div>
      )}
    </section>
  );
}
