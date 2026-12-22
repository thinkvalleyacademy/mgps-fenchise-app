import { useEffect, useState } from 'react';
import { Eye } from 'lucide-react';
import { endSupport, supportInfo } from '../../api';
import { navigate, pathFor } from '../../routes';

/** Shown on every screen while a support view is open (#40): whose branch, why, until when, and a way out. */
export default function SupportBanner() {
  const info = supportInfo();
  const [, tick] = useState(0);
  const [busy, setBusy] = useState(false);
  const left = info ? Date.parse(info.session.expiresAt) - Date.now() : null;

  useEffect(() => {
    if (!info) return;
    const t = setInterval(() => tick((n) => n + 1), 15000);
    return () => clearInterval(t);
  }, [info?.session.id]); // eslint-disable-line react-hooks/exhaustive-deps

  async function end() {
    setBusy(true);
    const done = await endSupport();
    setBusy(false);
    navigate(pathFor('School Management', done?.session.schoolId, 'operations'), { replace: true });
  }

  // Time is up: go back to head office (the server has already stopped the token).
  useEffect(() => { if (left !== null && left <= 0 && !busy) void end(); }, [left !== null && left <= 0]); // eslint-disable-line react-hooks/exhaustive-deps

  if (!info || left === null) return null;
  const mins = Math.max(1, Math.ceil(left / 60000));
  return (
    <div className="support-banner" role="status">
      <Eye size={18} aria-hidden />
      <span><strong>Support view of {info.session.schoolName}</strong> · read-only · about {mins} min left<small>Reason: {info.session.reason}</small></span>
      <button type="button" className="primary small" disabled={busy} onClick={end}>{busy ? 'Ending…' : 'End support view'}</button>
    </div>
  );
}
