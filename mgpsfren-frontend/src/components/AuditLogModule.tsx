import { useEffect, useState } from 'react';
import { fetchAuditLogs, type AuditLogEntry } from '../api';
import type { SchoolSummary } from '../types';

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

function summarize(details?: string | null): string {
  if (!details) return '';
  try {
    const obj = JSON.parse(details);
    return Object.entries(obj).map(([k, v]) => `${k}: ${typeof v === 'object' ? JSON.stringify(v) : v}`).join(', ');
  } catch {
    return details;
  }
}

export default function AuditLogModule({ schools }: { schools: SchoolSummary[] }) {
  const [schoolId, setSchoolId] = useState('');
  const [action, setAction] = useState('');
  const [logs, setLogs] = useState<AuditLogEntry[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function load() {
    setLoading(true);
    setError(null);
    try {
      setLogs(await fetchAuditLogs({ schoolId: schoolId || undefined, action: action || undefined, limit: 200 }));
    } catch (e: any) {
      setError(e.message || 'Could not load audit logs');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => { load(); }, [schoolId]);

  const schoolName = (id?: string | null) => (id ? schools.find((s) => s.schoolId === id)?.name ?? 'Unknown school' : 'Platform');

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Audit Logs</p>
          <h2>System activity tracking</h2>
        </div>
        <span className="badge">{logs.length} events</span>
      </div>

      <form className="actions" style={{ marginBottom: 20, flexWrap: 'wrap' }} onSubmit={(e) => { e.preventDefault(); load(); }}>
        <select className="secondary" style={{ minWidth: 200 }} value={schoolId} onChange={(e) => setSchoolId(e.target.value)}>
          <option value="">All schools</option>
          {schools.map((s) => <option key={s.schoolId} value={s.schoolId}>{s.name}</option>)}
        </select>
        <input className="secondary" style={{ flex: 1, minWidth: 180 }} placeholder="Action starts with, e.g. USER_" value={action} onChange={(e) => setAction(e.target.value)} />
        <button type="submit" className="primary">Filter</button>
      </form>

      {error && <p className="error-text">{error}</p>}

      <div className="table-wrap">
        <table className="module-table">
          <thead>
            <tr><th>Time</th><th>User</th><th>School</th><th>Action</th><th>Details</th></tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={5} className="hint">Loading…</td></tr>
            ) : logs.length === 0 ? (
              <tr><td colSpan={5}><div className="empty-state" style={{ border: 'none', background: 'transparent' }}><strong>No activity found</strong><p>Try another school or clear the action filter.</p></div></td></tr>
            ) : logs.map((log) => (
              <tr key={log.id}>
                <td>{formatTime(log.createdAt)}</td>
                <td>{log.actorEmail ?? 'System'}</td>
                <td>{schoolName(log.schoolId)}</td>
                <td><span className="badge">{log.action}</span></td>
                <td className="hint">{[log.entityType, summarize(log.details)].filter(Boolean).join(' · ')}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
