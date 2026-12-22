import { useCallback, useEffect, useState } from 'react';
import { Plus } from 'lucide-react';
import { useRouteRest, useRouteTab } from '../../routes';
import { hoCommsApi, type HelpRequest, type HelpThread, type HoCircularDetail, type HoCircularSummary } from '../../api';
import type { SchoolSummary } from '../../types';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import HelpThreadView, { HELP_STATUS, TICKET_CATEGORY, when } from './HelpThreadView';

type Tab = 'circulars' | 'help';

export const CIRCULAR_CATEGORY: Record<string, string> = {
  CIRCULAR: 'Circular', ANNOUNCEMENT: 'Announcement', POLICY: 'Policy', URGENT: 'Urgent',
};
export const AUDIENCE: Record<string, string> = {
  BRANCH_ADMINS: 'Branch admins and principals', TEACHERS: 'Teachers (and admins)', PARENTS: 'Parents (and admins)', EVERYONE: 'Everyone at the branch',
};

/**
 * Head office talking to its branches (#41): circulars out, with per-branch delivery, reads and acknowledgements,
 * and the branches' help requests in. The super admin sends and answers; the other head-office roles can read.
 */
export default function HeadOfficeComms({ schools, canSend }: { schools: SchoolSummary[]; canSend: boolean }) {
  const [tab, setTab] = useRouteTab<Tab>(['circulars', 'help'], 'circulars');
  const [rest, setRest] = useRouteRest();
  const openId = rest[1];
  const [openCount, setOpenCount] = useState(0);

  useEffect(() => { hoCommsApi.requests('OPEN').then((l) => setOpenCount(l.length)).catch(() => undefined); }, [tab]);

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Branch communication</p>
          <h2>Circulars and help requests</h2>
        </div>
      </div>
      <div className="tabs" role="tablist" style={{ marginBottom: 16 }}>
        {(['circulars', 'help'] as Tab[]).map((t) => (
          <button key={t} type="button" role="tab" aria-selected={tab === t} className={`tab ${tab === t ? 'active' : ''}`} onClick={() => setTab(t)}>
            {t === 'circulars' ? 'Circulars' : 'Help requests'}
            {t === 'help' && openCount > 0 && <span className="tab-count" aria-label={`${openCount} waiting`}>{openCount}</span>}
          </button>
        ))}
      </div>
      {tab === 'circulars'
        ? <Circulars schools={schools} canSend={canSend} openId={openId} onOpen={(id) => setRest(id ? ['circulars', id] : ['circulars'])} />
        : <HelpRequests canReply={canSend} openId={openId} onOpen={(id) => setRest(id ? ['help', id] : ['help'])} onCounts={setOpenCount} />}
    </section>
  );
}

