import { useState } from 'react';
import { Phone } from 'lucide-react';
import { canSeePersonalData, revealStudentContact } from '../../api';

/**
 * A parent's phone number as the server sends it (masked, last four digits visible).
 * Office roles can press "Show" to fetch the full number for this one child; the server
 * logs every reveal. Others just see the masked number.
 */
export default function MaskedPhone({ studentId, phone, field = 'parentPhone' }: {
  studentId?: string | null;
  phone?: string | null;
  field?: 'parentPhone' | 'phone';
}) {
  const [full, setFull] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  if (!phone) return null;

  if (full) {
    return <a className="nowrap" href={`tel:${full}`}><Phone size={12} aria-hidden style={{ verticalAlign: -1 }} /> {full}</a>;
  }

  const reveal = async () => {
    if (!studentId) return;
    setBusy(true);
    try {
      const contact = await revealStudentContact(studentId);
      const value = contact[field];
      if (value) setFull(value); else setFailed(true);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  };

  return (
    <span className="nowrap masked-phone">
      <span aria-label={`Phone ending ${phone.replace(/\D/g, '')}`}>{phone}</span>
      {canSeePersonalData() && studentId && !failed && (
        <button type="button" className="link-button" onClick={reveal} disabled={busy} title="Shows the full number. This is recorded in the activity log.">
          {busy ? '…' : 'Show'}
        </button>
      )}
    </span>
  );
}
