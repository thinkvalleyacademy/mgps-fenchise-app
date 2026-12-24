import { useEffect, useState } from 'react';
import { checkPasswordLink, setPasswordWithLink } from '../api';
import { BRAND_MARK, PRODUCT_NAME } from '../brand';

/** Rules shown to the user; the server enforces the same ones. */
export function passwordProblem(password: string): string | null {
  if (password.length < 8) return 'Use at least 8 characters.';
  if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) return 'Use at least one letter and one number.';
  return null;
}

/** Opened from a one-time link the school admin shared: /set-password?token=… */
export default function SetPasswordPage() {
  const token = new URLSearchParams(window.location.search).get('token') ?? '';
  const [status, setStatus] = useState<{ valid: boolean; firstName?: string | null; reason?: string | null } | null>(null);
  const [form, setForm] = useState({ password: '', confirm: '' });
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [done, setDone] = useState(false);

  useEffect(() => {
    if (!token) { setStatus({ valid: false, reason: 'This link is incomplete. Open the full link your school admin sent you.' }); return; }
    checkPasswordLink(token).then(setStatus).catch((e) => setStatus({ valid: false, reason: e.message }));
  }, [token]);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    const problem = passwordProblem(form.password);
    if (problem) { setError(problem); return; }
    if (form.password !== form.confirm) { setError('The two passwords don’t match.'); return; }
    setSaving(true);
    setError(null);
    try {
      await setPasswordWithLink(token, form.password);
      setDone(true);
    } catch (err: any) {
      setError(err.message || 'Could not set your password.');
    } finally {
      setSaving(false);
    }
  }

  const goToLogin = () => { window.location.href = '/login'; };

  return (
    <div className="auth-page">
      <main className="auth-main">
        <div className="auth-brand">
          <span className="brand-mark" aria-hidden>{BRAND_MARK}</span>
          <div>
            <strong>{PRODUCT_NAME}</strong>
            <span>Set your password</span>
          </div>
        </div>
        <section className="card form-panel">
          {!status ? (
            <p className="muted">Checking your link…</p>
          ) : done ? (
            <>
              <h3>Your password is set</h3>
              <p className="success">You can now sign in with your email and the new password.</p>
              <div className="actions"><button type="button" className="primary" onClick={goToLogin}>Go to sign in</button></div>
            </>
          ) : !status.valid ? (
            <>
              <h3>This link can’t be used</h3>
              <p className="error">{status.reason}</p>
              <div className="actions"><button type="button" className="secondary" onClick={goToLogin}>Go to sign in</button></div>
            </>
          ) : (
            <form onSubmit={submit}>
              <h3>{status.firstName ? `Hi ${status.firstName}, choose a password` : 'Choose a password'}</h3>
              <p className="muted" style={{ marginTop: 4 }}>At least 8 characters, with a letter and a number. Only you will know it.</p>
              <div className="form-grid">
                <label className="full">New password
                  <input type="password" autoComplete="new-password" autoFocus value={form.password}
                    onChange={(e) => setForm({ ...form, password: e.target.value })} required />
                </label>
                <label className="full">Type it again
                  <input type="password" autoComplete="new-password" value={form.confirm}
                    onChange={(e) => setForm({ ...form, confirm: e.target.value })} required />
                </label>
              </div>
              {error && <p className="error">{error}</p>}
              <div className="actions">
                <button type="submit" className="primary" disabled={saving}>{saving ? 'Saving…' : 'Set password'}</button>
              </div>
            </form>
          )}
        </section>
      </main>
    </div>
  );
}
