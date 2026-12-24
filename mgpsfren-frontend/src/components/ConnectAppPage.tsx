import { useEffect, useState } from 'react';
import { Plug, ShieldCheck } from 'lucide-react';
import { connectApi, type ConnectRequest } from '../api';
import { BRAND_MARK, PRODUCT_NAME } from '../brand';

/** The parked request id, kept across the sign-in step (this tab only). */
export const CONNECT_KEY = 'mgps-connect-request';

/** Reads ?request= on /connect-app into this tab's storage, and returns what is pending. */
export function pendingConnectRequest(): string | null {
  try {
    if (window.location.pathname === '/connect-app') {
      const id = new URLSearchParams(window.location.search).get('request');
      if (id) sessionStorage.setItem(CONNECT_KEY, id);
    }
    return sessionStorage.getItem(CONNECT_KEY);
  } catch {
    return null;
  }
}

/**
 * Step 8: an outside AI app (Claude Desktop, Gemini CLI...) asks to read this person's school data through
 * MCP. They see which app, where it sends them back to, and what it can do, then Allow or Deny.
 */
export default function ConnectAppPage({ requestId, onDone }: { requestId: string; onDone: () => void }) {
  const [view, setView] = useState<ConnectRequest | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    connectApi.request(requestId).then(setView).catch((e) => setError(e instanceof Error ? e.message : 'This request has ended.'));
  }, [requestId]);

  async function answer(allow: boolean) {
    setBusy(true);
    setError(null);
    try {
      const { url } = allow ? await connectApi.approve(requestId) : await connectApi.deny(requestId);
      sessionStorage.removeItem(CONNECT_KEY);
      window.location.assign(url);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not answer the app.');
      setBusy(false);
    }
  }

  function leave() {
    sessionStorage.removeItem(CONNECT_KEY);
    window.history.replaceState({}, '', '/');
    onDone();
  }

  return (
    <div className="auth-page">
      <main className="auth-main">
        <div className="auth-brand">
          <span className="brand-mark" aria-hidden>{BRAND_MARK}</span>
          <div>
            <strong>Connect an AI app</strong>
            <span>{view ? `Signed in as ${view.signedInAs}` : PRODUCT_NAME}</span>
          </div>
        </div>
        <section className="card connect-app">
          {!view && !error && <p className="muted">Loading…</p>}
          {error && !view && (
            <>
              <p className="note error" role="alert">{error}</p>
              <button type="button" className="secondary" onClick={leave}>Go to the app</button>
            </>
          )}
          {view && (
            <>
              <h3><Plug size={18} aria-hidden /> {view.app} wants to read your school data</h3>
              <p>{view.scope}</p>
              <p className="muted">
                After you answer, you go back to <strong>{view.returnsTo}</strong>. If you did not just start this from an AI app
                on your own computer, press Deny.
              </p>
              <p className="muted"><ShieldCheck size={15} aria-hidden /> You can disconnect it any time in My Account → Connected AI apps.</p>
              {!view.allowed && <p className="note info" role="status">{view.reason}</p>}
              {error && <p className="note error" role="alert">{error}</p>}
              <div className="connect-actions">
                <button type="button" className="secondary" disabled={busy} onClick={() => answer(false)}>Deny</button>
                <button type="button" disabled={busy || !view.allowed} onClick={() => answer(true)}>Allow</button>
              </div>
            </>
          )}
        </section>
      </main>
    </div>
  );
}
