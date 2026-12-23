import { useEffect, useState } from 'react';
import { passwordResetAvailable, requestPasswordReset } from '../api';

interface LoginModuleProps {
  loginForm: { schoolCode: string; email: string; password: string };
  updateLoginField: (key: 'schoolCode' | 'email' | 'password', value: string) => void;
  handleLoginSubmit: (event: React.FormEvent<HTMLFormElement>) => void;
  isLoggingIn: boolean;
  loginError: string | null;
  /** Set after a right password when the account uses two-step sign-in. */
  twoFactorPending?: boolean;
  onSubmitCode?: (code: string) => void;
  onCancelCode?: () => void;
}

export default function LoginModule({
  loginForm,
  updateLoginField,
  handleLoginSubmit,
  isLoggingIn,
  loginError,
  twoFactorPending = false,
  onSubmitCode,
  onCancelCode
}: LoginModuleProps) {
  const [view, setView] = useState<'login' | 'forgot-password'>('login');
  const [code, setCode] = useState('');
  // Reset by email when the server can send it; otherwise the school office shares a link.
  const [canEmail, setCanEmail] = useState<boolean | null>(null);
  const [resetEmail, setResetEmail] = useState('');
  const [resetState, setResetState] = useState<'idle' | 'sending' | 'sent' | 'error'>('idle');
  useEffect(() => { if (view === 'forgot-password' && canEmail === null) passwordResetAvailable().then(setCanEmail); }, [view, canEmail]);

  async function sendReset(e: React.FormEvent) {
    e.preventDefault();
    setResetState('sending');
    try { await requestPasswordReset(resetEmail.trim()); setResetState('sent'); } catch { setResetState('error'); }
  }

  if (twoFactorPending) {
    return (
      <section className="card form-panel">
        <div className="card-header">
          <div>
            <h2>Enter your sign-in code</h2>
            <p className="hint" style={{ marginTop: 4 }}>Open your authenticator app and type the 6-digit code for MGPS. No phone? Use one of your backup codes.</p>
          </div>
        </div>
        <form onSubmit={(e) => { e.preventDefault(); onSubmitCode?.(code); }}>
          <label className="login-code" style={{ display: 'grid', gap: 6 }}>
            Code
            <input inputMode="text" autoComplete="one-time-code" autoFocus value={code} maxLength={9}
              onChange={(e) => setCode(e.target.value)} placeholder="123456" required />
          </label>
          {loginError ? <p className="error">{loginError}</p> : null}
          <div className="actions">
            <button type="submit" className="primary" disabled={isLoggingIn || code.trim().length < 6}>{isLoggingIn ? 'Checking…' : 'Sign in'}</button>
            <button type="button" className="secondary" onClick={() => { setCode(''); onCancelCode?.(); }}>Back</button>
          </div>
        </form>
      </section>
    );
  }

  if (view === 'forgot-password' && canEmail) {
    return (
      <section className="card form-panel">
        <div className="card-header">
          <div>
            <p className="section-label">Sign-in help</p>
            <h3>Forgot your password?</h3>
          </div>
        </div>
        {resetState === 'sent' ? (
          <p className="notice" role="status" style={{ margin: 0 }}>
            If <strong>{resetEmail.trim()}</strong> has a login, an email with a reset link is on its way. The link works for 1 hour.
            No email after a few minutes? Check spam, or ask your school office for a password link.
          </p>
        ) : (
          <form onSubmit={sendReset}>
            <label style={{ display: 'grid', gap: 6 }}>
              Your sign-in email
              <input type="email" autoComplete="username" autoFocus required value={resetEmail}
                onChange={(e) => setResetEmail(e.target.value)} placeholder="name@example.com" />
            </label>
            {resetState === 'error' && <p className="error">Could not send just now. Try again in a minute, or ask your school office for a password link.</p>}
            <div className="actions">
              <button type="submit" className="primary" disabled={resetState === 'sending'}>{resetState === 'sending' ? 'Sending…' : 'Email me a reset link'}</button>
              <button type="button" className="secondary" onClick={() => { setView('login'); setResetState('idle'); }}>Back to sign in</button>
            </div>
          </form>
        )}
        {resetState === 'sent' && (
          <div className="actions">
            <button type="button" className="primary" onClick={() => { setView('login'); setResetState('idle'); }}>Back to sign in</button>
          </div>
        )}
      </section>
    );
  }

  if (view === 'forgot-password' && canEmail === null) {
    return <section className="card form-panel"><p className="muted" style={{ margin: 0 }}>One moment…</p></section>;
  }

  if (view === 'forgot-password') {
    // No email service: the school admin creates a one-time set-password link and shares it.
    return (
      <section className="card form-panel">
        <div className="card-header">
          <div>
            <p className="section-label">Sign-in help</p>
            <h3>Forgot your password?</h3>
          </div>
        </div>
        <ol style={{ margin: '0 0 4px', paddingLeft: 20, display: 'grid', gap: 8, lineHeight: 1.5 }}>
          <li>Contact your school office or school admin and ask for a <strong>password link</strong>.</li>
          <li>They will send you a link on WhatsApp or SMS. It works once and expires after 3 days.</li>
          <li>Open the link, choose a new password, then sign in here.</li>
        </ol>
        <p className="hint" style={{ marginTop: 8 }}>School admins: ask your head office for a link, or use “Change password” (the key icon next to Log out) if you can still sign in.</p>
        <div className="actions">
          <button type="button" className="primary" onClick={() => setView('login')}>Back to sign in</button>
        </div>
      </section>
    );
  }


  return (
    <section className="card form-panel">
      <div className="card-header">
        <div>
          <h2>Sign in</h2>
          <p className="hint" style={{ marginTop: 4 }}>Use the email and password your school or head office gave you.</p>
        </div>
      </div>

      <form onSubmit={handleLoginSubmit}>
        <div className="form-grid">
          <label>
            Email
            <input
              type="email"
              autoComplete="username"
              value={loginForm.email}
              onChange={(event) => updateLoginField('email', event.target.value)}
              placeholder="name@example.com"
              required
            />
          </label>

          <label>
            Password
            <input
              type="password"
              autoComplete="current-password"
              value={loginForm.password}
              onChange={(event) => updateLoginField('password', event.target.value)}
              required
            />
          </label>
        </div>

        {loginError ? <p className="error">{loginError}</p> : null}

        <div className="actions">
          <button type="submit" className="primary" disabled={isLoggingIn}>
            {isLoggingIn ? 'Signing in…' : 'Sign in'}
          </button>
          <button type="button" className="secondary" onClick={() => setView('forgot-password')}>
            Forgot password?
          </button>
        </div>
      </form>
    </section>
  );
}
