import { useEffect, useState } from 'react';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { decideContactChange, fetchContactChanges, type ChildContacts, type ContactChange } from '../../api';

const ROWS: { label: string; name: keyof ChildContacts; phone?: keyof ChildContacts; rel?: keyof ChildContacts }[] = [
  { label: 'Emergency contact', name: 'emergencyName', phone: 'emergencyPhone', rel: 'emergencyRelation' },
  { label: 'Second guardian', name: 'guardian2Name', phone: 'guardian2Phone', rel: 'guardian2Relation' },
  { label: 'May collect', name: 'pickupPeople' },
];

function text(c: ChildContacts | null | undefined, r: typeof ROWS[number]) {
  if (!c || !c[r.name]) return '—';
  if (!r.phone) return String(c[r.name]);
  return `${c[r.name]}${c[r.rel!] ? ` (${c[r.rel!]})` : ''}${c[r.phone] ? ` · ${c[r.phone]}` : ''}`;
}

/** Parents' requested changes to emergency contacts and pickup lists, for the office to check. */
export default function ContactChangesDialog({ schoolId, onClose, onChanged }: { schoolId: string; onClose: () => void; onChanged: () => void }) {
  const [rows, setRows] = useState<ContactChange[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [reasons, setReasons] = useState<Record<string, string>>({});
  const [rowError, setRowError] = useState<Record<string, string>>({});

  function load() {
    setError(null);
    fetchContactChanges(schoolId).then(setRows).catch((e) => setError(e instanceof Error ? e.message : 'Could not load requests'));
  }
  useEffect(load, [schoolId]); // eslint-disable-line react-hooks/exhaustive-deps

  async function decide(r: ContactChange, approve: boolean) {
    setBusy(r.requestId);
    setRowError({ ...rowError, [r.requestId]: '' });
    try {
      await decideContactChange(r.requestId, approve, reasons[r.requestId]);
      setRows((list) => (list ?? []).filter((x) => x.requestId !== r.requestId));
      onChanged();
    } catch (e) {
      setRowError({ ...rowError, [r.requestId]: e instanceof Error ? e.message : 'Could not save' });
    } finally {
      setBusy(null);
    }
  }

  return (
    <Dialog title="Contact change requests" subtitle="Check each change with the family before approving. Approved changes update the child’s record at once."
      onClose={onClose} size="lg">
      {error ? <ErrorState message={error} onRetry={load} /> : !rows ? <SkeletonRows rows={3} /> : rows.length === 0 ? (
        <p className="hint">No changes waiting. Parents send these from My Account.</p>
      ) : rows.map((r) => {
        const changed = ROWS.filter((x) => text(r.current, x) !== text(r.proposed, x));
        return (
          <article key={r.requestId} className="ccr">
            <header>
              <strong>{r.studentName}</strong>
              <span className="hint">{[r.admissionNumber, r.className].filter(Boolean).join(' · ')}</span>
              <span className="hint">From {r.requestedByName ?? 'a parent'} · {new Date(r.createdAt).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' })}</span>
            </header>
            {r.parentNote && <p className="ccr-note">“{r.parentNote}”</p>}
            <table className="module-table ccr-table">
              <thead><tr><th /><th>On record</th><th>Requested</th></tr></thead>
              <tbody>
                {ROWS.map((x) => (
                  <tr key={x.label} className={changed.includes(x) ? 'ccr-changed' : undefined}>
                    <th scope="row">{x.label}</th>
                    <td style={{ whiteSpace: 'pre-line' }}>{text(r.current, x)}</td>
                    <td style={{ whiteSpace: 'pre-line' }}>{text(r.proposed, x)}{changed.includes(x) && <span className="badge" style={{ marginLeft: 6 }}>changed</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div className="ccr-actions">
              <input placeholder="Reason, if you decline (the parent sees it)" value={reasons[r.requestId] ?? ''}
                onChange={(e) => setReasons({ ...reasons, [r.requestId]: e.target.value })} maxLength={500} aria-label={`Reason for ${r.studentName}`} />
              <button type="button" className="secondary small" disabled={busy === r.requestId} onClick={() => decide(r, false)}>Decline</button>
              <button type="button" className="primary small" disabled={busy === r.requestId} onClick={() => decide(r, true)}>Approve and update</button>
            </div>
            {rowError[r.requestId] && <p className="error" style={{ margin: '8px 0 0' }}>{rowError[r.requestId]}</p>}
          </article>
        );
      })}
    </Dialog>
  );
}
