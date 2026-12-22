import { useEffect, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Info, MoreHorizontal, Plus, Search } from 'lucide-react';
import { fetchSchoolFacets, searchSchools, updateSchoolStatus } from '../../api';
import type { SchoolFacets, SchoolPage, SchoolStatus, SchoolSummary } from '../../types';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';

const STATUS_LABEL: Record<SchoolStatus, string> = { ACTIVE: 'Active', SUSPENDED: 'Suspended', INACTIVE: 'Inactive' };
const STATUS_ORDER: SchoolStatus[] = ['ACTIVE', 'SUSPENDED', 'INACTIVE'];
const PAGE_SIZE = 20;
/** Shown when the server's wording has not loaded yet; the server sends the same text. */
const MEANING: Record<SchoolStatus, string> = {
  ACTIVE: 'Open. Everyone at the branch can sign in.',
  SUSPENDED: 'On hold, for example franchise fees unpaid. Nobody at the branch can sign in and alerts stop; all data is kept. Reactivate at any time.',
  INACTIVE: 'Closed or left the franchise. Same as suspended, and it is no longer offered to families on the website. Data is kept; it can be reopened.'
};

function dateLabel(iso?: string) {
  if (!iso) return '';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
}

type Pending = { school: SchoolSummary; to: SchoolStatus };

