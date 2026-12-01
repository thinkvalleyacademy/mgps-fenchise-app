import { useEffect, useState } from 'react';
import { fetchFranchiseReport, type FranchiseReport } from '../api';
import type { SchoolSummary } from '../types';

function money(value: number | null | undefined): string {
  return `₹${Number(value ?? 0).toLocaleString('en-IN', { maximumFractionDigits: 0 })}`;
}

/** Super admin home: live numbers from every school's database instead of plan capacities. */
export default function FranchiseDashboard({ schools, onOpenReports }: { schools: SchoolSummary[]; onOpenReports: () => void }) {
  const [report, setReport] = useState<FranchiseReport | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchFranchiseReport()
      .then(setReport)
      .catch((err) => setError(err instanceof Error ? err.message : 'Could not load franchise numbers'));
  }, []);

  const active = schools.filter((s) => s.status === 'ACTIVE').length;
  const suspended = schools.filter((s) => s.status === 'SUSPENDED').length;
  const inactive = schools.filter((s) => s.status === 'INACTIVE').length;
  const lowAttendance = report?.rows.filter((r) => r.attendancePercent30d != null && r.attendancePercent30d < 75) ?? [];
  const failing = report?.rows.filter((r) => r.error) ?? [];
  const topDues = [...(report?.rows ?? [])].filter((r) => !r.error).sort((a, b) => b.feeOutstanding - a.feeOutstanding).slice(0, 5);

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Dashboard</p>
          <h2>Franchise at a glance</h2>
        </div>
        <button className="secondary small" onClick={onOpenReports}>Open reports</button>
      </div>

      <div className="stats-grid attendance-stats">
        <div className="stat"><span>Schools</span><strong className="stat-value">{schools.length}</strong></div>
        <div className="stat"><span>Active / suspended / inactive</span><strong className="stat-value">{active} / {suspended} / {inactive}</strong></div>
        <div className="stat"><span>Children enrolled</span><strong className="stat-value">{report ? report.activeStudents.toLocaleString('en-IN') : '…'}</strong></div>
        <div className="stat"><span>Fees collected (this year)</span><strong className="stat-value">{report ? money(report.feeCollected) : '…'}</strong></div>
        <div className="stat"><span>Fees outstanding</span><strong className="stat-value">{report ? money(report.feeOutstanding) : '…'}</strong></div>
      </div>

      {error && <p className="error-text">{error}</p>}

      {failing.length > 0 && (
        <p className="error-text">Couldn't read data for: {failing.map((r) => r.schoolName).join(', ')}. Check those school databases.</p>
      )}

      {report && (
        <div className="module-card-grid" style={{ marginTop: 18 }}>
          <article className="module-card">
            <h4>Highest dues</h4>
            {topDues.length === 0 ? <p>No outstanding fees.</p> : (
              <ul style={{ margin: 0, paddingLeft: 18 }}>
                {topDues.map((r) => <li key={r.schoolId}>{r.schoolName}: {money(r.feeOutstanding)}</li>)}
              </ul>
            )}
          </article>
          <article className="module-card">
            <h4>Attendance below 75% (last 30 days)</h4>
            {lowAttendance.length === 0 ? <p>Every school with marked attendance is at 75% or above.</p> : (
              <ul style={{ margin: 0, paddingLeft: 18 }}>
                {lowAttendance.map((r) => <li key={r.schoolId}>{r.schoolName}: {r.attendancePercent30d}%</li>)}
              </ul>
            )}
          </article>
        </div>
      )}

      {report && report.rows.length > 0 && (
        <div className="table-wrap" style={{ marginTop: 20 }}>
          <table className="module-table">
            <thead>
              <tr><th>School</th><th>City</th><th>Status</th><th>Plan</th><th>Children</th><th>Collected</th><th>Outstanding</th><th>Attendance (30d)</th></tr>
            </thead>
            <tbody>
              {report.rows.map((r) => (
                <tr key={r.schoolId}>
                  <td>{r.schoolName}</td>
                  <td>{r.city ?? ''}</td>
                  <td><span className={`status-pill ${(r.status ?? '').toLowerCase()}`}>{r.status}</span></td>
                  <td>{r.planName ?? '—'}</td>
                  <td>{r.error ? '—' : r.activeStudents}</td>
                  <td>{r.error ? '—' : money(r.feeCollected)}</td>
                  <td>{r.error ? '—' : money(r.feeOutstanding)}</td>
                  <td>{r.error ? <span className="error-text">unavailable</span> : r.attendancePercent30d != null ? `${r.attendancePercent30d}%` : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
