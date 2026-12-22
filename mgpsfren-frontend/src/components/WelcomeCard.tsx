import { useState } from 'react';
import { Sparkles, X } from 'lucide-react';
import { HOW_TO } from './AccountPage';

const key = (userId: string) => `mgps-welcomed-${userId}`;

/**
 * First sign-in on this device: three things to do first for your role, and where help lives.
 * Dismissed once, it stays away (per person, per device).
 */
export default function WelcomeCard({ userId, firstName, roles, onOpenHelp }: {
  userId: string; firstName?: string; roles: string[]; onOpenHelp: () => void;
}) {
  const [hidden, setHidden] = useState(() => !!localStorage.getItem(key(userId)));
  const role = roles.find((r) => HOW_TO[r]);
  if (hidden || !role) return null;
  const close = () => { localStorage.setItem(key(userId), new Date().toISOString()); setHidden(true); };
  return (
    <section className="card welcome-card" aria-label="Getting started">
      <button type="button" className="icon-button welcome-close" aria-label="Close getting started" onClick={close}><X size={16} /></button>
      <h3><Sparkles size={18} aria-hidden /> Welcome{firstName ? `, ${firstName}` : ''}. Here is where to start</h3>
      <ol>{HOW_TO[role].map((t) => <li key={t}>{t}</li>)}</ol>
      <div className="actions" style={{ margin: 0, justifyContent: 'flex-start' }}>
        <button type="button" className="primary small" onClick={close}>Got it</button>
        <button type="button" className="secondary small" onClick={() => { close(); onOpenHelp(); }}>More help in My account</button>
      </div>
    </section>
  );
}
