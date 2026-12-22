import { useEffect, useMemo, useState } from 'react';
import { Plus, Search, AlarmClock, CalendarClock, Repeat } from 'lucide-react';
import { enquiryApi, type EnquiryAccess } from '../api';
import type { Enquiry, EnquirySource } from '../types';
import { useRouteTab } from '../routes';
import { ErrorState, SkeletonRows } from './ui/States';
import AddEnquiryDialog from './enquiries/AddEnquiryDialog';
import EnquiryDrawer from './enquiries/EnquiryDrawer';
import EnquiryReport from './enquiries/EnquiryReport';
import { SOURCE, SOURCE_ORDER, STAGE, STAGE_ORDER, ageLabel, dayLabel, isOpen, phoneLabel, shortBranch, stageOf } from './enquiries/shared';

type Tab = 'pipeline' | 'report';
type Filter = 'OPEN' | 'DUE' | 'LATE' | 'ALL' | (typeof STAGE_ORDER)[number];

/**
 * Admission enquiries (#56, #42): every family who asked, from the website, a walk-in or a call.
 * The branch office follows each one up and admits the child from it; head office routes website
 * enquiries to branches and compares how the branches convert.
 */
export default function EnquiryModule() {
  const [tab, setTab] = useRouteTab<Tab>(['pipeline', 'report'], 'pipeline');
  const [meta, setMeta] = useState<EnquiryAccess | null>(null);
  const [list, setList] = useState<Enquiry[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [filter, setFilter] = useState<Filter>('OPEN');
  const [search, setSearch] = useState('');
  const [branch, setBranch] = useState('');
  const [cls, setCls] = useState('');
  const [source, setSource] = useState('');
  const [openId, setOpenId] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);

  useEffect(() => {
    setError(null);
    Promise.all([enquiryApi.access(), enquiryApi.list()])
      .then(([m, l]) => { setMeta(m); setList(l); })
      .catch((e) => setError(e.message || 'Could not load enquiries'));
  }, [attempt]);
  const refresh = () => enquiryApi.list().then(setList).catch(() => {});

  const ho = meta?.access.headOffice ?? false;
  const scoped = useMemo(() => (list ?? []).filter((e) => {
    if (branch === 'none' && e.schoolId) return false;
    if (branch && branch !== 'none' && e.schoolId !== branch) return false;
    if (cls && e.studentClass !== cls) return false;
    if (source && (e.source ?? 'WEBSITE') !== source) return false;
    const q = search.trim().toLowerCase();
    return !q || [e.fullName, e.childName, e.mobileNumber, e.email, e.query].some((v) => (v ?? '').toLowerCase().includes(q));
  }), [list, branch, cls, source, search]);

  const count = (f: Filter) => scoped.filter((e) => matches(e, f)).length;
  const visible = scoped.filter((e) => matches(e, filter));

  if (error && !list) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;

  return (
    <div className="layout enq-module">
      <div className="tabs" role="tablist" style={{ alignSelf: 'flex-start', justifySelf: 'start' }}>
        <button type="button" role="tab" aria-selected={tab === 'pipeline'} className={tab === 'pipeline' ? 'active' : ''} onClick={() => setTab('pipeline')}>Enquiries</button>
        <button type="button" role="tab" aria-selected={tab === 'report'} className={tab === 'report' ? 'active' : ''} onClick={() => setTab('report')}>Report</button>
      </div>

      {tab === 'report' ? <EnquiryReport headOffice={ho} /> : (
        <section className="card">
          <div className="enq-toolbar">
            <label className="enq-search"><Search size={16} aria-hidden />
              <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Name, child or mobile" aria-label="Search enquiries" />
            </label>
            {ho && meta && (
              <select value={branch} onChange={(e) => setBranch(e.target.value)} aria-label="Branch">
                <option value="">All branches</option>
                <option value="none">Not routed yet</option>
                {meta.access.branches.map((b) => <option key={b.id} value={b.id}>{shortBranch(b.name)}</option>)}
              </select>
            )}
            <select value={cls} onChange={(e) => setCls(e.target.value)} aria-label="Class">
              <option value="">All classes</option>
              {(meta?.classes ?? []).map((c) => <option key={c} value={c}>{c}</option>)}
            </select>
            <select value={source} onChange={(e) => setSource(e.target.value)} aria-label="Source">
              <option value="">All sources</option>
              {SOURCE_ORDER.map((s) => <option key={s} value={s}>{SOURCE[s]}</option>)}
            </select>
            {meta?.access.canEdit && <button type="button" className="primary" onClick={() => setAdding(true)}><Plus size={16} aria-hidden /> Add enquiry</button>}
          </div>

          <div className="chips enq-filters" role="tablist" aria-label="Show">
            {([['OPEN', 'Open'], ['LATE', 'Not called back'], ['DUE', 'Follow-up due'], ...STAGE_ORDER.map((s) => [s, STAGE[s].label]), ['ALL', 'All']] as [Filter, string][]).map(([f, l]) => (
              <button key={f} type="button" role="tab" aria-selected={filter === f} className={`chip ${filter === f ? 'on' : ''} ${f === 'LATE' && count('LATE') ? 'absent-chip' : ''}`} onClick={() => setFilter(f)}>
                {l}<span className="chip-n">{list ? count(f) : '·'}</span>
              </button>
            ))}
          </div>

          {!list ? <SkeletonRows rows={6} label="Loading enquiries" /> : visible.length === 0 ? (
            <div className="empty-state" style={{ marginTop: 12 }}>
              <strong>{filter === 'LATE' ? 'Everyone has been called back' : filter === 'DUE' ? 'No follow-ups due' : 'No enquiries here'}</strong>
              {list.length === 0 ? 'Enquiries from the website, and ones you add for walk-ins and calls, appear here.' : 'Try another filter.'}
            </div>
          ) : (
            <div className="table-wrap">
              <table className="module-table enq-table">
                <thead>
                  <tr>
                    <th>Family</th><th>Mobile</th>{ho && <th>Branch</th>}<th>Stage</th><th>Next step</th><th>Following up</th><th>Received</th>
                  </tr>
                </thead>
                <tbody>
                  {visible.map((e) => {
                    const st = stageOf(e);
                    return (
                      <tr key={e.id} className="clickable" onClick={() => setOpenId(e.id)}>
                        <td>
                          <div>
                            <button type="button" className="reg-name" onClick={(x) => { x.stopPropagation(); setOpenId(e.id); }}><strong>{e.fullName}</strong></button>
                            <div className="muted small">
                              {[e.childName, e.studentClass, SOURCE[(e.source ?? 'WEBSITE') as EnquirySource]].filter(Boolean).join(' · ')}
                              {e.duplicateOf && <span className="enq-repeat" title="Asked before from the same number"><Repeat size={12} aria-hidden /> repeat</span>}
                            </div>
                          </div>
                        </td>
                        <td className="nowrap">{phoneLabel(e.mobileNumber)}</td>
                        {ho && <td>{e.branchName ? shortBranch(e.branchName) : <span className="badge warning">Not routed</span>}</td>}
                        <td><span className={`status-pill ${STAGE[st].pill}`}>{STAGE[st].label}</span></td>
                        <td>
                          {e.firstResponseOverdue ? <span className="error-inline"><AlarmClock size={13} aria-hidden /> Call back · waiting {ageLabel(e.ageDays)}</span>
                            : e.followUpDue ? <span className="warn-inline"><CalendarClock size={13} aria-hidden /> Call {dayLabel(e.nextFollowUp)}</span>
                            : e.nextFollowUp && isOpen(e) ? <span>Call {dayLabel(e.nextFollowUp)}</span>
                            : st === 'CLOSED' ? <span className="muted">{e.lostReason ?? 'Closed'}</span>
                            : st === 'ADMITTED' ? <span className="muted">{e.convertedAt ? `Joined ${dayLabel(e.convertedAt)}` : 'Joined'}</span>
                            : <span className="muted">—</span>}
                        </td>
                        <td>{e.ownerName ?? <span className="muted">—</span>}</td>
                        <td className="nowrap">{dayLabel(e.createdAt)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {openId && meta && <EnquiryDrawer key={openId} id={openId} meta={meta} onClose={() => setOpenId(null)} onChanged={refresh} onOpen={setOpenId} />}
      {adding && meta && (
        <AddEnquiryDialog meta={meta} onClose={() => setAdding(false)} onOpenExisting={(id) => { setAdding(false); setOpenId(id); }}
          onAdded={(e) => { setAdding(false); refresh(); setOpenId(e.id); }} />
      )}
    </div>
  );
}

function matches(e: Enquiry, f: Filter): boolean {
  if (f === 'ALL') return true;
  if (f === 'OPEN') return isOpen(e);
  if (f === 'LATE') return !!e.firstResponseOverdue;
  if (f === 'DUE') return !!e.followUpDue;
  return stageOf(e) === f;
}