function Circulars({ schools, canSend, openId, onOpen }: { schools: SchoolSummary[]; canSend: boolean; openId?: string; onOpen: (id?: string) => void }) {
  const [list, setList] = useState<HoCircularSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [composing, setComposing] = useState(false);
  const [detail, setDetail] = useState<HoCircularDetail | null>(null);
  const [detailError, setDetailError] = useState<string | null>(null);

  const load = useCallback(() => {
    setError(null);
    hoCommsApi.circulars().then(setList).catch((e) => setError(e.message));
  }, []);
  useEffect(load, [load]);

  useEffect(() => {
    setDetail(null);
    setDetailError(null);
    if (openId) hoCommsApi.circular(openId).then(setDetail).catch((e) => setDetailError(e.message));
  }, [openId]);

  if (error && !list) return <ErrorState message={error} onRetry={load} />;
  return (
    <>
      <div className="section-head" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <p className="muted" style={{ margin: 0 }}>Each circular goes on the chosen branches' notice boards. Branch admins and principals always get it and can acknowledge it.</p>
        {canSend && <button className="primary small" onClick={() => setComposing(true)}><Plus size={15} aria-hidden /> New circular</button>}
      </div>
      {!list ? <SkeletonRows rows={4} label="Loading circulars" /> : list.length === 0 ? (
        <p className="muted">No circulars sent yet.</p>
      ) : (
        <table className="module-table">
          <thead><tr><th>Circular</th><th>For</th><th>Sent</th><th>Branches</th><th>Acknowledged</th></tr></thead>
          <tbody>
            {list.map((c) => (
              <tr key={c.id} className="clickable" onClick={() => onOpen(c.id)} tabIndex={0} onKeyDown={(e) => { if (e.key === 'Enter') onOpen(c.id); }}>
                <td data-label="Circular">
                  <strong>{c.title}</strong>{' '}
                  <span className={`status-pill ${c.category === 'URGENT' ? 'suspended' : c.category === 'POLICY' ? 'pending' : 'active'}`}>{CIRCULAR_CATEGORY[c.category] ?? c.category}</span>
                </td>
                <td data-label="For">{AUDIENCE[c.audience] ?? c.audience}</td>
                <td data-label="Sent">{when(c.createdAt)}<div className="hint">{c.createdByName}</div></td>
                <td data-label="Branches">{c.delivered} of {c.branches}{c.failed > 0 && <span className="status-pill unpaid" style={{ marginLeft: 6 }}>{c.failed} failed</span>}<div className="hint">{c.recipients} {c.recipients === 1 ? 'person' : 'people'}</div></td>
                <td data-label="Acknowledged">{c.needsAck ? `${c.acknowledged} of ${c.delivered}` : <span className="hint">Not asked</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {composing && <Compose schools={schools} onClose={() => setComposing(false)} onSent={(d) => { setComposing(false); load(); onOpen(d.id); }} />}
      {openId && (
        <Dialog title={detail?.title ?? 'Circular'} subtitle={detail ? `${CIRCULAR_CATEGORY[detail.category]} · ${AUDIENCE[detail.audience]} · ${when(detail.createdAt)}` : undefined}
          size="lg" onClose={() => onOpen(undefined)}>
          {detailError ? <ErrorState message={detailError} /> : !detail ? <SkeletonRows rows={3} /> : (
            <>
              <p className="announcement-body" style={{ whiteSpace: 'pre-wrap' }}>{detail.body}</p>
              {detail.bodyHi && <details><summary>हिंदी</summary><p style={{ whiteSpace: 'pre-wrap' }}><strong>{detail.titleHi}</strong><br />{detail.bodyHi}</p></details>}
              <h4 style={{ marginTop: 16 }}>Delivery by branch</h4>
              <table className="module-table">
                <thead><tr><th>Branch</th><th>Arrived</th><th>Read</th><th>Acknowledged</th></tr></thead>
                <tbody>
                  {detail.rows.map((r) => (
                    <tr key={r.schoolId}>
                      <td data-label="Branch">{r.schoolName}</td>
                      <td data-label="Arrived">{r.error ? <span className="status-pill unpaid" title={r.error}>Failed</span> : when(r.deliveredAt)}</td>
                      <td data-label="Read">{r.error ? '—' : `${r.read ?? '—'} of ${r.recipients}`}</td>
                      <td data-label="Acknowledged">
                        {!detail.needsAck ? <span className="hint">Not asked</span>
                          : r.acknowledgedAt ? <><span className="status-pill paid">Yes</span> <span className="hint">{r.acknowledgedByName}, {when(r.acknowledgedAt)}</span></>
                          : <span className="status-pill pending">Waiting</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </Dialog>
      )}
    </>
  );
}

function Compose({ schools, onClose, onSent }: { schools: SchoolSummary[]; onClose: () => void; onSent: (d: HoCircularDetail) => void }) {
  const open = schools.filter((s) => s.status === 'ACTIVE');
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [titleHi, setTitleHi] = useState('');
  const [bodyHi, setBodyHi] = useState('');
  const [category, setCategory] = useState('CIRCULAR');
  const [audience, setAudience] = useState('BRANCH_ADMINS');
  const [needsAck, setNeedsAck] = useState(true);
  const [all, setAll] = useState(true);
  const [picked, setPicked] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const count = all ? open.length : picked.length;
  const ready = title.trim().length >= 3 && body.trim().length >= 10 && count > 0;

  async function send() {
    setBusy(true);
    setError(null);
    try {
      onSent(await hoCommsApi.send({ title, body, titleHi, bodyHi, category, audience, needsAck, schoolIds: all ? [] : picked }));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not send');
      setBusy(false);
    }
  }

  return (
    <Dialog title="New circular" subtitle="Goes to the branches you choose" size="lg" onClose={onClose}
      footer={<>
        <button className="secondary" onClick={onClose}>Cancel</button>
        <button className="primary" disabled={!ready || busy} onClick={send}>{busy ? 'Sending…' : `Send to ${count} branch${count === 1 ? '' : 'es'}`}</button>
      </>}>
      <div className="tt-form">
        <label>Title<input value={title} maxLength={200} onChange={(e) => setTitle(e.target.value)} placeholder="e.g. Winter break dates for all branches" /></label>
        <label>Message<textarea rows={6} value={body} maxLength={5000} onChange={(e) => setBody(e.target.value)} /></label>
        <details>
          <summary>Hindi version (optional)</summary>
          <label>शीर्षक<input value={titleHi} maxLength={200} onChange={(e) => setTitleHi(e.target.value)} /></label>
          <label>संदेश<textarea rows={4} value={bodyHi} maxLength={5000} onChange={(e) => setBodyHi(e.target.value)} /></label>
        </details>
        <div className="ops-facts" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: 12 }}>
          <label>Type
            <select value={category} onChange={(e) => setCategory(e.target.value)}>
              {Object.entries(CIRCULAR_CATEGORY).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </label>
          <label>For
            <select value={audience} onChange={(e) => setAudience(e.target.value)}>
              {Object.entries(AUDIENCE).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </label>
        </div>
        {category === 'URGENT' && <p className="hint">Urgent circulars are pinned to the top of each branch's notice board.</p>}
        <label className="check"><input type="checkbox" checked={needsAck} onChange={(e) => setNeedsAck(e.target.checked)} /> Ask each branch to acknowledge it</label>
        <fieldset className="acct-fieldset">
          <legend>Branches</legend>
          <label className="check"><input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} /> All open branches ({open.length})</label>
          {!all && (
            <div className="chips" style={{ marginTop: 8 }}>
              {open.map((s) => {
                const on = picked.includes(s.schoolId);
                return (
                  <button key={s.schoolId} type="button" className={`chip ${on ? 'on' : ''}`} aria-pressed={on}
                    onClick={() => setPicked((p) => on ? p.filter((x) => x !== s.schoolId) : [...p, s.schoolId])}>
                    {s.name}
                  </button>
                );
              })}
            </div>
          )}
        </fieldset>
        {error && <p className="error">{error}</p>}
      </div>
    </Dialog>
  );
}

function HelpRequests({ canReply, openId, onOpen, onCounts }: { canReply: boolean; openId?: string; onOpen: (id?: string) => void; onCounts: (n: number) => void }) {
  const [status, setStatus] = useState('OPEN');
  const [list, setList] = useState<HelpRequest[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [thread, setThread] = useState<HelpThread | null>(null);
  const [threadError, setThreadError] = useState<string | null>(null);

  const load = useCallback(() => {
    setError(null);
    hoCommsApi.requests(status === 'ALL' ? undefined : status).then((l) => {
      setList(l);
      if (status === 'OPEN') onCounts(l.length);
    }).catch((e) => setError(e.message));
  }, [status, onCounts]);
  useEffect(load, [load]);

  useEffect(() => {
    setThread(null);
    setThreadError(null);
    if (openId) hoCommsApi.request(openId).then(setThread).catch((e) => setThreadError(e.message));
  }, [openId]);

  return (
    <>
      <div className="chips" style={{ marginBottom: 12 }}>
        {['OPEN', 'ANSWERED', 'CLOSED', 'ALL'].map((s) => (
          <button key={s} type="button" className={`chip ${status === s ? 'on' : ''}`} aria-pressed={status === s} onClick={() => setStatus(s)}>
            {s === 'ALL' ? 'All' : HELP_STATUS[s].label}
          </button>
        ))}
      </div>
      {error && !list ? <ErrorState message={error} onRetry={load} /> : !list ? <SkeletonRows rows={4} label="Loading help requests" /> : list.length === 0 ? (
        <p className="muted">{status === 'OPEN' ? 'No branch is waiting on head office.' : 'Nothing here.'}</p>
      ) : (
        <table className="module-table">
          <thead><tr><th>Request</th><th>Branch</th><th>Status</th><th>Last activity</th></tr></thead>
          <tbody>
            {list.map((t) => (
              <tr key={t.id} className="clickable" onClick={() => onOpen(t.id)} tabIndex={0} onKeyDown={(e) => { if (e.key === 'Enter') onOpen(t.id); }}>
                <td data-label="Request"><strong>{t.subject}</strong><div className="hint">{TICKET_CATEGORY[t.category] ?? t.category} · {t.messages} message{t.messages === 1 ? '' : 's'}</div></td>
                <td data-label="Branch">{t.schoolName}{t.raisedByName ? ` · ${t.raisedByName}` : ''}</td>
                <td data-label="Status"><span className={`status-pill ${HELP_STATUS[t.status].pill}`}>{HELP_STATUS[t.status].label}</span></td>
                <td data-label="Last activity">{when(t.updatedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {openId && (
        <Dialog title={thread?.subject ?? 'Help request'} subtitle={thread ? `${thread.schoolName} · raised ${when(thread.createdAt)}` : undefined} size="lg" onClose={() => { onOpen(undefined); load(); }}>
          {threadError ? <ErrorState message={threadError} /> : !thread ? <SkeletonRows rows={3} /> : (
            <HelpThreadView thread={thread} side="head-office" canReply={canReply}
              onReply={async (body, close) => { setThread(await hoCommsApi.reply(thread.id, body, close)); load(); }} />
          )}
        </Dialog>
      )}
    </>
  );
}
