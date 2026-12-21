import { useEffect, useState } from 'react';
import { CalendarPlus, Paperclip, MessageSquareText, Check, X } from 'lucide-react';
import { leaveApi, type AbsenceReason, type LeaveBrief, type LeaveRequestView, type LeaveStatus, type ParentLeaveView } from '../../api';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { REASONS, reasonLabel } from './status';

/** Leave from parents (#84): parents ask and explain absences; class teachers and the principal decide. */

const PARENT_REASONS = REASONS.filter((r) => r.value !== 'NOT_INFORMED');
const STATUS: Record<LeaveStatus, { label: string; cls: string }> = {
  PENDING: { label: 'Waiting for teacher', cls: 'pending' },
  APPROVED: { label: 'Approved', cls: 'approved' },
  DECLINED: { label: 'Not approved', cls: 'declined' },
  CANCELLED: { label: 'Cancelled', cls: 'cancelled' }
};
const MAX_FILE = 5 * 1024 * 1024;

export function isoToday(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
const addDays = (iso: string, n: number) => { const d = new Date(`${iso}T00:00:00`); d.setDate(d.getDate() + n); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); };
const day = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });
export const span = (from: string, to: string) => (from === to ? day(from) : `${day(from)} – ${day(to)}`);

function ReasonChips({ value, onChange, label }: { value: AbsenceReason | null; onChange: (r: AbsenceReason) => void; label: string }) {
  return (
    <div className="chips reason-chips" role="radiogroup" aria-label={label}>
      {PARENT_REASONS.map((r) => (
        <button key={r.value} type="button" role="radio" aria-checked={value === r.value} className={`chip ${value === r.value ? 'on' : ''}`} onClick={() => onChange(r.value)}>
          {r.label}
        </button>
      ))}
    </div>
  );
}

function Attachment({ id, name }: { id: string; name?: string | null }) {
  const [err, setErr] = useState<string | null>(null);
  return (
    <>
      <button type="button" className="link-button small" onClick={() => leaveApi.openAttachment(id).catch((e) => setErr(e.message))}>
        <Paperclip size={13} aria-hidden /> {name || 'Attached note'}
      </button>
      {err && <span className="error-text small">{err}</span>}
    </>
  );
}

// ---------------------------------------------------------------- parent

