import { useState } from 'react';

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
  const [loginMode, setLoginMode] = useState<'client' | 'partner'>('partner');

  if (view === 'forgot-password') {
    // There is no email service, so we don't pretend to send one. The school admin
    // creates a one-time set-password link from User Management and shares it.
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
          <h2>{loginMode === 'client' ? 'Head office sign in' : 'School sign in'}</h2>
          <p className="hint" style={{ marginTop: 4 }}>Use the email and password your school gave you.</p>
        </div>
      </div>

      <form onSubmit={handleLoginSubmit}>
        <div className="form-grid">
          <label className="full">
            Access mode
            <div style={{ display: 'flex', gap: '8px', marginTop: '8px' }}>
              <button
                type="button"
                className={loginMode === 'client' ? 'primary' : 'secondary'}
                onClick={() => {
                  setLoginMode('client');
                  updateLoginField('schoolCode', 'THINKVALLEY_ACADEMY_FREN');
                }}
                style={{ flex: 1 }}
              >
                Client / Super Admin
              </button>
              <button
                type="button"
                className={loginMode === 'partner' ? 'primary' : 'secondary'}
                onClick={() => {
                  setLoginMode('partner');
                  if (loginForm.schoolCode === 'THINKVALLEY_ACADEMY_FREN') {
                    updateLoginField('schoolCode', '');
                  }
                }}
                style={{ flex: 1 }}
              >
                Partner / Tenant
              </button>
            </div>
            <p className="hint" style={{ marginTop: '6px' }}>
              {loginMode === 'client'
                ? 'Client login uses the fixed super-admin tenant THINKVALLEY_ACADEMY_FREN.'
                : 'Partner login uses the school-specific tenant database.'}
            </p>
          </label>

          <label className="full">
            School Code (Optional)
            <input
              value={loginForm.schoolCode}
              onChange={(event) => updateLoginField('schoolCode', event.target.value)}
              placeholder={loginMode === 'client' ? 'THINKVALLEY_ACADEMY_FREN' : 'e.g. MGPS-PUNE-01'}
              disabled={loginMode === 'client'}
            />
            {loginForm.schoolCode && (
              <p className="hint" style={{ color: 'var(--accent)', marginTop: '4px' }}>
                Logging in to: <strong>Verified School Partition</strong>
              </p>
            )}
          </label>

          <label>
            Email / Username
            <input
              type="text"
              value={loginForm.email}
              onChange={(event) => updateLoginField('email', event.target.value)}
              placeholder="user@mgps.example"
              required
            />
          </label>

          <label>
            Password
            <input
              type="password"
              value={loginForm.password}
              onChange={(event) => updateLoginField('password', event.target.value)}
              placeholder="••••••••"
              required
            />
          </label>
        </div>

        {loginError ? <p className="error">{loginError}</p> : null}

        <div className="actions">
          <button type="submit" className="primary" disabled={isLoggingIn}>
            {isLoggingIn ? 'Verifying...' : 'Sign In'}
          </button>
          <button type="button" className="secondary" onClick={() => setView('forgot-password')}>
            Forgot password?
          </button>
          {loginMode === 'client' && (
            <button
              type="button"
              className="secondary"
              onClick={() => { window.location.href = '/setup/superadmin'; }}
            >
              Sign Up
            </button>
          )}
        </div>

        <div style={{ marginTop: '24px', padding: '16px', borderRadius: '12px', background: 'var(--surface-2)', border: '1px solid var(--border)' }}>
          <p className="hint" style={{ margin: 0, fontSize: '0.8rem' }}>
            <strong>Security Notice:</strong> This session is encrypted. If you are an admin of a franchise school, please provide your school code for direct access.
          </p>
        </div>
      </form>
    </section>
  );
}