export default function SchoolRegistry({ canChange, reloadKey, onView, onEdit, onCreate, onChanged }: {
  canChange: boolean;
  reloadKey?: number;
  onView: (id: string) => void;
  onEdit: (id: string) => void;
  onCreate: () => void;
  onChanged?: (school: SchoolSummary) => void;
}) {
  const [q, setQ] = useState('');
  const [debounced, setDebounced] = useState('');
  const [status, setStatus] = useState<SchoolStatus | ''>('');
  const [planId, setPlanId] = useState('');
  const [city, setCity] = useState('');
  const [sort, setSort] = useState('name');
  const [page, setPage] = useState(0);
  const [data, setData] = useState<SchoolPage | null>(null);
  const [facets, setFacets] = useState<SchoolFacets | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [menuFor, setMenuFor] = useState<string | null>(null);
  const [pending, setPending] = useState<Pending | null>(null);
  const [legend, setLegend] = useState(false);

  useEffect(() => {
    const t = window.setTimeout(() => setDebounced(q.trim()), 300);
    return () => window.clearTimeout(t);
  }, [q]);

  useEffect(() => { setPage(0); }, [debounced, status, planId, city, sort]);

  useEffect(() => {
    let live = true;
    fetchSchoolFacets().then((f) => { if (live) setFacets(f); }).catch(() => undefined);
    return () => { live = false; };
  }, [reloadKey, attempt]);

  useEffect(() => {
    let live = true;
    setError(null);
    searchSchools({ q: debounced, status, planId, city, sort, page, size: PAGE_SIZE })
      .then((p) => { if (live) setData(p); })
      .catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load branches'); });
    return () => { live = false; };
  }, [debounced, status, planId, city, sort, page, reloadKey, attempt]);

  useEffect(() => {
    if (!menuFor) return;
    const close = () => setMenuFor(null);
    window.addEventListener('click', close);
    return () => window.removeEventListener('click', close);
  }, [menuFor]);

  const filtered = Boolean(debounced || status || planId || city);
  const total = data?.totalElements ?? 0;
  const from = total === 0 ? 0 : page * PAGE_SIZE + 1;
  const to = Math.min(total, (page + 1) * PAGE_SIZE);

  if (error && !data) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;

  return (
    <div className="layout school-registry">
      <section className="card">
        <div className="enq-toolbar">
          <label className="enq-search"><Search size={16} aria-hidden />
            <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Name, code, city, owner or email" aria-label="Search branches" />
          </label>
          <select value={city} onChange={(e) => setCity(e.target.value)} aria-label="City">
            <option value="">All cities</option>
            {(facets?.cities ?? []).map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
          <select value={planId} onChange={(e) => setPlanId(e.target.value)} aria-label="Plan">
            <option value="">All plans</option>
            {(facets?.plans ?? []).map((p) => <option key={p.planId} value={p.planId}>{p.planName}</option>)}
          </select>
          <select value={sort} onChange={(e) => setSort(e.target.value)} aria-label="Sort">
            <option value="name">Name A–Z</option>
            <option value="city">City</option>
            <option value="newest">Newest first</option>
            <option value="oldest">Oldest first</option>
          </select>
          {canChange && <button type="button" className="primary" onClick={onCreate}><Plus size={16} aria-hidden /> Add branch</button>}
        </div>

        <div className="school-chiprow">
          <div className="chips" role="tablist" aria-label="Status">
            <button type="button" role="tab" aria-selected={status === ''} className={`chip ${status === '' ? 'on' : ''}`} onClick={() => setStatus('')}>
              All<span className="chip-n">{facets?.total ?? '·'}</span>
            </button>
            {STATUS_ORDER.map((s) => (
              <button key={s} type="button" role="tab" aria-selected={status === s} className={`chip ${status === s ? 'on' : ''}`} onClick={() => setStatus(s)}>
                {STATUS_LABEL[s]}<span className="chip-n">{facets?.byStatus?.[s] ?? '·'}</span>
              </button>
            ))}
          </div>
          <button type="button" className="link-button" aria-expanded={legend} onClick={() => setLegend((v) => !v)}>
            <Info size={14} aria-hidden /> What do these mean?
          </button>
        </div>

        {legend && facets && (
          <dl className="school-legend">
            {STATUS_ORDER.map((s) => (
              <div key={s}>
                <dt><span className={`status-pill ${s.toLowerCase()}`}>{STATUS_LABEL[s]}</span></dt>
                <dd>{facets.statusMeaning?.[s]}</dd>
              </div>
            ))}
          </dl>
        )}

        {!data ? <SkeletonRows rows={5} label="Loading branches" /> : data.content.length === 0 ? (
          <div className="empty-state" style={{ marginTop: 12 }}>
            <strong>{filtered ? 'No branches match' : 'No branches yet'}</strong>
            {filtered ? 'Try another search or clear the filters.' : 'Branches you add appear here with their status, plan and owner.'}
          </div>
        ) : (
          <>
            <div className="table-wrap">
              <table className="module-table school-table">
                <thead>
                  <tr><th>Branch</th><th>City</th><th>Owner · Principal</th><th>Status</th><th>Plan</th><th>Added</th><th><span className="sr-only">Actions</span></th></tr>
                </thead>
                <tbody>
                  {data.content.map((s) => {
                    const p = s.profile ?? {};
                    return (
                      <tr key={s.schoolId}>
                        <td>
                          <div>
                            <button type="button" className="reg-name" onClick={() => onView(s.schoolId)}><strong>{s.name}</strong></button>
                            <div className="muted small">{[p.code, s.adminEmail].filter(Boolean).join(' · ')}</div>
                          </div>
                        </td>
                        <td>
                          <div>{s.city || '—'}</div>
                          {p.territory && <div className="muted small">{p.territory}</div>}
                        </td>
                        <td>
                          <div>{p.ownerName || <span className="muted">Owner not set</span>}</div>
                          {p.principalName && <div className="muted small">Principal: {p.principalName}</div>}
                        </td>
                        <td>
                          <span className={`status-pill ${s.status.toLowerCase()}`}>{STATUS_LABEL[s.status]}</span>
                          {s.status !== 'ACTIVE' && p.statusReason && (
                            <div className="muted small school-reason" title={p.statusReason}>
                              {p.statusReason}{p.statusChangedAt ? ` · ${dateLabel(p.statusChangedAt)}` : ''}
                            </div>
                          )}
                        </td>
                        <td>{s.subscriptionPlan?.planName ?? '—'}</td>
                        <td className="nowrap">{dateLabel(s.createdAt)}</td>
                        <td>
                          <div className="school-actions">
                            <button type="button" className="secondary small" onClick={() => onView(s.schoolId)}>View</button>
                            {canChange && <button type="button" className="secondary small" onClick={() => onEdit(s.schoolId)}>Edit</button>}
                            {canChange && (
                              <div className="school-menu">
                                <button type="button" className="secondary small icon-only" aria-haspopup="menu" aria-expanded={menuFor === s.schoolId}
                                  aria-label={`More for ${s.name}`}
                                  onClick={(e) => { e.stopPropagation(); setMenuFor(menuFor === s.schoolId ? null : s.schoolId); }}>
                                  <MoreHorizontal size={16} aria-hidden />
                                </button>
                                {menuFor === s.schoolId && (
                                  <div className="school-menu-pop" role="menu">
                                    {s.status !== 'ACTIVE' && <button type="button" role="menuitem" onClick={() => setPending({ school: s, to: 'ACTIVE' })}>Reactivate</button>}
                                    {s.status !== 'SUSPENDED' && <button type="button" role="menuitem" onClick={() => setPending({ school: s, to: 'SUSPENDED' })}>Suspend (put on hold)</button>}
                                    {s.status !== 'INACTIVE' && <button type="button" role="menuitem" className="danger-text" onClick={() => setPending({ school: s, to: 'INACTIVE' })}>Mark inactive (closed)</button>}
                                  </div>
                                )}
                              </div>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            <div className="school-pager">
              <span className="muted small">{from}–{to} of {total}</span>
              <div>
                <button type="button" className="secondary small" disabled={page === 0} onClick={() => setPage((n) => n - 1)} aria-label="Previous page"><ChevronLeft size={16} aria-hidden /></button>
                <button type="button" className="secondary small" disabled={to >= total} onClick={() => setPage((n) => n + 1)} aria-label="Next page"><ChevronRight size={16} aria-hidden /></button>
              </div>
            </div>
          </>
        )}
      </section>

      {pending && (
        <StatusDialog pending={pending} meaning={facets?.statusMeaning?.[pending.to]} onClose={() => setPending(null)}
          onDone={(updated) => { setPending(null); onChanged?.(updated); setAttempt((n) => n + 1); }} />
      )}
    </div>
  );
}

export function StatusDialog({ pending, meaning, onClose, onDone }: {
  pending: Pending;
  meaning?: string;
  onClose: () => void;
  onDone: (s: SchoolSummary) => void;
}) {
  const { school, to } = pending;
  const code = school.profile?.code ?? '';
  const [reason, setReason] = useState('');
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const first = useRef<HTMLTextAreaElement>(null);
  useEffect(() => { first.current?.focus(); }, []);

  const needReason = to !== 'ACTIVE';
  const needCode = to === 'INACTIVE' && Boolean(code);
  const ok = (!needReason || reason.trim().length >= 5) && (!needCode || typed.trim().toUpperCase() === code.toUpperCase());
  const title = to === 'ACTIVE' ? `Reactivate ${school.name}?` : to === 'SUSPENDED' ? `Suspend ${school.name}?` : `Mark ${school.name} inactive?`;

  async function save() {
    setBusy(true);
    setErr(null);
    try {
      onDone(await updateSchoolStatus(school.schoolId, to, reason.trim() || undefined));
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Could not change the status');
      setBusy(false);
    }
  }

  return (
    <Dialog title={title} size="sm" onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className={to === 'ACTIVE' ? 'primary' : 'danger-button'} disabled={!ok || busy} onClick={save}>
          {busy ? 'Saving…' : to === 'ACTIVE' ? 'Reactivate' : to === 'SUSPENDED' ? 'Suspend branch' : 'Mark inactive'}
        </button>
      </>}>
      <p className="school-meaning">{meaning ?? MEANING[to]}</p>
      {to !== 'ACTIVE' && <p className="muted small">Head office keeps full access. You can reactivate the branch later.</p>}
      <label>
        {needReason ? 'Reason (only head office sees this)' : 'Note (optional)'}
        <textarea ref={first} rows={3} value={reason} maxLength={300} onChange={(e) => setReason(e.target.value)}
          placeholder={to === 'SUSPENDED' ? 'e.g. Franchise fee for Oct–Dec unpaid' : to === 'INACTIVE' ? 'e.g. Franchise agreement ended 31 Dec' : 'e.g. Dues cleared'} />
      </label>
      {needCode && (
        <label>
          <span>Type <strong>{code}</strong> to confirm</span>
          <input value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" aria-label={`Type ${code} to confirm`} />
        </label>
      )}
      {err && <p className="error" role="alert">{err}</p>}
    </Dialog>
  );
}
