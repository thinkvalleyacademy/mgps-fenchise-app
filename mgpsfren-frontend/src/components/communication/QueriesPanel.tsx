import { useEffect, useRef, useState } from 'react';
import { ArrowLeft, CheckCircle2, MessageSquarePlus, Paperclip, Send, X } from 'lucide-react';
import {
  fetchMyChildren,
  openPrivateFile,
  queryApi,
  type ChildRef,
  type FileUpload,
  type ParentQuery,
  type QueryCategory,
  type QueryFilter,
  type QueryThread
} from '../../api';
import { refreshUnread } from '../../inbox';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { MAX_FILE_MB, readAttachment, when } from './templates';

export const CATEGORIES: { value: QueryCategory; label: string }[] = [
  { value: 'FEES', label: 'Fees' },
  { value: 'ATTENDANCE', label: 'Attendance or leave' },
  { value: 'ACADEMIC', label: 'Studies' },
  { value: 'TRANSPORT', label: 'Transport' },
  { value: 'HEALTH', label: 'Health' },
  { value: 'OTHER', label: 'Something else' }
];
const categoryLabel = (c: string) => CATEGORIES.find((x) => x.value === c)?.label ?? c;
const STATUS: Record<string, { label: string; cls: string }> = {
  OPEN: { label: 'Waiting', cls: 'pending' },
  IN_PROGRESS: { label: 'In progress', cls: 'partial' },
  RESOLVED: { label: 'Resolved', cls: 'paid' }
};

const STAFF_FILTERS: { id: QueryFilter; label: string }[] = [
  { id: 'open', label: 'Open' },
  { id: 'mine', label: 'Assigned to me' },
  { id: 'unassigned', label: 'Not assigned' },
  { id: 'resolved', label: 'Resolved' }
];
const PARENT_FILTERS: { id: QueryFilter; label: string }[] = [
  { id: 'open', label: 'Open' },
  { id: 'resolved', label: 'Resolved' },
  { id: 'all', label: 'All' }
];

/**
 * Parents ask the school about their child and follow the answer; staff see the questions
 * for their classes (admin and principal see all), assign them, reply and resolve.
 */
