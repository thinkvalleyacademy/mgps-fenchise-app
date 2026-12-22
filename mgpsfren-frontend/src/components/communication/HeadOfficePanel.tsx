import { useCallback, useEffect, useState } from 'react';
import { CheckCircle2, LifeBuoy, Plus } from 'lucide-react';
import { branchHoApi, type BranchCircular, type HelpRequest, type HelpThread } from '../../api';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import HelpThreadView, { HELP_STATUS, TICKET_CATEGORY, when } from '../headoffice/HelpThreadView';
import { AUDIENCE, CIRCULAR_CATEGORY } from '../headoffice/HeadOfficeComms';

/**
 * The branch's line to head office (#41), for its admins and principals: circulars head office sent (with the
 * acknowledgement it asked for) and help requests to head office.
 */
export default function HeadOfficePanel({ lang, helpId, onOpenHelp, onCounts, readOnly = false }: {
  lang: 'en' | 'hi';
  helpId?: string;
  onOpenHelp: (id?: string) => void;
  onCounts?: (waiting: number) => void;
  readOnly?: boolean;
}) {
  const [circulars, setCirculars] = useState<BranchCircular[] | null>(null);
  const [requests, setRequests] = useState<HelpRequest[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [acking, setAcking] = useState<string | null>(null);
  const [raising, setRaising] = useState(false);
  const [thread, setThread] = useState<HelpThread | null>(null);
  const [threadError, setThreadError] = useState<string | null>(null);

  const load = useCallback(() => {
    setError(null);
    branchHoApi.circulars().then(setCirculars).catch((e) => setError(e.message));
    branchHoApi.requests().then(setRequests).catch((e) => setError(e.message));
  }, []);
  useEffect(load, [load]);

  useEffect(() => {
    if (!circulars || !onCounts) return;
    onCounts(circulars.filter((c) => c.needsAck && !c.acknowledgedAt).length
      + (requests ?? []).filter((r) => r.status === 'ANSWERED').length);
  }, [circulars, requests, onCounts]);

  useEffect(() => {
    setThread(null);
    setThreadError(null);
    if (helpId) branchHoApi.request(helpId).then(setThread).catch((e) => setThreadError(e.message));
  }, [helpId]);

  async function acknowledge(id: string) {
    setAcking(id);
    try {
      const r = await branchHoApi.acknowledge(id);
      setCirculars((list) => list?.map((c) => c.id === id ? { ...c, ...r } : c) ?? list);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not acknowledge');
    } finally {
      setAcking(null);
    }
  }

  if (error && !circulars && !requests) return <ErrorState message={error} onRetry={load} />;
  const waiting = (circulars ?? []).filter((c) => c.needsAck && !c.acknowledgedAt);

  return (
    <div className="ho-panel">
      {error && <p className="error">{error}</p>}
      <section className="card">
        <h3 style={{ marginTop: 0 }}>Circulars from head office</h3>
        {waiting.length > 0 && <p className="notice" role="status">{waiting.length} circular{waiting.length === 1 ? '' : 's'} waiting for your acknowledgement.</p>}
        {!circulars ? <SkeletonRows rows={3} label="Loading circulars" /> : circulars.length === 0 ? (
          <p className="muted">Nothing from head office yet.</p>
        ) : (
          <ul className="ho-circulars">
            {circulars.map((c) => {
              const hi = lang === 'hi' && c.bodyHi;
              return (
                <li key={c.id} className={`ho-circular ${c.category === 'URGENT' ? 'urgent' : ''}`}>
                  <div className="ho-circular-head">
                    <strong>{hi && c.titleHi ? c.titleHi : c.title}</strong>
                    <span className={`status-pill ${c.category === 'URGENT' ? 'suspended' : c.category === 'POLICY' ? 'pending' : 'active'}`}>{CIRCULAR_CATEGORY[c.category] ?? c.category}</span>
                  </div>
                  <p style={{ whiteSpace: 'pre-wrap' }}>{hi ? c.bodyHi : c.body}</p>
                  <div className="ho-circular-foot">
                    <span className="hint">{when(c.sentAt)} · {c.sentByName} · for {AUDIENCE[c.audience]?.toLowerCase() ?? c.audience} ({c.recipients})</span>
                    {c.acknowledgedAt ? (
                      <span className="status-pill paid"><CheckCircle2 size={12} aria-hidden /> Acknowledged by {c.acknowledgedByName}, {when(c.acknowledgedAt)}</span>
                    ) : c.needsAck ? (
                      readOnly ? <span className="status-pill pending">Waiting for acknowledgement</span> : (
                        <button type="button" className="primary small" disabled={acking === c.id} onClick={() => acknowledge(c.id)}>
                          {acking === c.id ? 'Saving…' : 'Acknowledge'}
                        </button>
                      )
                    ) : null}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      <section className="card">
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          <h3 style={{ margin: 0 }}><LifeBuoy size={18} aria-hidden /> Help from head office</h3>
          {!readOnly && <button className="primary small" onClick={() => setRaising(true)}><Plus size={15} aria-hidden /> Ask head office</button>}
        </div>
        {!requests ? <SkeletonRows rows={2} label="Loading requests" /> : requests.length === 0 ? (
          <p className="muted">No help requests yet. Ask head office about the app, fees to head office, curriculum, supplies or anything else.</p>
        ) : (
          <table className="module-table" style={{ marginTop: 12 }}>
            <thead><tr><th>Request</th><th>Status</th><th>Last activity</th></tr></thead>
            <tbody>
              {requests.map((t) => (
                <tr key={t.id} className="clickable" onClick={() => onOpenHelp(t.id)} tabIndex={0} onKeyDown={(e) => { if (e.key === 'Enter') onOpenHelp(t.id); }}>
                  <td data-label="Request"><strong>{t.subject}</strong><div className="hint">{TICKET_CATEGORY[t.category] ?? t.category} · {t.raisedByName}</div></td>
                  <td data-label="Status"><span className={`status-pill ${t.status === 'ANSWERED' ? 'active' : HELP_STATUS[t.status].pill}`}>{t.status === 'ANSWERED' ? 'Head office replied' : HELP_STATUS[t.status].label}</span></td>
                  <td data-label="Last activity">{when(t.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      {raising && <RaiseDialog onClose={() => setRaising(false)} onRaised={(t) => { setRaising(false); load(); onOpenHelp(t.id); }} />}
      {helpId && (
        <Dialog title={thread?.subject ?? 'Help request'} subtitle={thread ? `Raised ${when(thread.createdAt)} by ${thread.raisedByName}` : undefined} size="lg"
          onClose={() => { onOpenHelp(undefined); load(); }}>
          {threadError ? <ErrorState message={threadError} /> : !thread ? <SkeletonRows rows={3} /> : (
            <HelpThreadView thread={thread} side="branch" canReply={!readOnly}
              onReply={async (body, close) => { setThread(await branchHoApi.reply(thread.id, body, close)); load(); }} />
          )}
        </Dialog>
      )}
    </div>
  );
}

function RaiseDialog({ onClose, onRaised }: { onClose: () => void; onRaised: (t: HelpThread) => void }) {
  const [subject, setSubject] = useState('');
  const [category, setCategory] = useState('TECHNICAL');
  const [body, setBody] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const ready = subject.trim().length >= 3 && body.trim().length >= 10;

  async function send() {
    setBusy(true);
    setError(null);
    try {
      onRaised(await branchHoApi.raise(subject, category, body));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not send');
      setBusy(false);
    }
  }

  return (
    <Dialog title="Ask head office" subtitle="Head office is told straight away and replies here" onClose={onClose}
      footer={<>
        <button className="secondary" onClick={onClose}>Cancel</button>
        <button className="primary" disabled={!ready || busy} onClick={send}>{busy ? 'Sending…' : 'Send to head office'}</button>
      </>}>
      <div className="tt-form">
        <label>About
          <select value={category} onChange={(e) => setCategory(e.target.value)}>
            {Object.entries(TICKET_CATEGORY).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </label>
        <label>Subject<input value={subject} maxLength={200} onChange={(e) => setSubject(e.target.value)} placeholder="e.g. Need 40 more UKG workbooks" /></label>
        <label>Details<textarea rows={5} value={body} maxLength={5000} onChange={(e) => setBody(e.target.value)} /></label>
        {body.trim().length > 0 && body.trim().length < 10 && <span className="hint">At least 10 characters</span>}
        {error && <p className="error">{error}</p>}
      </div>
    </Dialog>
  );
}
