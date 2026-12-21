import { useEffect, useMemo, useState } from 'react';
import { deleteEnquiry, fetchEnquiries, updateEnquiry } from '../api';
import type { Enquiry, EnquiryStatus } from '../types';
import { enquiryCounts, enquiryStatus, isOpenEnquiry } from '../metrics';

const STATUSES: { value: EnquiryStatus; label: string; pill: string }[] = [
  { value: 'NEW', label: 'New', pill: 'pending' },
  { value: 'CONTACTED', label: 'Contacted', pill: 'inactive' },
  { value: 'VISIT_SCHEDULED', label: 'Visit scheduled', pill: 'inactive' },
  { value: 'ADMITTED', label: 'Admitted', pill: 'active' },
  { value: 'CLOSED', label: 'Closed', pill: 'locked' }
];
const labelOf = (s?: string) => STATUSES.find((x) => x.value === s)?.label ?? 'New';
const pillOf = (s?: string) => STATUSES.find((x) => x.value === s)?.pill ?? 'pending';

function formatWhen(value: string) {
  const d = new Date(value);
  return d.toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' });
}

/** Admission enquiries from mothersgoose.in, with simple follow-up tracking. */
export default function EnquiryModule({ readOnly = false }: { readOnly?: boolean }) {
  const [enquiries, setEnquiries] = useState<Enquiry[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<string>('OPEN');
  const [classFilter, setClassFilter] = useState('');
  const [selected, setSelected] = useState<Enquiry | null>(null);
  const [notes, setNotes] = useState('');
  const [saving, setSaving] = useState(false);

  async function load() {
    setLoading(true);
    try {
      setEnquiries(await fetchEnquiries());
      setError(null);
    } catch (err: any) {
      setError(err.message || 'Failed to load enquiries');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => { load(); }, []);

  const classes = useMemo(() => Array.from(new Set(enquiries.map((e) => e.studentClass).filter(Boolean))).sort(), [enquiries]);

  const counts = useMemo(() => enquiryCounts(enquiries), [enquiries]);

  const visible = useMemo(() => {
    const q = search.trim().toLowerCase();
    return enquiries.filter((e) => {
      const status = enquiryStatus(e);
      if (statusFilter === 'OPEN' && !isOpenEnquiry(e)) return false;
      if (statusFilter === 'FOLLOW_UP' && status !== 'CONTACTED' && status !== 'VISIT_SCHEDULED') return false;
      if (statusFilter !== 'OPEN' && statusFilter !== 'FOLLOW_UP' && statusFilter && status !== statusFilter) return false;
      if (classFilter && e.studentClass !== classFilter) return false;
      if (!q) return true;
      return [e.fullName, e.email, e.mobileNumber, e.query].some((v) => (v ?? '').toLowerCase().includes(q));
    });
  }, [enquiries, search, statusFilter, classFilter]);

  function open(e: Enquiry) {
    setSelected(e);
    setNotes(e.notes ?? '');
  }

  async function save(patch: { status?: string; notes?: string }) {
    if (!selected) return;
    setSaving(true);
    try {
      const updated = await updateEnquiry(selected.id, patch);
      setEnquiries((list) => list.map((e) => (e.id === updated.id ? updated : e)));
      setSelected(updated);
    } catch (err: any) {
      setError(err.message || 'Could not update the enquiry');
    } finally {
      setSaving(false);
    }
  }

  async function remove(e: Enquiry) {
    if (!window.confirm(`Delete the enquiry from ${e.fullName}? Use this only for spam or test entries.`)) return;
    try {
      await deleteEnquiry(e.id);
      setEnquiries((list) => list.filter((x) => x.id !== e.id));
      if (selected?.id === e.id) setSelected(null);
    } catch (err: any) {
      setError(err.message || 'Could not delete the enquiry');
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Enquiries</p>
          <h2>Admission enquiries from the website</h2>
        </div>
        <button type="button" className="secondary small" onClick={load} disabled={loading}>{loading ? 'Refreshing…' : 'Refresh'}</button>
      </div>

      {/* The four tiles always add up to the total: every enquiry is in exactly one of them. */}
      <p className="muted" style={{ margin: '0 0 8px' }}>{loading && enquiries.length === 0 ? 'Loading…' : `${counts.total} enquiries in all · ${counts.open} open`}</p>
      <div className="stats-grid attendance-stats" style={{ marginBottom: 20 }}>
        <button type="button" className="stat stat-button" onClick={() => setStatusFilter('NEW')}><span>New</span><strong className="stat-value">{counts.new}</strong></button>
        <button type="button" className="stat stat-button" onClick={() => setStatusFilter('FOLLOW_UP')}><span>In follow-up</span><strong className="stat-value">{counts.followUp}</strong></button>
        <button type="button" className="stat stat-button" onClick={() => setStatusFilter('ADMITTED')}><span>Admitted</span><strong className="stat-value">{counts.admitted}</strong></button>
        <button type="button" className="stat stat-button" onClick={() => setStatusFilter('CLOSED')}><span>Closed</span><strong className="stat-value">{counts.closed}</strong></button>
      </div>

      <div className="form-grid enquiry-filters" style={{ marginBottom: 16 }}>
        <label>Search
          <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Name, phone, email or question" />
        </label>
        <label>Status
          <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
            <option value="OPEN">Open (new + follow-up)</option>
            <option value="FOLLOW_UP">In follow-up (contacted + visit)</option>
            {STATUSES.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
            <option value="">All</option>
          </select>
        </label>
        <label>Class
          <select value={classFilter} onChange={(e) => setClassFilter(e.target.value)}>
            <option value="">All classes</option>
            {classes.map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
        </label>
      </div>

      {error && <p className="error-text">{error}</p>}

      {loading && enquiries.length === 0 ? <p className="hint">Loading enquiries…</p> : visible.length === 0 ? (
        <div className="empty-state"><strong>No enquiries match.</strong><p>Try “All” in the status filter.</p></div>
      ) : (
        <div className="table-wrap">
          <table className="module-table enquiry-table">
            <thead>
              <tr><th>Received</th><th>Parent</th><th>Contact</th><th>Class</th><th>Question</th><th>Status</th><th></th></tr>
            </thead>
            <tbody>
              {visible.map((e) => (
                <tr key={e.id} className={selected?.id === e.id ? 'row-selected' : ''}>
                  <td className="nowrap">{formatWhen(e.createdAt)}</td>
                  <td><strong>{e.fullName}</strong></td>
                  <td>
                    <a href={`tel:${e.mobileNumber}`}>{e.mobileNumber}</a>
                    {e.email && <div className="hint"><a href={`mailto:${e.email}`}>{e.email}</a></div>}
                  </td>
                  <td>{e.studentClass || '-'}</td>
                  <td className="enquiry-query" title={e.query}>{e.query || <span className="hint">—</span>}</td>
                  <td><span className={`status-pill ${pillOf(e.status)}`}>{labelOf(e.status)}</span></td>
                  <td className="nowrap">
                    <button type="button" className="secondary small" onClick={() => open(e)}>{readOnly ? 'View' : 'Follow up'}</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {selected && (
        <div className="links-overlay" role="dialog" aria-modal="true" aria-label={`Enquiry from ${selected.fullName}`}>
          <div className="card links-dialog">
            <div className="module-header">
              <div>
                <p className="section-label">Enquiry · {formatWhen(selected.createdAt)}</p>
                <h2>{selected.fullName}</h2>
                <p className="hint">
                  <a href={`tel:${selected.mobileNumber}`}>{selected.mobileNumber}</a>{selected.email && <> · <a href={`mailto:${selected.email}`}>{selected.email}</a></>} · {selected.studentClass || 'Class not given'}
                </p>
              </div>
              <button type="button" className="secondary small" onClick={() => setSelected(null)}>Close</button>
            </div>
            <p className="enquiry-question">{selected.query || 'No question was written.'}</p>
            <p className="section-label" style={{ marginTop: 16 }}>Status</p>
            <div className="cur-tabs" role="radiogroup" aria-label="Enquiry status">
              {STATUSES.map((s) => (
                <button key={s.value} type="button" role="radio" aria-checked={(selected.status ?? 'NEW') === s.value} disabled={saving || readOnly}
                  className={`cur-tab ${(selected.status ?? 'NEW') === s.value ? 'active' : ''}`} onClick={() => save({ status: s.value })}>
                  {s.label}
                </button>
              ))}
            </div>
            <label style={{ display: 'grid', gap: 6, marginTop: 16 }}>Notes
              <textarea rows={4} value={notes} readOnly={readOnly} onChange={(e) => setNotes(e.target.value)} placeholder="e.g. Called on 18 Dec, visiting Saturday 10 am" />
            </label>
            {!readOnly && <div className="actions" style={{ marginTop: 12, justifyContent: 'space-between' }}>
              <button type="button" className="primary" disabled={saving || notes === (selected.notes ?? '')} onClick={() => save({ notes })}>
                {saving ? 'Saving…' : 'Save notes'}
              </button>
              <button type="button" className="secondary small error-text" onClick={() => remove(selected)}>Delete (spam / test)</button>
            </div>}
          </div>
        </div>
      )}
    </section>
  );
}
