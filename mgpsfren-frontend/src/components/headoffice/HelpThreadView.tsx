import { useState } from 'react';
import type { HelpThread } from '../../api';

export const HELP_STATUS: Record<string, { label: string; pill: string }> = {
  OPEN: { label: 'Waiting for head office', pill: 'pending' },
  ANSWERED: { label: 'Answered', pill: 'active' },
  CLOSED: { label: 'Closed', pill: 'inactive' },
};

export const TICKET_CATEGORY: Record<string, string> = {
  TECHNICAL: 'App or technical', BILLING: 'Billing and fees to head office', ACADEMIC: 'Curriculum and academics',
  ADMISSIONS: 'Admissions', SUPPLIES: 'Supplies and material', OTHER: 'Something else',
};

export function when(s?: string | null): string {
  if (!s) return '';
  return new Date(s).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
}

/**
 * One help request's messages, oldest first, with a reply box. Head office's messages sit on one side and the
 * branch's on the other, so the reader can tell at a glance who said what.
 */
export default function HelpThreadView({ thread, side, canReply, onReply }: {
  thread: HelpThread;
  side: 'branch' | 'head-office';
  canReply: boolean;
  onReply: (body: string, close: boolean) => Promise<void>;
}) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const closed = thread.status === 'CLOSED';
  // Head office doesn't reopen what the branch closed; the branch reopens by writing again.
  const mayWrite = canReply && !(closed && side === 'head-office');

  async function send(close: boolean) {
    setBusy(true);
    setError(null);
    try {
      await onReply(text.trim(), close);
      setText('');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not send');
    } finally {
      setBusy(false);
    }
  }

  const st = HELP_STATUS[thread.status] ?? HELP_STATUS.OPEN;
  return (
    <div className="help-thread">
      <div className="help-thread-head">
        <span className={`status-pill ${st.pill}`}>{st.label}</span>
        <span className="hint">{TICKET_CATEGORY[thread.category] ?? thread.category}</span>
        {side === 'head-office' && <span className="hint">{thread.schoolName}</span>}
      </div>
      <ol className="help-messages">
        {thread.thread.map((m) => {
          const mine = (side === 'head-office') === m.fromHeadOffice;
          return (
            <li key={m.id} className={`help-msg ${mine ? 'mine' : 'theirs'}`}>
              <div className="help-msg-meta">
                <strong>{m.fromHeadOffice ? `Head office · ${m.authorName ?? ''}` : `${m.authorName ?? 'Branch'}${side === 'head-office' ? ` · ${thread.schoolName}` : ''}`}</strong>
                <span className="hint">{when(m.createdAt)}</span>
              </div>
              <p>{m.body}</p>
            </li>
          );
        })}
      </ol>
      {mayWrite ? (
        <div className="tt-form">
          <label>
            {closed ? 'Write again to reopen this request' : side === 'head-office' ? 'Reply to the branch' : 'Add a message'}
            <textarea rows={3} value={text} onChange={(e) => setText(e.target.value)} maxLength={5000} />
          </label>
          {error && <p className="error">{error}</p>}
          <div className="help-actions">
            <button type="button" className="primary small" disabled={busy || text.trim().length < 10} onClick={() => send(false)}>
              {busy ? 'Sending…' : 'Send'}
            </button>
            {!closed && (
              <button type="button" className="secondary small" disabled={busy || (text.trim().length > 0 && text.trim().length < 10)} onClick={() => send(true)}
                title={text.trim() ? 'Send this message and close the request' : 'Close the request'}>
                {text.trim() ? 'Send and close' : 'Close request'}
              </button>
            )}
            {text.trim().length > 0 && text.trim().length < 10 && <span className="hint">At least 10 characters</span>}
          </div>
        </div>
      ) : closed ? (
        <p className="muted">Closed {when(thread.closedAt)}.{side === 'head-office' ? ' The branch can reopen it by writing again.' : ''}</p>
      ) : !canReply ? (
        <p className="muted">Only the super admin answers help requests.</p>
      ) : null}
    </div>
  );
}
