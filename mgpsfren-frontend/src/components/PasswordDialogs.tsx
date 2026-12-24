import { useEffect, useState } from 'react';
import { Copy, Mail, MessageCircle } from 'lucide-react';
import Dialog from './ui/Dialog';
import { changeOwnPassword, createPasswordLink, emailEnabled, emailPasswordLink, passwordLinkUrl, type PasswordLink } from '../api';
import { passwordProblem } from './SetPasswordPage';
import { PRODUCT_NAME } from '../brand';

/** Any signed-in user changes their own password. */
export function ChangePasswordDialog({ onClose }: { onClose: () => void }) {
  const [form, setForm] = useState({ current: '', next: '', confirm: '' });
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [done, setDone] = useState(false);

  async function submit(e?: React.FormEvent) {
    e?.preventDefault();
    const problem = passwordProblem(form.next);
    if (problem) { setError(problem); return; }
    if (form.next !== form.confirm) { setError('The two new passwords don’t match.'); return; }
    setSaving(true);
    setError(null);
    try {
      await changeOwnPassword(form.current, form.next);
      setDone(true);
    } catch (err: any) {
      setError(err.message || 'Could not change your password.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog title="Change password" size="sm" onClose={onClose}
      footer={done
        ? <button type="button" className="primary" onClick={onClose}>Done</button>
        : <>
            <button type="button" className="secondary" onClick={onClose}>Cancel</button>
            <button type="button" className="primary" disabled={saving} onClick={() => submit()}>{saving ? 'Saving…' : 'Change password'}</button>
          </>}>
      {done ? (
        <p className="success" style={{ margin: 0 }}>Your password has been changed. Use the new one next time you sign in.</p>
      ) : (
        <form onSubmit={submit} className="form-grid" style={{ gridTemplateColumns: '1fr' }}>
          <label>Current password
            <input type="password" autoComplete="current-password" autoFocus value={form.current} onChange={(e) => setForm({ ...form, current: e.target.value })} required />
          </label>
          <label>New password
            <input type="password" autoComplete="new-password" value={form.next} onChange={(e) => setForm({ ...form, next: e.target.value })} required />
            <span className="hint">At least 8 characters, with a letter and a number.</span>
          </label>
          <label>Type the new password again
            <input type="password" autoComplete="new-password" value={form.confirm} onChange={(e) => setForm({ ...form, confirm: e.target.value })} required />
          </label>
          {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
          <button type="submit" hidden />
        </form>
      )}
    </Dialog>
  );
}

/**
 * Creates a one-time link for a user to choose their own password, and lets the admin
 * copy it or send it on WhatsApp. Creating a link cancels any earlier one for that user.
 */
export function PasswordLinkDialog({ user, schoolId, isNewUser = false, onClose }: {
  user: { userId: string; firstName: string; lastName?: string; email: string; phone?: string | null };
  /** Null for head-office logins, which belong to no school. */
  schoolId: string | null;
  isNewUser?: boolean;
  onClose: () => void;
}) {
  const [link, setLink] = useState<PasswordLink | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  // With email on, the admin first picks how to send: emailing never shows the link to anyone but its owner.
  const [mode, setMode] = useState<'checking' | 'choose' | 'link' | 'sending' | 'emailed'>('checking');
  const [sentTo, setSentTo] = useState('');

  useEffect(() => {
    let live = true;
    emailEnabled().then((on) => { if (live) setMode(on && user.email ? 'choose' : 'link'); });
    return () => { live = false; };
  }, [user.email]);

  useEffect(() => {
    if (mode !== 'link' || link) return;
    createPasswordLink(user.userId, schoolId).then(setLink).catch((e) => setError(e.message));
  }, [mode, link, user.userId, schoolId]);

  async function sendEmail() {
    setMode('sending');
    setError(null);
    try {
      const r = await emailPasswordLink(user.userId, schoolId, isNewUser);
      setSentTo(r.sentTo);
      setMode('emailed');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'The email could not be sent');
      setMode('choose');
    }
  }

  const url = link ? passwordLinkUrl(link.token) : '';
  const expires = link ? new Date(link.expiresAt).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) : '';
  const message = `Hello ${user.firstName}, please open this link to set your password for the ${PRODUCT_NAME}: ${url}\nSign in with ${user.email}. The link works once and expires on ${expires}.`;
  const phone = (user.phone ?? '').replace(/\D/g, '');
  const waNumber = phone.length === 10 ? `91${phone}` : phone;

  async function copy() {
    try {
      await navigator.clipboard.writeText(url);
      setCopied(true);
      setTimeout(() => setCopied(false), 2500);
    } catch {
      setError('Could not copy. Select the link and copy it by hand.');
    }
  }

  return (
    <Dialog title={isNewUser ? 'User created: send a password link' : 'Send a password link'}
      subtitle={`${user.firstName} ${user.lastName ?? ''} · ${user.email}`} size="md" onClose={onClose}
      footer={<button type="button" className="primary" onClick={onClose}>Done</button>}>
      {mode === 'checking' ? <p className="muted">One moment…</p>
        : mode === 'choose' || mode === 'sending' ? (
          <div style={{ display: 'grid', gap: 12 }}>
            <p style={{ margin: 0 }}>How should {user.firstName} get the link to choose their password? It works once and expires in 3 days.</p>
            {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
            <div className="actions" style={{ justifyContent: 'flex-start', marginTop: 0 }}>
              <button type="button" className="primary" onClick={sendEmail} disabled={mode === 'sending'}>
                <Mail size={16} aria-hidden /> {mode === 'sending' ? 'Sending…' : `Email it to ${user.email}`}
              </button>
              <button type="button" className="secondary" onClick={() => setMode('link')} disabled={mode === 'sending'}>Get a link to share</button>
            </div>
            <p className="hint" style={{ margin: 0 }}>Email is safest: only {user.firstName} sees the link.</p>
          </div>
        )
        : mode === 'emailed' ? (
          <p className="notice" role="status" style={{ margin: 0 }}>Email sent to <strong>{sentTo}</strong>. {user.firstName} can open it and choose a password. Any earlier link no longer works.</p>
        )
        : error ? <p className="error" style={{ margin: 0 }}>{error}</p> : !link ? <p className="muted">Creating link…</p> : (
        <div style={{ display: 'grid', gap: 12 }}>
          <p style={{ margin: 0 }}>
            Share this link with {user.firstName} so they can choose their own password. It works once and expires on <strong>{expires}</strong>.
            Any earlier link for this user no longer works.
          </p>
          <input readOnly value={url} onFocus={(e) => e.currentTarget.select()} aria-label="Set-password link" style={{ fontFamily: 'ui-monospace, monospace', fontSize: '0.85rem' }} />
          <div className="actions" style={{ justifyContent: 'flex-start', marginTop: 0 }}>
            <button type="button" className="secondary" onClick={copy}><Copy size={16} aria-hidden /> {copied ? 'Copied' : 'Copy link'}</button>
            <a className="button secondary" href={`https://wa.me/${waNumber}?text=${encodeURIComponent(message)}`} target="_blank" rel="noopener noreferrer">
              <MessageCircle size={16} aria-hidden /> Send on WhatsApp
            </a>
          </div>
          <p className="hint" style={{ margin: 0 }}>Don’t post this link in a group: anyone who opens it first can set the password.</p>
        </div>
      )}
    </Dialog>
  );
}
