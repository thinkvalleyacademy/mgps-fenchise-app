import { useState } from 'react';
import { Building2, Check, ChevronDown } from 'lucide-react';
import { branchAccessApi, type MyBranch } from '../api';
import Dialog from './ui/Dialog';

/**
 * The branch and session in the top bar (#63). For someone who runs more than one branch it opens a list of their
 * branches; picking one starts a session there and reloads the app, so nothing from the last branch stays on screen.
 */
export default function BranchSwitcher({ label, branches, variant }: { label: string; branches: MyBranch[]; variant: 'pill' | 'line' }) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const canSwitch = branches.length > 1;

  if (!canSwitch) {
    return variant === 'pill'
      ? <span className="context-pill" title={label}><Building2 size={14} aria-hidden /><span>{label}</span></span>
      : <p className="page-context">{label}</p>;
  }

  async function go(b: MyBranch) {
    if (b.current) { setOpen(false); return; }
    setBusy(b.schoolId);
    setError(null);
    try {
      await branchAccessApi.switchTo(b.schoolId);
      window.location.assign('/dashboard');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not switch branch');
      setBusy(null);
    }
  }

  return (
    <>
      {variant === 'pill' ? (
        <button type="button" className="context-pill switchable" title={`${label}. Switch branch`} aria-haspopup="dialog" onClick={() => setOpen(true)}>
          <Building2 size={14} aria-hidden /><span>{label}</span><ChevronDown size={14} aria-hidden />
        </button>
      ) : (
        <button type="button" className="page-context switchable" aria-haspopup="dialog" onClick={() => setOpen(true)}>
          {label} <ChevronDown size={13} aria-hidden />
        </button>
      )}
      {open && (
        <Dialog title="Switch branch" subtitle={`You run ${branches.length} branches`} size="sm" onClose={() => setOpen(false)}>
          <ul className="branch-list">
            {branches.map((b) => (
              <li key={b.schoolId}>
                <button type="button" className={`branch-option ${b.current ? 'current' : ''}`} disabled={!!busy || !b.open} aria-current={b.current || undefined} onClick={() => go(b)}>
                  <span>
                    <strong>{b.name}</strong>
                    <span className="hint">{[b.city, b.home ? 'Your own branch' : null, !b.open ? 'Suspended or closed' : null].filter(Boolean).join(' · ')}</span>
                  </span>
                  {b.current ? <Check size={18} aria-label="Current branch" /> : busy === b.schoolId ? <span className="hint">Opening…</span> : null}
                </button>
              </li>
            ))}
          </ul>
          {error && <p className="error">{error}</p>}
        </Dialog>
      )}
    </>
  );
}