export default function QueriesPanel({ schoolId, isParent, openId, onOpen, onCountsChanged }: {
  schoolId: string; isParent: boolean; openId?: string; onOpen: (id: string | null) => void; onCountsChanged: () => void;
}) {
  const [filter, setFilter] = useState<QueryFilter>('open');
  const [list, setList] = useState<ParentQuery[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [asking, setAsking] = useState(false);

  function load() {
    setError(null);
    queryApi.list(isParent ? undefined : schoolId, filter).then(setList).catch((e) => setError(e instanceof Error ? e.message : 'Could not load questions'));
  }
  useEffect(load, [schoolId, filter, isParent]); // eslint-disable-line react-hooks/exhaustive-deps

  if (openId) {
    return <ThreadView id={openId} schoolId={schoolId} isParent={isParent} onBack={() => { onOpen(null); load(); }} onChanged={() => { onCountsChanged(); }} />;
  }

  return (
    <div className="layout" style={{ gap: 12 }}>
      <div className="queries-bar">
        <div className="chips" role="tablist" aria-label="Which questions">
          {(isParent ? PARENT_FILTERS : STAFF_FILTERS).map((f) => (
            <button key={f.id} type="button" role="tab" aria-selected={filter === f.id} className={`chip ${filter === f.id ? 'on' : ''}`} onClick={() => setFilter(f.id)}>{f.label}</button>
          ))}
        </div>
        {isParent && <button type="button" className="primary small" onClick={() => setAsking(true)}><MessageSquarePlus size={15} aria-hidden /> Ask a question</button>}
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : list === null ? <div className="card"><SkeletonRows rows={3} /></div>
        : list.length === 0 ? (
          <div className="empty-state">
            <strong>{filter === 'resolved' ? 'Nothing resolved yet' : 'No questions here'}</strong>
            {isParent ? 'Ask the school about fees, leave, transport or anything else. You get the answer here.' : 'Questions from parents appear here.'}
          </div>
        ) : (
          <ul className="query-list">
            {list.map((q) => (
              <li key={q.queryId}>
                <button type="button" className={`query-row ${q.unread ? 'unread' : ''}`} onClick={() => onOpen(q.queryId)}>
                  <span className="query-main">
                    <strong>{q.unread && <span className="dot" aria-label="New reply" />}{q.subject}</strong>
                    <span className="hint">
                      {isParent ? q.studentName : `${q.parentName} · ${q.studentName}${q.className ? ` (${q.className})` : ''}`} · {categoryLabel(q.category)}
                    </span>
                    {q.lastMessage && <span className="query-last">{q.lastFromSchool ? 'School: ' : isParent ? 'You: ' : 'Parent: '}{q.lastMessage}</span>}
                  </span>
                  <span className="query-side">
                    <span className={`status-pill ${STATUS[q.status].cls}`}>{STATUS[q.status].label}</span>
                    {!isParent && <span className="hint">{q.assignedToName ? `→ ${q.assignedToName}` : 'Not assigned'}</span>}
                    <span className="hint nowrap">{when(q.lastMessageAt)}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
      {asking && <AskDialog onClose={() => setAsking(false)} onSent={(t) => { setAsking(false); onCountsChanged(); onOpen(t.query.queryId); }} />}
    </div>
  );
}

function ThreadView({ id, schoolId, isParent, onBack, onChanged }: { id: string; schoolId: string; isParent: boolean; onBack: () => void; onChanged: () => void }) {
  const [thread, setThread] = useState<QueryThread | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [assignees, setAssignees] = useState<{ userId: string; name: string; role?: string | null }[]>([]);
  const [text, setText] = useState('');
  const [file, setFile] = useState<FileUpload | null>(null);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const end = useRef<HTMLDivElement>(null);

  function load() {
    setError(null);
    queryApi.open(id).then((t) => { setThread(t); refreshUnread(); onChanged(); })
      .catch((e) => setError(e instanceof Error ? e.message : 'Could not open the question'));
  }
  useEffect(load, [id]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (thread?.canAssign && assignees.length === 0) {
      queryApi.assignees(schoolId).then(setAssignees).catch(() => setAssignees([]));
    }
  }, [thread?.canAssign]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { end.current?.scrollIntoView?.({ block: 'nearest' }); }, [thread?.messages.length]);

  async function run(p: Promise<QueryThread>, after?: () => void) {
    setBusy(true);
    setActionError(null);
    try {
      setThread(await p);
      after?.();
      onChanged();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not save');
    } finally {
      setBusy(false);
    }
  }

  async function pick(f: File | undefined) {
    setActionError(null);
    if (!f) return;
    try { setFile(await readAttachment(f)); } catch (e) { setActionError(e instanceof Error ? e.message : 'Could not attach'); }
  }

  if (error) return <><button type="button" className="link-button" onClick={onBack}><ArrowLeft size={15} aria-hidden /> All questions</button><ErrorState message={error} onRetry={load} /></>;
  if (!thread) return <div className="card"><SkeletonRows rows={4} /></div>;
  const q = thread.query;
  const resolved = q.status === 'RESOLVED';
  const iAmParent = isParent;
  const fromSchoolView = !isParent;

  return (
    <section className="card query-thread">
      <button type="button" className="link-button" onClick={onBack}><ArrowLeft size={15} aria-hidden /> All questions</button>
      <header className="query-thread-head">
        <div>
          <h3>{q.subject}</h3>
          <p className="hint" style={{ margin: 0 }}>
            {fromSchoolView ? `${q.parentName} · ` : ''}{q.studentName}{q.className ? ` (${q.className})` : ''} · {categoryLabel(q.category)} · asked {when(q.createdAt)}
          </p>
        </div>
        <span className={`status-pill ${STATUS[q.status].cls}`}>{STATUS[q.status].label}</span>
      </header>

      {thread.canAssign && (
        <label className="field query-assign">Who answers
          <select value={q.assignedTo ?? ''} disabled={busy} onChange={(e) => e.target.value && run(queryApi.assign(q.queryId, e.target.value))}>
            <option value="">Not assigned</option>
            {assignees.map((a) => <option key={a.userId} value={a.userId}>{a.name}{a.role ? ` (${a.role.charAt(0) + a.role.slice(1).toLowerCase().replace(/_/g, ' ')})` : ''}</option>)}
          </select>
        </label>
      )}
      {!thread.canAssign && fromSchoolView && q.assignedToName && <p className="hint" style={{ margin: 0 }}>Assigned to {q.assignedToName}</p>}

      <div className="chat" role="log" aria-label="Conversation">
        {thread.messages.map((m) => (
          <div key={m.messageId} className={`bubble ${m.mine ? 'mine' : ''} ${m.fromSchool ? 'school' : 'parent'}`}>
            <span className="bubble-who">{m.mine ? 'You' : m.authorName}{m.fromSchool && !m.mine ? ' · School' : ''}</span>
            <p>{m.body}</p>
            {m.attachmentName && (
              <button type="button" className="link-button" onClick={() => openPrivateFile(queryApi.attachmentPath(q.queryId, m.messageId)).catch((e) => setActionError(e.message))}>
                <Paperclip size={13} aria-hidden /> {m.attachmentName}
              </button>
            )}
            <span className="bubble-time">{when(m.createdAt)}</span>
          </div>
        ))}
        <div ref={end} />
      </div>

      {resolved && <p className="notice" style={{ margin: 0 }}><CheckCircle2 size={15} aria-hidden /> Resolved {when(q.resolvedAt)}. {iAmParent ? 'Write again below if something is still unclear; it reopens the question.' : 'A new message reopens it.'}</p>}

      <form className="reply-box" onSubmit={(e) => { e.preventDefault(); if (text.trim()) run(queryApi.reply(q.queryId, text.trim(), file ?? undefined), () => { setText(''); setFile(null); }); }}>
        <textarea rows={3} value={text} onChange={(e) => setText(e.target.value)} maxLength={4000} placeholder={iAmParent ? 'Write to the school…' : 'Write your reply to the parent…'} aria-label="Your message" />
        <div className="reply-actions">
          {file ? (
            <span className="compose-file"><Paperclip size={14} aria-hidden /> {file.name}
              <button type="button" className="icon-button" aria-label="Remove the attachment" onClick={() => setFile(null)}><X size={14} /></button>
            </span>
          ) : (
            <label className="link-button file-pick"><Paperclip size={14} aria-hidden /> Attach (up to {MAX_FILE_MB} MB)
              <input type="file" accept="image/png,image/jpeg,image/gif,image/webp,application/pdf" onChange={(e) => pick(e.target.files?.[0])} hidden />
            </label>
          )}
          <span style={{ flex: 1 }} />
          {!resolved && (
            <button type="button" className="secondary small" disabled={busy}
              onClick={() => run(queryApi.resolve(q.queryId, text.trim() || undefined), () => setText(''))}>
              <CheckCircle2 size={14} aria-hidden /> {text.trim() ? 'Send and resolve' : iAmParent ? 'Close — my question is answered' : 'Mark resolved'}
            </button>
          )}
          <button type="submit" className="primary small" disabled={busy || !text.trim()}><Send size={14} aria-hidden /> Send</button>
        </div>
      </form>
      {actionError && <p className="error" style={{ margin: 0 }}>{actionError}</p>}
    </section>
  );
}

function AskDialog({ onClose, onSent }: { onClose: () => void; onSent: (t: QueryThread) => void }) {
  const [children, setChildren] = useState<ChildRef[] | null>(null);
  const [studentId, setStudentId] = useState('');
  const [category, setCategory] = useState<QueryCategory>('FEES');
  const [subject, setSubject] = useState('');
  const [body, setBody] = useState('');
  const [file, setFile] = useState<FileUpload | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchMyChildren().then((c) => { setChildren(c); setStudentId(c[0]?.studentId ?? ''); }).catch(() => setChildren([]));
  }, []);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      onSent(await queryApi.ask({ studentId, category, subject: subject.trim(), body: body.trim(), attachment: file ?? undefined }));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not send your question');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog title="Ask the school" subtitle="The office or your child’s teacher answers here, and you get a message when they reply." onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="submit" form="ask-school" className="primary" disabled={busy || !studentId}>{busy ? 'Sending…' : 'Send question'}</button></>}>
      <form id="ask-school" className="compose" onSubmit={submit}>
        {children && children.length > 1 && (
          <label className="field">About
            <select value={studentId} onChange={(e) => setStudentId(e.target.value)}>
              {children.map((c) => <option key={c.studentId} value={c.studentId}>{c.studentName}{c.className ? ` (${c.className})` : ''}</option>)}
            </select>
          </label>
        )}
        {children && children.length === 0 && <p className="error" style={{ margin: 0 }}>No child is linked to your login yet. Please call the school office.</p>}
        <label className="field">Topic
          <select value={category} onChange={(e) => setCategory(e.target.value as QueryCategory)}>
            {CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
          </select>
        </label>
        <label className="field">Subject<input value={subject} onChange={(e) => setSubject(e.target.value)} maxLength={200} required placeholder="e.g. Receipt for October fees" /></label>
        <label className="field">Your question<textarea rows={5} value={body} onChange={(e) => setBody(e.target.value)} maxLength={4000} required /></label>
        <div className="field">
          <span>Photo or PDF (optional, up to {MAX_FILE_MB} MB)</span>
          {file ? (
            <span className="compose-file"><Paperclip size={14} aria-hidden /> {file.name}
              <button type="button" className="icon-button" aria-label="Remove the attachment" onClick={() => setFile(null)}><X size={14} /></button>
            </span>
          ) : (
            <input type="file" accept="image/png,image/jpeg,image/gif,image/webp,application/pdf"
              onChange={(e) => { const f = e.target.files?.[0]; if (f) readAttachment(f).then(setFile).catch((er) => setError(er.message)); }} />
          )}
        </div>
        {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      </form>
    </Dialog>
  );
}
