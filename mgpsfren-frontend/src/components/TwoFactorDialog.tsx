import { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { Copy } from 'lucide-react';
import Dialog from './ui/Dialog';
import { SkeletonRows } from './ui/States';
import { beginTwoFactorSetup, disableTwoFactor, enableTwoFactor, fetchTwoFactorStatus, resetUserTwoFactor, type TwoFactorStatus } from '../api';

type Step = 'status' | 'scan' | 'codes' | 'disable';

/** Turn two-step sign-in on or off for the signed-in person. */
export default function TwoFactorDialog({ onClose }: { onClose: () => void }) {
  const [status, setStatus] = useState<TwoFactorStatus | null>(null);
  const [step, setStep] = useState<Step>('status');
  const [setup, setSetup] = useState<{ secret: string; qr: string } | null>(null);
  const [code, setCode] = useState('');
  const [password, setPassword] = useState('');
  const [codes, setCodes] = useState<string[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);

  useEffect(() => { fetchTwoFactorStatus().then(setStatus).catch((e) => setError(e.message)); }, []);

  async function start() {
    setBusy(true); setError(null);
    try {
      const s = await beginTwoFactorSetup();
      const qr = await QRCode.toDataURL(s.otpauthUrl, { margin: 1, width: 200 });
      setSetup({ secret: s.secret, qr });
      setCode('');
      setStep('scan');
    } catch (e: any) { setError(e.message || 'Could not start.'); }
    finally { setBusy(false); }
  }

  async function confirm() {
    setBusy(true); setError(null);
    try {
      setCodes(await enableTwoFactor(code));
      setStep('codes');
    } catch (e: any) { setError(e.message || 'That code didn’t work.'); }
    finally { setBusy(false); }
  }

  async function turnOff() {
    setBusy(true); setError(null);
    try {
      await disableTwoFactor(password, code);
      setStatus({ enabled: false, backupCodesLeft: 0 });
      setStep('status'); setPassword(''); setCode('');
    } catch (e: any) { setError(e.message || 'Could not turn it off.'); }
    finally { setBusy(false); }
  }

  const footer = step === 'scan'
    ? <><button type="button" className="secondary" onClick={() => setStep('status')}>Back</button>
        <button type="button" className="primary" disabled={busy || code.replace(/\D/g, '').length !== 6} onClick={confirm}>{busy ? 'Checking…' : 'Turn on'}</button></>
    : step === 'disable'
      ? <><button type="button" className="secondary" onClick={() => setStep('status')}>Back</button>
          <button type="button" className="danger-button" disabled={busy || !password || !code} onClick={turnOff}>{busy ? 'Turning off…' : 'Turn off'}</button></>
      : step === 'codes'
        ? <button type="button" className="primary" onClick={() => { setStatus({ enabled: true, backupCodesLeft: codes.length }); setStep('status'); }}>I’ve saved them</button>
        : <button type="button" className="secondary" onClick={onClose}>Close</button>;

  return (
    <Dialog title="Two-step sign-in" size="sm" onClose={onClose} footer={footer}>
      {!status && !error ? <SkeletonRows rows={3} /> : step === 'status' ? (
        <div className="twofa">
          {status?.enabled ? (
            <>
              <p className="success" style={{ marginTop: 0 }}>On. Signing in asks for a code from your authenticator app.</p>
              <p className="hint">{status.backupCodesLeft} backup code{status.backupCodesLeft === 1 ? '' : 's'} left for when your phone isn’t with you.</p>
              <button type="button" className="secondary small" onClick={() => { setError(null); setCode(''); setStep('disable'); }}>Turn off</button>
            </>
          ) : (
            <>
              <p style={{ marginTop: 0 }}>Add a second step to signing in: after your password, a 6-digit code from an authenticator app on your phone (Google Authenticator, Microsoft Authenticator or similar).</p>
              <p className="hint">Strongly suggested for admins, principals and head office: someone who learns your password still can’t get in.</p>
              <button type="button" className="primary small" disabled={busy} onClick={start}>{busy ? 'Starting…' : 'Set up'}</button>
            </>
          )}
        </div>
      ) : step === 'scan' && setup ? (
        <div className="twofa">
          <p style={{ marginTop: 0 }}>1. In your authenticator app, add an account and scan this code.</p>
          <img src={setup.qr} alt="QR code for your authenticator app" width={200} height={200} className="twofa-qr" />
          <p className="hint">Can’t scan? Type this key instead:</p>
          <p className="twofa-key">
            <code>{setup.secret.replace(/(.{4})/g, '$1 ').trim()}</code>
            <button type="button" className="icon-button" aria-label="Copy key" title="Copy key" onClick={() => { void navigator.clipboard?.writeText(setup.secret); setCopied(true); }}><Copy size={15} /></button>
            {copied && <span className="hint">Copied</span>}
          </p>
          <label>2. Enter the 6-digit code it shows
            <input inputMode="numeric" autoComplete="one-time-code" maxLength={7} value={code} autoFocus
              onChange={(e) => setCode(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter' && code.replace(/\D/g, '').length === 6) void confirm(); }} />
          </label>
        </div>
      ) : step === 'codes' ? (
        <div className="twofa">
          <p className="success" style={{ marginTop: 0 }}>Two-step sign-in is on.</p>
          <p>Save these backup codes somewhere safe. Each works once if your phone is lost. They won’t be shown again.</p>
          <ul className="twofa-codes">{codes.map((c) => <li key={c}><code>{c.slice(0, 4)}-{c.slice(4)}</code></li>)}</ul>
          <button type="button" className="secondary small" onClick={() => { void navigator.clipboard?.writeText(codes.join('\n')); setCopied(true); }}>
            <Copy size={15} aria-hidden /> {copied ? 'Copied' : 'Copy codes'}
          </button>
        </div>
      ) : step === 'disable' ? (
        <div className="twofa form-grid">
          <label className="full">Your password<input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} /></label>
          <label className="full">A code from your app, or a backup code<input autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} /></label>
        </div>
      ) : null}
      {error && <p className="error">{error}</p>}
    </Dialog>
  );
}

/** Admin: clear someone's two-step sign-in when they have lost their phone and backup codes. */
export function ResetTwoFactorDialog({ user, schoolId, onClose }: {
  user: { userId: string; firstName: string; lastName?: string };
  schoolId?: string | null;
  onClose: () => void;
}) {
  const [state, setState] = useState<'ask' | 'busy' | 'done'>('ask');
  const [error, setError] = useState<string | null>(null);
  const name = `${user.firstName} ${user.lastName ?? ''}`.trim();
  return (
    <Dialog title="Reset two-step sign-in" size="sm" onClose={onClose}
      footer={state === 'done'
        ? <button type="button" className="primary" onClick={onClose}>Done</button>
        : <><button type="button" className="secondary" onClick={onClose}>Cancel</button>
            <button type="button" className="danger-button" disabled={state === 'busy'} onClick={async () => {
              setState('busy'); setError(null);
              try { await resetUserTwoFactor(user.userId, schoolId); setState('done'); }
              catch (e: any) { setError(e.message || 'Could not reset.'); setState('ask'); }
            }}>{state === 'busy' ? 'Resetting…' : 'Reset'}</button></>}>
      {state === 'done'
        ? <p className="success" style={{ margin: 0 }}>Done. {name} can sign in with just their password and set up two-step sign-in again.</p>
        : <p style={{ margin: 0 }}>Only do this after checking it really is {name} asking, for example by phone. They will sign in with just their password until they set it up again. This is recorded in the audit log.</p>}
      {error && <p className="error">{error}</p>}
    </Dialog>
  );
}
