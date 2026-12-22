import { useEffect, useState } from 'react';
import { AlertTriangle, UserCheck } from 'lucide-react';
import { timetableApi } from '../../api';
import type { TtPerson, TtSubDay } from '../../api';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { addDays, isoDay } from './WeekGrid';

type Row = TtSubDay['lessons'][number];

/** Cover for a day: who is on leave, their lessons, and who takes each one. */
export default function Substitutions() {
  const [date, setDate] = useState(isoDay(new Date()));
  const [data, setData] = useState<TtSubDay | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [onlyLeave, setOnlyLeave] = useState(true);
  const [arranging, setArranging] = useState<Row | null>(null);
  const [busy, setBusy] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    setData(null); setError(null);
    timetableApi.subDay(date).then((d) => { if (live) setData(d); }).catch((e) => { if (live) setError(e instanceof Error ? e.message : 'Could not load'); });
    return () => { live = false; };
  }, [date, attempt]);

  async function remove(id: string) {
    setBusy(id);
    try { setData(await timetableApi.removeSub(id)); } catch (e) { setError(e instanceof Error ? e.message : 'Could not remove'); } finally { setBusy(null); }
  }

  const rows = (data?.lessons ?? []).filter((r) => !onlyLeave || r.teacherOnLeave || r.substitution);
  const pretty = new Date(`${date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

  return (
    <section className="card tt-subs">
      <div className="tt-subs-bar">
        <button type="button" className="secondary small" onClick={() => setDate(addDays(date, -1))}>← Previous day</button>
        <label className="tt-date-pick"><span className="sr-only">Date</span><input type="date" value={date} onChange={(e) => e.target.value && setDate(e.target.value)} /></label>
        <button type="button" className="secondary small" onClick={() => setDate(addDays(date, 1))}>Next day →</button>
      </div>

      {error && !data ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : !data ? <SkeletonRows rows={4} label="Loading cover" /> : !data.schoolDay ? (
        <div className="empty-state"><strong>No school on {pretty}</strong>Choose another day.</div>
      ) : (
        <>
          <div className="tt-leave">
            {data.onLeave.length === 0 ? <p className="muted">Nobody is on approved leave on {pretty}.</p> : (
              <p><AlertTriangle size={15} aria-hidden /> <span>On leave {pretty}: <strong>{data.onLeave.map((p) => p.name).join(', ')}</strong>.</span>
                {data.needsCover > 0 ? <><span className="error-inline">{data.needsCover} lesson{data.needsCover > 1 ? 's' : ''} still need{data.needsCover > 1 ? '' : 's'} cover.</span></> : ' All their lessons are covered.'}</p>
            )}
            <label className="check"><input type="checkbox" checked={!onlyLeave} onChange={(e) => setOnlyLeave(!e.target.checked)} /> Show every lesson that day</label>
          </div>

          {rows.length === 0 ? (
            <div className="empty-state"><strong>{onlyLeave ? 'Nothing to cover' : 'No lessons with a teacher this day'}</strong>{onlyLeave ? 'Tick "Show every lesson" to arrange cover for anyone else.' : 'Add teachers to the timetable first.'}</div>
          ) : (
            <div className="table-wrap">
              <table className="module-table">
                <thead><tr><th>Time</th><th>Class</th><th>Activity</th><th>Teacher</th><th>Cover</th></tr></thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.lessonId}>
                      <td className="nowrap">{r.slotLabel}<div className="muted small">{r.time}</div></td>
                      <td>{r.sectionName}</td>
                      <td>{r.activity}</td>
                      <td>{r.teacherName}{r.teacherOnLeave && <div><span className="badge warning">On leave</span></div>}</td>
                      <td>
                        {r.substitution ? (
                          <div>
                            <span className="good-inline"><UserCheck size={14} aria-hidden /> {r.substitution.substituteName}</span>
                            {r.substitution.reason && <div className="muted small">{r.substitution.reason}</div>}
                            {data.canManage && <button type="button" className="link-button" disabled={busy === r.substitution.id} onClick={() => remove(r.substitution!.id)}>Remove</button>}
                          </div>
                        ) : data.canManage ? (
                          <button type="button" className={r.teacherOnLeave ? 'primary small' : 'secondary small'} onClick={() => setArranging(r)}>Arrange cover</button>
                        ) : <span className="muted">—</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}

      {arranging && <CoverDialog row={arranging} date={date} onClose={() => setArranging(null)} onSaved={(d) => { setData(d); setArranging(null); }} />}
    </section>
  );
}

function CoverDialog({ row, date, onClose, onSaved }: { row: Row; date: string; onClose: () => void; onSaved: (d: TtSubDay) => void }) {
  const [free, setFree] = useState<TtPerson[] | null>(null);
  const [who, setWho] = useState('');
  const [reason, setReason] = useState(row.teacherOnLeave ? `${row.teacherName} on leave` : '');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    timetableApi.free(date, row.slotId).then((f) => { setFree(f); if (f.length === 1) setWho(f[0].id); }).catch((e) => setErr(e instanceof Error ? e.message : 'Could not load free teachers'));
  }, [date, row.slotId]);

  async function save() {
    if (!who) { setErr('Choose who will take the class'); return; }
    setBusy(true); setErr(null);
    try { onSaved(await timetableApi.addSub({ lessonId: row.lessonId, date, substituteId: who, reason: reason.trim() || undefined })); }
    catch (e) { setErr(e instanceof Error ? e.message : 'Could not arrange cover'); setBusy(false); }
  }

  return (
    <Dialog title={`Cover ${row.sectionName} · ${row.slotLabel}`} subtitle={`${row.activity} · ${row.time} · usually ${row.teacherName}`} size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy || !free?.length} onClick={save}>{busy ? 'Saving…' : 'Arrange cover'}</button></>}>
      <div className="tt-form">
        {!free ? <SkeletonRows rows={2} label="Finding free teachers" /> : free.length === 0 ? (
          <p className="error-inline">No teacher is free in this period. Everyone is teaching, already covering, or on leave.</p>
        ) : (
          <fieldset className="acct-fieldset">
            <legend>Free in this period</legend>
            {free.map((t) => (
              <label key={t.id} className="check"><input type="radio" name="cover" checked={who === t.id} onChange={() => setWho(t.id)} /> {t.name}</label>
            ))}
          </fieldset>
        )}
        <label>Reason <small className="hint">(optional)</small>
          <input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} />
        </label>
        <p className="muted small">The teacher gets a notification. Parents see the cover on the class timetable.</p>
        {err && <p className="error" role="alert">{err}</p>}
      </div>
    </Dialog>
  );
}
