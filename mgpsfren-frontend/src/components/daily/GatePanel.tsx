import { useEffect, useState } from 'react';
import { Search, ShieldCheck, ShieldAlert, UserCheck } from 'lucide-react';
import { dailyApi, type ChildHit, type GateDay, type PickupCard } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { PickupKey, clock } from './shared';

/**
 * At the gate: find the child, see who may collect them, and record who did. Someone not
 * on the list needs a note, and the admin and principal are told.
 */
export default function GatePanel({ schoolId, classId }: { schoolId: string; classId?: string }) {
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<ChildHit[] | null>(null);
  const [card, setCard] = useState<PickupCard | null>(null);
  const [day, setDay] = useState<GateDay | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [who, setWho] = useState('');
  const [relation, setRelation] = useState('');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState('');
  const [onlyClass, setOnlyClass] = useState(!!classId);

  useEffect(() => {
    setDay(null);
    dailyApi.gate(schoolId, onlyClass ? classId : undefined).then(setDay).catch((e) => setError(e.message || 'Could not load today'));
  }, [schoolId, classId, onlyClass, attempt]);

  useEffect(() => {
    const term = q.trim();
    if (term.length < 2) { setHits(null); return; }
    const t = setTimeout(() => dailyApi.search(schoolId, term).then(setHits).catch((e) => setError(e.message)), 250);
    return () => clearTimeout(t);
  }, [q, schoolId]);

  async function choose(studentId: string) {
    setError('');
    setDone('');
    setWho(''); setRelation(''); setNote('');
    try {
      setCard(await dailyApi.card(studentId));
    } catch (e: any) {
      setError(e.message || 'Could not open the child');
    }
  }

  const listed = card?.approved.find((p) => PickupKey(p.name) === PickupKey(who));
  const needsNote = !!who.trim() && !listed;

  async function record(e: React.FormEvent) {
    e.preventDefault();
    if (!card) return;
    setBusy(true);
    setError('');
    try {
      const log = await dailyApi.recordPickup({ studentId: card.studentId, collectedBy: who.trim(), relation: (listed?.relation ?? relation) || undefined, note: note.trim() || undefined });
      setDone(`${card.studentName} collected by ${log.collectedBy} at ${clock(log.pickedAt)}.${log.authorised ? '' : ' The admin has been told.'} Parents have been notified.`);
      setCard(null); setQ(''); setHits(null);
      setAttempt((n) => n + 1);
    } catch (err: any) {
      setError(err.message || 'Could not record the pickup');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="gate-layout">
      <div className="layout" style={{ gap: 12 }}>
        <div className="card layout" style={{ gap: 10 }}>
          <label className="field gate-search"><span><Search size={15} aria-hidden /> Find a child</span>
            <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Name or admission number" autoComplete="off" />
          </label>
          {hits && (hits.length === 0 ? <p className="muted small" style={{ margin: 0 }}>No child matches “{q}”.</p> : (
            <ul className="gate-hits">
              {hits.map((h) => (
                <li key={h.studentId}>
                  <button type="button" className={`gate-hit ${card?.studentId === h.studentId ? 'on' : ''}`} onClick={() => choose(h.studentId)}>
                    <strong>{h.studentName}</strong>
                    <span className="muted small">{[h.className, h.admissionNumber].filter(Boolean).join(' · ')}</span>
                    {h.collected ? <span className="status-pill paid">Gone home</span> : h.attendance === 'ABSENT' ? <span className="status-pill inactive">Absent</span> : null}
                  </button>
                </li>
              ))}
            </ul>
          ))}
        </div>
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
        {done && <p className="success" role="status" style={{ margin: 0 }}>{done}</p>}

        {card && (
          <form className="card layout gate-card" style={{ gap: 10 }} onSubmit={record}>
            <div>
              <h3 style={{ margin: 0 }}>{card.studentName}</h3>
              <p className="muted small" style={{ margin: 0 }}>{[card.className, card.admissionNumber && `Adm. ${card.admissionNumber}`, card.attendance === 'ABSENT' ? 'Marked absent today' : card.attendance === 'PRESENT' ? 'Present today' : null].filter(Boolean).join(' · ')}</p>
            </div>
            {card.today.length > 0 && card.today.map((l) => (
              <p key={l.logId} className="note info" style={{ margin: 0 }}>Already collected at {clock(l.pickedAt)} by {l.collectedBy}.</p>
            ))}
            <div>
              <p className="section-label" style={{ margin: '0 0 6px' }}>Allowed to collect</p>
              {card.approved.length === 0 ? <p className="muted small">Nobody is on the list. Ask the office to add the parents and pickup people to the child’s profile.</p> : (
                <ul className="approved-list">
                  {card.approved.map((p) => (
                    <li key={p.name}>
                      <button type="button" className={`approved-person ${listed?.name === p.name ? 'on' : ''}`} onClick={() => { setWho(p.name); setRelation(p.relation ?? ''); }}>
                        <UserCheck size={16} aria-hidden />
                        <span><strong>{p.name}</strong>{p.relation ? ` · ${p.relation}` : ''}</span>
                        {p.phone && <span className="muted small">{p.phone}</span>}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
            <div className="form-row-2">
              <label className="field">Collected by<input required maxLength={160} value={who} onChange={(e) => setWho(e.target.value)} placeholder="Tap a name above or type" /></label>
              <label className="field">Relation<input maxLength={60} value={listed?.relation ?? relation} disabled={!!listed} onChange={(e) => setRelation(e.target.value)} placeholder="e.g. Uncle" /></label>
            </div>
            {who.trim() && (listed
              ? <p className="gate-verdict ok"><ShieldCheck size={18} aria-hidden /> {listed.name} is on the list.</p>
              : <p className="gate-verdict warn"><ShieldAlert size={18} aria-hidden /> Not on the list. Check with a parent by phone before handing over, and note who confirmed.</p>)}
            {needsNote && (
              <label className="field">Note (required)<input required maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="e.g. Mother confirmed by phone at 1:10 pm" /></label>
            )}
            <div className="actions" style={{ justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="secondary" onClick={() => setCard(null)}>Cancel</button>
              <button type="submit" className="primary" disabled={busy || !who.trim() || (needsNote && !note.trim())}>{busy ? 'Saving…' : 'Hand over'}</button>
            </div>
          </form>
        )}
      </div>

      <section className="card layout" style={{ gap: 10 }} aria-label="Today at the gate">
        <div className="gate-summary-head">
          <h3 style={{ margin: 0 }}>Today</h3>
          {classId && (
            <label className="muted small"><input type="checkbox" checked={onlyClass} onChange={(e) => setOnlyClass(e.target.checked)} /> This class only</label>
          )}
        </div>
        {!day ? (error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : <SkeletonRows rows={4} label="Loading today" />) : (
          <>
            <div className="summary-strip">
              <div><span>Present</span><strong>{day.present}</strong></div>
              <div className="ok"><span>Gone home</span><strong>{day.collected}</strong></div>
              <div className={day.waiting.length ? '' : 'ok'}><span>Still here</span><strong>{day.waiting.length}</strong></div>
              {day.flagged > 0 && <div className="due"><span>Not on list</span><strong>{day.flagged}</strong></div>}
            </div>
            {day.waiting.length > 0 && (
              <details open={day.waiting.length <= 8}>
                <summary>Still in school ({day.waiting.length})</summary>
                <ul className="gate-hits">
                  {day.waiting.map((h) => (
                    <li key={h.studentId}><button type="button" className="gate-hit" onClick={() => choose(h.studentId)}><strong>{h.studentName}</strong><span className="muted small">{h.className}</span></button></li>
                  ))}
                </ul>
              </details>
            )}
            {day.logs.length === 0 ? <p className="muted small" style={{ margin: 0 }}>Nobody collected yet.</p> : (
              <ul className="gate-log">
                {day.logs.map((l) => (
                  <li key={l.logId} className={l.authorised ? '' : 'flagged'}>
                    <span className="nowrap">{clock(l.pickedAt)}</span>
                    <span><strong>{l.studentName}</strong> <span className="muted small">{l.className}</span><br />
                      {l.collectedBy}{l.relation ? ` (${l.relation})` : ''}{!l.authorised && <> · <span className="status-pill pending">Not on list</span> <span className="muted small">{l.note}</span></>}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </>
        )}
      </section>
    </div>
  );
}
