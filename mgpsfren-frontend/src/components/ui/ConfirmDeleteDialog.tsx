import { useState, type ReactNode } from 'react';
import Dialog from './Dialog';

/**
 * Deleting a person's record can't be undone, so the admin types the name to confirm.
 * The comparison ignores case and extra spaces.
 */
export default function ConfirmDeleteDialog({ title, name, children, confirmLabel = 'Delete', onConfirm, onClose }: {
  title: string;
  /** What the admin must type, usually the person's name. */
  name: string;
  children?: ReactNode;
  confirmLabel?: string;
  onConfirm: () => Promise<void>;
  onClose: () => void;
}) {
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const norm = (v: string) => v.trim().replace(/\s+/g, ' ').toLowerCase();
  const matches = norm(typed) === norm(name) && norm(name) !== '';

  async function confirm() {
    if (!matches) return;
    setBusy(true);
    setError(null);
    try {
      await onConfirm();
      onClose();
    } catch (e: any) {
      setError(e?.message || 'Could not delete. Please try again.');
      setBusy(false);
    }
  }

  return (
    <Dialog title={title} size="sm" onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="danger-button" disabled={!matches || busy} onClick={confirm}>{busy ? 'Deleting…' : confirmLabel}</button>
      </>}>
      {children}
      <p style={{ margin: 0 }}>This can’t be undone. The deletion is recorded in the activity log.</p>
      <label className="field"><span>Type <strong>{name}</strong> to confirm</span>
        <input autoFocus value={typed} onChange={(e) => setTyped(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter') confirm(); }} autoComplete="off" />
      </label>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