export function ParentLeaveCard({ studentId, childName, onChanged }: { studentId: string; childName: string; onChanged?: () => void }) {
  const [view, setView] = useState<ParentLeaveView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [applying, setApplying] = useState(false);
  const [explaining, setExplaining] = useState<string | null>(null);
  const [reload, setReload] = useState(0);
  const [message, setMessage] = useState<string | null>(null);
  const first = childName.split(' ')[0] || 'your child';

  useEffect(() => {
    setError(null);
    leaveApi.mine(studentId).then(setView).catch((e) => setError(e.message || 'Could not load leave'));
  }, [studentId, reload]);

  const done = (msg: string) => { setApplying(false); setExplaining(null); setMessage(msg); setReload((n) => n + 1); onChanged?.(); };

  async function cancel(r: LeaveRequestView) {
    if (!window.confirm(`Cancel the leave for ${span(r.fromDate, r.toDate)}?`)) return;
    try { await leaveApi.cancel(r.requestId); done('Leave cancelled. The teacher has been told.'); } catch (e: any) { setMessage(e.message); }
  }

  return (
    <section className="card leave-card" aria-labelledby="leave-h">
      <div className="card-head">
        <div>
          <h3 id="leave-h" style={{ margin: 0 }}>Leave & absences</h3>
          <p className="muted small" style={{ margin: '2px 0 0' }}>Tell the class teacher before {first} misses school, or why {first} was away.</p>
        </div>
        <button type="button" className="primary" onClick={() => { setMessage(null); setApplying(true); }}><CalendarPlus size={16} aria-hidden /> Apply for leave</button>
      </div>
      {message && <p className="notice" role="status" style={{ marginTop: 12 }}>{message}</p>}
      {error ? <ErrorState message={error} onRetry={() => setReload((n) => n + 1)} /> : !view ? <SkeletonRows rows={3} label="Loading leave" /> : (
        <>
          {view.toExplain.length > 0 && (
            <div className="leave-explain">
              <h4>Why was {first} away?</h4>
              <div className="list-rows">
                {view.toExplain.map((a) => (
                  <div key={a.date}>
                    <div>
                      <strong>{day(a.date)}</strong> <span className="status-pill declined">Absent, no reason given</span>
                      {a.teacherNote && <div className="sub">Teacher: {a.teacherNote}</div>}
                    </div>
                    <button type="button" className="secondary small" onClick={() => { setMessage(null); setExplaining(a.date); }}><MessageSquareText size={14} aria-hidden /> Give reason</button>
                  </div>
                ))}
              </div>
            </div>
          )}
          {view.requests.length === 0 ? (
            view.toExplain.length === 0 && <p className="muted" style={{ margin: '14px 0 0' }}>No leave asked for yet.</p>
          ) : (
            <div className="list-rows leave-list">
              {view.requests.map((r) => (
                <div key={r.requestId}>
                  <div>
                    <div><strong>{span(r.fromDate, r.toDate)}</strong>{r.kind === 'LEAVE' && <span className="muted small"> · {r.schoolDays} school day{r.schoolDays === 1 ? '' : 's'}</span>}</div>
                    <div className="sub">
                      {r.kind === 'EXPLANATION' ? 'Reason for absence: ' : ''}{r.reasonLabel || reasonLabel(r.reason)}{r.note ? ` · “${r.note}”` : ''}
                    </div>
                    {r.decisionNote && <div className="sub">{r.decidedByName || 'Teacher'}: “{r.decisionNote}”</div>}
                    {r.hasAttachment && <Attachment id={r.requestId} name={r.attachmentName} />}
                  </div>
                  <div className="leave-side">
                    {r.kind === 'EXPLANATION'
                      ? <span className="status-pill approved">Sent to teacher</span>
                      : <span className={`status-pill ${STATUS[r.status].cls}`}>{STATUS[r.status].label}</span>}
                    {r.canCancel && <button type="button" className="link-button small" onClick={() => cancel(r)}>Cancel</button>}
                  </div>
                </div>
              ))}
            </div>
          )}
        </>
      )}
      {applying && <ApplyDialog studentId={studentId} first={first} onClose={() => setApplying(false)} onDone={done} />}
      {explaining && <ExplainDialog studentId={studentId} first={first} date={explaining} onClose={() => setExplaining(null)} onDone={done} />}
    </section>
  );
}

function ApplyDialog({ studentId, first, onClose, onDone }: { studentId: string; first: string; onClose: () => void; onDone: (m: string) => void }) {
  const today = isoToday();
  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(today);
  const [reason, setReason] = useState<AbsenceReason | null>(null);
  const [note, setNote] = useState('');
  const [file, setFile] = useState<{ name: string; dataUrl: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function pick(f: File | undefined) {
    setError(null);
    if (!f) { setFile(null); return; }
    if (f.size > MAX_FILE) { setError('The file is too big. Attach one under 5 MB.'); return; }
    const reader = new FileReader();
    reader.onload = () => setFile({ name: f.name, dataUrl: String(reader.result) });
    reader.readAsDataURL(f);
  }

  async function submit() {
    if (!reason) { setError('Choose a reason'); return; }
    setBusy(true); setError(null);
    try {
      const r = await leaveApi.apply(studentId, { fromDate: from, toDate: to < from ? from : to, reason, note: note.trim() || undefined, attachment: file });
      onDone(`Leave asked for ${span(r.fromDate, r.toDate)}. The class teacher will approve it, and you'll get a notice.`);
    } catch (e: any) { setError(e.message || 'Could not send'); } finally { setBusy(false); }
  }

  return (
    <Dialog title={`Apply for leave for ${first}`} onClose={onClose} size="sm"
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy} onClick={submit}>{busy ? 'Sending…' : 'Send to teacher'}</button></>}>
      <div className="layout" style={{ gap: 14 }}>
        <div className="form-grid">
          <label className="field">First day
            <input type="date" value={from} min={today} max={addDays(today, 90)} onChange={(e) => { setFrom(e.target.value); if (to < e.target.value) setTo(e.target.value); }} />
          </label>
          <label className="field">Last day
            <input type="date" value={to} min={from} max={addDays(from, 29)} onChange={(e) => setTo(e.target.value)} />
          </label>
        </div>
        <div className="field">Reason<ReasonChips value={reason} onChange={setReason} label="Reason for leave" /></div>
        <label className="field">Note for the teacher {reason !== 'OTHER' && <span className="help">optional</span>}
          <textarea rows={3} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="e.g. Going to grandmother's wedding in Varanasi" />
        </label>
        <label className="field">Doctor's note or letter <span className="help">optional · photo or PDF</span>
          <input type="file" accept="image/jpeg,image/png,image/webp,application/pdf" onChange={(e) => pick(e.target.files?.[0])} />
        </label>
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}

