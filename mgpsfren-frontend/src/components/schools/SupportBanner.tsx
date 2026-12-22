import { useEffect, useState } from 'react';
import { Eye } from 'lucide-react';
import { endSupport, supportInfo } from '../../api';
import { navigate, pathFor } from '../../routes';

/** Shown on every screen while a support view is open (#40): whose branch, why, until when, and a way out. */
export default function SupportBanner() {
  const info = supportInfo();
  const [left, setLeft] = useState(() => (info ? Date.parse(info.session.expiresAt) - Date.now() : 0));
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!info) return;
    const t = setInterval(() => setLeft(Date.parse(info.session.expiresAt) - Date.now()), 15000);
    return () => clearInterval(t);
  }, [info?.session.id]); // eslint-disable-line react-hooks/exhaustive-deps

  async function end() {
    setBusy(true);
    const done = await endSupport();
    navigate(pathFor('School Management', done?.session.schoolId, 'operations'), { replace: true });
  }

  useEffect(() => { if (info && left <= 0) void end(); }, [left]); // eslint-disable-line react-hooks/exhaustive-deps

  if (!info) return null;
  const mins = Math.max(0, Math.ceil(left / 60000));
  return (
    <div className="support-banner" role="status">
      <Eye size={18} aria-hidden />
      <span><strong>Support view of {info.session.schoolName}</strong> · read-only · {mins} min left<small>Reason: {info.session.reason}</small></span>
      <button type="button" className="primary small" disabled={busy} onClick={end}>{busy ? 'Ending…' : 'End support view'}</button>
    </div>
  );
}
