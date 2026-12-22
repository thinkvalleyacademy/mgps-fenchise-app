import { useEffect, useMemo, useState } from 'react';
import { FileSpreadsheet } from 'lucide-react';
import { fetchAuditLogs, type AuditLogEntry } from '../api';
import type { SchoolSummary } from '../types';
import { ErrorState, SkeletonRows } from './ui/States';

const PAGE = 100;

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' });
}

/** What happened, in words. Unknown codes fall back to a sentence-cased version of the code. */
const ACTION_LABEL: Record<string, string> = {
  SIGNED_IN: 'Signed in', SIGN_IN_FAILED: 'Sign-in failed',
  USER_CREATED: 'Login created', USER_UPDATED: 'Login details changed', USER_ROLES_CHANGED: 'Roles changed', USER_STATUS_CHANGED: 'Login status changed',
  USER_DELETED: 'Login deleted', PASSWORD_LINK_CREATED: 'Password link created', PASSWORD_SET_WITH_LINK: 'Password set with a link', PASSWORD_CHANGED: 'Password changed',
  STUDENT_DELETED: 'Child record deleted', STUDENTS_IMPORTED: 'Children imported', STUDENTS_BULK_MOVE: 'Children moved class', STUDENTS_BULK_MARK_LEFT: 'Children marked as left',
  ADMISSION_AGE_OVERRIDE: 'Admitted outside the age band', CONTACT_REVEALED: 'Parent phone shown', CONTACT_CHANGE_REQUESTED: 'Contact change requested',
  CONTACT_CHANGE_APPROVED: 'Contact change approved', CONTACT_CHANGE_REJECTED: 'Contact change turned down',
  FEE_COLLECTED: 'Fee collected', FEE_REFUNDED: 'Fee refunded', FEE_RECEIPT_CANCELLED: 'Receipt cancelled', FEE_UPI_REPORTED: 'UPI payment reported',
  FEE_UPI_VERIFIED: 'UPI payment verified', FEE_UPI_REJECTED: 'UPI payment rejected', FEE_DAY_CLOSED: 'Day book closed',
  FEE_PAYMENT_SETTINGS_CHANGED: 'Payment settings changed', FEE_SIBLING_DISCOUNT_APPLIED: 'Sibling discount applied',
  EXAM_STATUS_CHANGED: 'Exam status changed', EXAM_REOPENED: 'Exam reopened', CALENDAR_EVENT_ADDED: 'Calendar event added',
  ANNOUNCEMENT_DELETED: 'Notice deleted', ANNOUNCEMENT_EDITED: 'Notice edited', ANNOUNCEMENT_ARCHIVED: 'Notice archived',
  STAFF_LOGIN_LINKED: 'Staff linked to a login', STAFF_DOCUMENT_ADDED: 'Staff document added', STAFF_DOCUMENT_DELETED: 'Staff document deleted',
  SUPPORT_VIEW_STARTED: 'Support view started', SUPPORT_VIEW_ENDED: 'Support view ended'
};
export const actionLabel = (a: string) => ACTION_LABEL[a] ?? (a.charAt(0) + a.slice(1).toLowerCase().replace(/_/g, ' '));

/** Filters people use, each a set of action prefixes. */
const GROUPS: { id: string; label: string; match: (a: string) => boolean }[] = [
  { id: '', label: 'Everything', match: () => true },
  { id: 'signin', label: 'Sign-ins', match: (a) => a.startsWith('SIGN') || a.startsWith('PASSWORD') },
  { id: 'access', label: 'Logins and roles', match: (a) => a.startsWith('USER_') || a.startsWith('STAFF_LOGIN') || a.startsWith('SUPPORT_') },
  { id: 'fees', label: 'Fees and payments', match: (a) => a.startsWith('FEE_') },
  { id: 'deletes', label: 'Deletions', match: (a) => /DELETED|CANCELLED|MARK_LEFT|ARCHIVED/.test(a) },
  { id: 'settings', label: 'Settings', match: (a) => /SETTINGS|CALENDAR|REOPENED|STATUS_CHANGED|OVERRIDE/.test(a) },
  { id: 'children', label: 'Children and contacts', match: (a) => a.startsWith('STUDENT') || a.startsWith('CONTACT') || a.startsWith('ADMISSION') }
];

const DETAIL_LABEL: Record<string, string> = { ip: 'IP', reason: 'Reason', before: 'Before', after: 'After', rolesBefore: 'Roles before', rolesAfter: 'Roles after', amount: 'Amount', mode: 'Mode' };
const HIDDEN_KEYS = new Set(['schoolName', 'subscription']);

function details(raw?: string | null): { text: string; ip?: string } {
  if (!raw) return { text: '' };
  try {
    const obj = JSON.parse(raw) as Record<string, unknown>;
    const ip = typeof obj.ip === 'string' ? obj.ip : undefined;
    const parts = Object.entries(obj)
      .filter(([k, v]) => k !== 'ip' && !HIDDEN_KEYS.has(k) && v != null && v !== '' && !/^[0-9a-f-]{36}$/i.test(String(v)))
      .map(([k, v]) => `${DETAIL_LABEL[k] ?? k.replace(/([A-Z])/g, ' $1').toLowerCase()}: ${typeof v === 'object' ? JSON.stringify(v) : String(v).replace(/[[\]]/g, '')}`);
    return { text: parts.join(' · '), ip };
  } catch {
    return { text: raw };
  }
}