function ExplainDialog({ studentId, first, date, onClose, onDone }: { studentId: string; first: string; date: string; onClose: () => void; onDone: (m: string) => void }) {
  const [reason, setReason] = useState<AbsenceReason | null>(null);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit() {
    if (!reason) { setError('Choose a reason'); return; }
    setBusy(true); setError(null);
    try { await leaveApi.explain(studentId, { date, reason, note: note.trim() || undefined }); onDone(`Thank you. The reason for ${day(date)} is now on ${first}'s record.`); }
    catch (e: any) { setError(e.message || 'Could not send'); } finally { setBusy(false); }
  }

  return (
    <Dialog title={`Why was ${first} away?`} subtitle={day(date)} onClose={onClose} size="sm"
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy} onClick={submit}>{busy ? 'Sending…' : 'Send'}</button></>}>
      <div className="layout" style={{ gap: 14 }}>
        <div className="field">Reason<ReasonChips value={reason} onChange={setReason} label="Reason for absence" /></div>
        <label className="field">Note {reason !== 'OTHER' && <span className="help">optional</span>}
          <textarea rows={3} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="e.g. Fever, better now" />
        </label>
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}

// ---------------------------------------------------------------- staff

type Decidable = { requestId: string; studentName: string; fromDate: string; toDate: string; reasonLabel?: string; reason: AbsenceReason; note?: string | null; parentName?: string | null };

/** Approve or decline one request. Declining needs a note so the parent knows why. */
export function LeaveDecisionDialog({ request: r, onClose, onDone }: { request: Decidable; onClose: () => void; onDone: (m: string) => void }) {
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function decide(approve: boolean) {
    if (!approve && !note.trim()) { setError('Add a note so the parent knows why'); return; }
    setBusy(true); setError(null);
    try {
      if (approve) await leaveApi.approve(r.requestId, note.trim() || undefined); else await leaveApi.decline(r.requestId, note.trim());
      onDone(`${approve ? 'Approved' : 'Not approved'}: ${r.studentName}, ${span(r.fromDate, r.toDate)}. The parent has been told.`);
    } catch (e: any) { setError(e.message || 'Could not save'); } finally { setBusy(false); }
  }

  return (
    <Dialog title={`Leave for ${r.studentName}`} subtitle={span(r.fromDate, r.toDate)} onClose={onClose} size="sm"
      footer={<>
        <button type="button" className="danger-button" disabled={busy} onClick={() => decide(false)}><X size={15} aria-hidden /> Don't approve</button>
        <button type="button" className="primary" disabled={busy} onClick={() => decide(true)}><Check size={15} aria-hidden /> Approve</button>
      </>}>
      <div className="layout" style={{ gap: 12 }}>
        <p style={{ margin: 0 }}><strong>{r.reasonLabel || reasonLabel(r.reason)}</strong>{r.note ? ` · “${r.note}”` : ''}</p>
        {r.parentName && <p className="muted small" style={{ margin: 0 }}>Asked by {r.parentName}</p>}
        <label className="field">Note to the parent <span className="help">needed if you don't approve</span>
          <textarea rows={2} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        <p className="muted small" style={{ margin: 0 }}>Approving marks days already passed as Leave and fills in Leave on the register for the days ahead.</p>
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}

/** Small marker on a register row for leave the parent asked for. */
export function LeaveBadge({ leave, onReview }: { leave: LeaveBrief; onReview?: () => void }) {
  const pending = leave.status === 'PENDING';
  return (
    <span className={`leave-badge ${pending ? 'pending' : 'approved'}`}>
      {pending ? 'Leave asked' : 'On approved leave'} · {leave.reasonLabel || reasonLabel(leave.reason)}
      {pending && onReview && <button type="button" className="link-button small" onClick={onReview}>Review</button>}
    </span>
  );
}

export function StaffLeaveList({ schoolId, onChanged }: { schoolId: string; onChanged?: () => void }) {
  const [which, setWhich] = useState<'pending' | 'recent'>('pending');
  const [list, setList] = useState<LeaveRequestView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [deciding, setDeciding] = useState<LeaveRequestView | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    setList(null); setError(null);
    leaveApi.list(schoolId, which).then(setList).catch((e) => setError(e.message || 'Could not load leave'));
  }, [schoolId, which, reload]);

  return (
    <section className="card">
      <div className="card-head">
        <div>
          <h3 style={{ margin: 0 }}>Leave from parents</h3>
          <p className="muted small" style={{ margin: '2px 0 0' }}>Approve before the day so the register fills in Leave by itself.</p>
        </div>
        <div className="chips" role="tablist">
          <button type="button" role="tab" aria-selected={which === 'pending'} className={`chip ${which === 'pending' ? 'on' : ''}`} onClick={() => setWhich('pending')}>Waiting</button>
          <button type="button" role="tab" aria-selected={which === 'recent'} className={`chip ${which === 'recent' ? 'on' : ''}`} onClick={() => setWhich('recent')}>Decided</button>
        </div>
      </div>
      {message && <p className="notice" role="status" style={{ marginTop: 12 }}>{message}</p>}
      {error ? <ErrorState message={error} onRetry={() => setReload((n) => n + 1)} /> : !list ? <SkeletonRows rows={4} label="Loading leave" /> : list.length === 0 ? (
        <div className="empty-state" style={{ marginTop: 12 }}>
          <strong>{which === 'pending' ? 'Nothing waiting' : 'Nothing decided yet'}</strong>
          {which === 'pending' ? 'When a parent applies for leave in the app, it shows here and you get a notice.' : 'Approved and declined leave shows here.'}
        </div>
      ) : (
        <div className="list-rows leave-list">
          {list.map((r) => (
            <div key={r.requestId}>
              <div>
                <div><strong>{r.studentName}</strong>{r.className && <span className="muted small"> · {r.className}</span>}</div>
                <div>{span(r.fromDate, r.toDate)} <span className="muted small">· {r.schoolDays} school day{r.schoolDays === 1 ? '' : 's'}</span></div>
                <div className="sub">{r.reasonLabel || reasonLabel(r.reason)}{r.note ? ` · “${r.note}”` : ''}{r.parentName ? ` · ${r.parentName}` : ''}</div>
                {r.decisionNote && <div className="sub">{r.decidedByName}: “{r.decisionNote}”</div>}
                {r.hasAttachment && <Attachment id={r.requestId} name={r.attachmentName} />}
              </div>
              <div className="leave-side">
                {r.status === 'PENDING'
                  ? <button type="button" className="primary small" onClick={() => { setMessage(null); setDeciding(r); }}>Review</button>
                  : <span className={`status-pill ${STATUS[r.status].cls}`}>{STATUS[r.status].label}{r.decidedByName && r.status !== 'CANCELLED' ? ` · ${r.decidedByName}` : ''}</span>}
              </div>
            </div>
          ))}
        </div>
      )}
      {deciding && <LeaveDecisionDialog request={deciding} onClose={() => setDeciding(null)}
        onDone={(m) => { setDeciding(null); setMessage(m); setReload((n) => n + 1); onChanged?.(); }} />}
    </section>
  );
}