const isoDay = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);

export default function AuditLogModule({ schools }: { schools: SchoolSummary[] }) {
  const today = isoDay(new Date());
  const [schoolId, setSchoolId] = useState('');
  const [group, setGroup] = useState('');
  const [from, setFrom] = useState(isoDay(new Date(Date.now() - 30 * 86400000)));
  const [to, setTo] = useState(today);
  const [logs, setLogs] = useState<AuditLogEntry[] | null>(null);
  const [more, setMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function load(append = false) {
    setError(null);
    if (append) setLoadingMore(true); else setLogs(null);
    try {
      const before = append && logs?.length ? logs[logs.length - 1].createdAt : undefined;
      const page = await fetchAuditLogs({ schoolId: schoolId || undefined, from, to, before, limit: PAGE });
      setLogs((cur) => (append ? [...(cur ?? []), ...page] : page));
      setMore(page.length >= PAGE);
    } catch (e: any) {
      setError(e.message || 'Could not load the audit log');
      if (!append) setLogs([]);
    } finally {
      setLoadingMore(false);
    }
  }

  useEffect(() => { void load(); /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [schoolId, from, to]);

  const schoolName = (id?: string | null) => (id ? schools.find((s) => s.schoolId === id)?.name ?? 'A branch' : 'Head office');
  const match = GROUPS.find((g) => g.id === group)?.match ?? (() => true);
  const shown = useMemo(() => (logs ?? []).filter((l) => match(l.action)), [logs, group]); // eslint-disable-line react-hooks/exhaustive-deps

  function exportCsv() {
    const cell = (v: unknown) => { const t = String(v ?? ''); return /[",\n]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t; };
    const head = ['When', 'Who', 'Branch', 'What', 'Details', 'IP'];
    const rows = shown.map((l) => { const d = details(l.details); return [formatTime(l.createdAt), l.actorEmail ?? 'System', schoolName(l.schoolId), actionLabel(l.action), d.text, d.ip ?? '']; });
    const csv = '\ufeff' + [head, ...rows].map((r) => r.map(cell).join(',')).join('\n');
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }));
    const a = document.createElement('a'); a.href = url; a.download = `audit-log-${from}-to-${to}.csv`; a.click();
    URL.revokeObjectURL(url);
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Audit log</p>
          <h2>Who did what, and when</h2>
        </div>
        <button type="button" className="secondary small" disabled={!shown.length} onClick={exportCsv}><FileSpreadsheet size={15} aria-hidden /> Excel (CSV)</button>
      </div>

      <div className="audit-filters">
        <label className="field">Branch
          <select value={schoolId} onChange={(e) => setSchoolId(e.target.value)}>
            <option value="">All branches and head office</option>
            {schools.map((s) => <option key={s.schoolId} value={s.schoolId}>{s.name}</option>)}
          </select>
        </label>
        <label className="field">From<input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></label>
        <label className="field">To<input type="date" value={to} min={from} max={today} onChange={(e) => e.target.value && setTo(e.target.value)} /></label>
        <div className="field" style={{ gridColumn: '1 / -1' }}><span>Show</span>
          <div className="chips">{GROUPS.map((g) => <button key={g.id} type="button" className={`chip ${group === g.id ? 'on' : ''}`} onClick={() => setGroup(g.id)}>{g.label}</button>)}</div>
        </div>
      </div>

      {error && <ErrorState message={error} onRetry={() => void load()} />}

      {logs === null ? <SkeletonRows rows={8} label="Loading the audit log" /> : (
        <div className="table-wrap">
          <table className="module-table">
            <thead><tr><th>When</th><th>Who</th><th>Branch</th><th>What</th><th>Details</th></tr></thead>
            <tbody>
              {shown.length === 0 ? (
                <tr><td colSpan={5}><div className="empty-state" style={{ border: 'none', background: 'transparent' }}><strong>Nothing recorded</strong><p>Try a longer date range, another branch or “Everything”.</p></div></td></tr>
              ) : shown.map((log) => {
                const d = details(log.details);
                return (
                  <tr key={log.id}>
                    <td data-label="When" className="nowrap">{formatTime(log.createdAt)}</td>
                    <td data-label="Who">{log.actorEmail ?? 'System'}</td>
                    <td data-label="Branch">{schoolName(log.schoolId)}</td>
                    <td data-label="What"><span className={`status-pill ${/FAILED|DELETED|REJECTED|CANCELLED/.test(log.action) ? 'unpaid' : 'active'}`}>{actionLabel(log.action)}</span></td>
                    <td data-label="Details" className="hint">{d.text}{d.ip ? <span className="audit-ip">{d.text ? ' · ' : ''}IP {d.ip}</span> : null}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {logs && (
        <div className="actions" style={{ justifyContent: 'space-between', alignItems: 'center' }}>
          <span className="muted">{shown.length} shown{group ? ` of ${logs.length} loaded` : ''}</span>
          {more && <button type="button" className="secondary" disabled={loadingMore} onClick={() => void load(true)}>{loadingMore ? 'Loading…' : 'Load older entries'}</button>}
        </div>
      )}
    </section>
  );
}
