import { useEffect, useMemo, useRef, useState } from 'react';
import { Camera, ChevronLeft, ChevronRight, Trash2 } from 'lucide-react';
import { dailyApi, type ClassSheet, type DiaryInput, type DiaryRow, type Meal, type Mood } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { MEALS, MOODS, PhotoViewer, PrivateImage, dayLabel, downsizePhoto, hhmm, isoToday, shiftDay } from './shared';

type Draft = Record<string, DiaryInput>;

function toInput(r: DiaryRow): DiaryInput {
  const d = r.diary;
  return {
    studentId: r.studentId, mood: d?.mood ?? null, breakfast: d?.breakfast ?? null, lunch: d?.lunch ?? null, snack: d?.snack ?? null,
    napFrom: hhmm(d?.napFrom) || null, napTo: hhmm(d?.napTo) || null, napNote: d?.napNote ?? null, temperature: d?.temperature ?? null,
    medicine: d?.medicine ?? null, healthNote: d?.healthNote ?? null, teacherNote: d?.teacherNote ?? null
  };
}
const same = (a: DiaryInput, b: DiaryInput) => JSON.stringify(a) === JSON.stringify(b);

/** The teacher's diary for a whole class on one day: one card per child, saved together. */
export default function DiarySheet({ classId }: { classId: string }) {
  const [date, setDate] = useState(isoToday());
  const [sheet, setSheet] = useState<ClassSheet | null>(null);
  const [draft, setDraft] = useState<Draft>({});
  const [error, setError] = useState('');
  const [saved, setSaved] = useState('');
  const [busy, setBusy] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const [viewing, setViewing] = useState<{ path: string; alt: string } | null>(null);
  const [photoBust, setPhotoBust] = useState(0);

  useEffect(() => {
    let live = true;
    setSheet(null);
    setError('');
    setSaved('');
    dailyApi.sheet(classId, date).then((s) => {
      if (!live) return;
      setSheet(s);
      setDraft(Object.fromEntries(s.rows.map((r) => [r.studentId, toInput(r)])));
    }).catch((e) => live && setError(e.message || 'Could not load the diary'));
    return () => { live = false; };
  }, [classId, date, attempt]);

  const original = useMemo(() => Object.fromEntries((sheet?.rows ?? []).map((r) => [r.studentId, toInput(r)])), [sheet]);
  const changed = Object.keys(draft).filter((id) => original[id] && !same(draft[id], original[id]));
  const present = (sheet?.rows ?? []).filter((r) => r.attendance !== 'ABSENT' && r.attendance !== 'LEAVE');

  function set(id: string, patch: Partial<DiaryInput>) {
    setSaved('');
    setDraft((d) => ({ ...d, [id]: { ...d[id], ...patch } }));
  }
  function forAllPresent(patch: Partial<DiaryInput>) {
    setSaved('');
    setDraft((d) => {
      const next = { ...d };
      present.forEach((r) => { next[r.studentId] = { ...next[r.studentId], ...patch }; });
      return next;
    });
  }

  async function save() {
    if (changed.length === 0) return;
    setBusy(true);
    setError('');
    try {
      const entries = changed.map((id) => ({ ...draft[id], temperature: draft[id].temperature === null || (draft[id].temperature as any) === '' ? null : Number(draft[id].temperature) }));
      const s = await dailyApi.save(classId, date, entries);
      setSheet(s);
      setDraft(Object.fromEntries(s.rows.map((r) => [r.studentId, toInput(r)])));
      setSaved(`Saved ${entries.length} ${entries.length === 1 ? 'child' : 'children'}. Parents see it in the app.`);
    } catch (e: any) {
      setError(e.message || 'Could not save the diary');
    } finally {
      setBusy(false);
    }
  }

  async function addPhoto(row: DiaryRow, file?: File) {
    if (!file) return;
    setError('');
    try {
      const dataUrl = await downsizePhoto(file);
      await dailyApi.setPhoto(row.studentId, date, dataUrl);
      setSheet((s) => s && { ...s, rows: s.rows.map((r) => r.studentId === row.studentId ? { ...r, diary: { ...(r.diary ?? { ...toInput(r), date }), hasPhoto: true } } : r) });
      setPhotoBust((n) => n + 1);
    } catch (e: any) {
      setError(e.message || 'Could not add the photo');
    }
  }
  async function removePhoto(row: DiaryRow) {
    try {
      await dailyApi.removePhoto(row.studentId, date);
      setSheet((s) => s && { ...s, rows: s.rows.map((r) => r.studentId === row.studentId && r.diary ? { ...r, diary: { ...r.diary, hasPhoto: false } } : r) });
    } catch (e: any) {
      setError(e.message || 'Could not remove the photo');
    }
  }

  const oldest = shiftDay(isoToday(), -7);
  return (
    <div className="layout" style={{ gap: 12 }}>
      <div className="diary-toolbar">
        <div className="month-nav" style={{ margin: 0 }}>
          <button type="button" className="icon-button" aria-label="Previous day" disabled={date <= oldest}
            onClick={() => (changed.length === 0 || confirm('Leave without saving your changes?')) && setDate((x) => shiftDay(x, -1))}><ChevronLeft size={18} /></button>
          <strong>{dayLabel(date)}</strong>
          <button type="button" className="icon-button" aria-label="Next day" disabled={date >= isoToday()}
            onClick={() => (changed.length === 0 || confirm('Leave without saving your changes?')) && setDate((x) => shiftDay(x, 1))}><ChevronRight size={18} /></button>
        </div>
        {sheet && <span className="muted small">{sheet.written} of {sheet.rows.length} written</span>}
        <button type="button" className="primary" disabled={busy || changed.length === 0} onClick={save}>
          {busy ? 'Saving…' : changed.length ? `Save ${changed.length}` : 'Saved'}
        </button>
      </div>
      {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      {saved && <p className="success" role="status" style={{ margin: 0 }}>{saved}</p>}
      {sheet?.closedReason && <p className="note info" style={{ margin: 0 }}>School is closed on this day: {sheet.closedReason}.</p>}

      {!sheet && !error ? <SkeletonRows rows={5} height={56} label="Loading the diary" /> : !sheet ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : sheet.rows.length === 0 ? (
        <div className="empty-state"><strong>No children in this class</strong>Add students to the class first.</div>
      ) : (
        <>
          <div className="diary-bulk card">
            <span className="muted small">For all {present.length} present:</span>
            {(['breakfast', 'lunch', 'snack'] as const).map((meal) => (
              <label key={meal} className="diary-bulk-item">{meal === 'breakfast' ? 'Breakfast' : meal === 'lunch' ? 'Lunch' : 'Snack'}
                <select value="" onChange={(e) => e.target.value && forAllPresent({ [meal]: e.target.value as Meal })} aria-label={`Set ${meal} for all present`}>
                  <option value="">Set…</option>
                  {MEALS.map((m) => <option key={m.id} value={m.id}>{m.label}</option>)}
                </select>
              </label>
            ))}
            <label className="diary-bulk-item">Nap
              <input type="time" onChange={(e) => e.target.value && forAllPresent({ napFrom: e.target.value })} aria-label="Nap start for all present" />
              <input type="time" onChange={(e) => e.target.value && forAllPresent({ napTo: e.target.value })} aria-label="Nap end for all present" />
            </label>
          </div>

          <ul className="diary-list">
            {sheet.rows.map((r) => {
              const d = draft[r.studentId];
              const away = r.attendance === 'ABSENT' || r.attendance === 'LEAVE';
              const isOpen = open === r.studentId;
              const dirty = changed.includes(r.studentId);
              const first = r.studentName.split(' ')[0];
              return (
                <li key={r.studentId} className={`diary-row ${away ? 'away' : ''} ${dirty ? 'dirty' : ''}`}>
                  <div className="diary-row-head">
                    <div style={{ minWidth: 0 }}>
                      <strong>{r.studentName}</strong>
                      {away && <span className="status-pill inactive" style={{ marginLeft: 6 }}>{r.attendance === 'LEAVE' ? 'On leave' : 'Absent'}</span>}
                      {r.diary && !dirty && <span className="status-pill active" style={{ marginLeft: 6 }}>Written</span>}
                      {dirty && <span className="status-pill pending" style={{ marginLeft: 6 }}>Not saved</span>}
                    </div>
                    <div className="chips" role="radiogroup" aria-label={`${first}'s mood`}>
                      {MOODS.map((m) => (
                        <button key={m.id} type="button" role="radio" aria-checked={d.mood === m.id} title={m.label} aria-label={m.label}
                          className={`chip mood ${d.mood === m.id ? 'on' : ''}`} onClick={() => set(r.studentId, { mood: d.mood === m.id ? null : m.id as Mood })}>
                          {m.emoji}
                        </button>
                      ))}
                    </div>
                  </div>
                  <div className="diary-meals">
                    {(['breakfast', 'lunch', 'snack'] as const).map((meal) => (
                      <label key={meal}>{meal === 'breakfast' ? 'Breakfast' : meal === 'lunch' ? 'Lunch' : 'Snack'}
                        <select value={d[meal] ?? ''} onChange={(e) => set(r.studentId, { [meal]: (e.target.value || null) as Meal | null })}>
                          <option value="">—</option>
                          {MEALS.map((m) => <option key={m.id} value={m.id}>{m.label}</option>)}
                        </select>
                      </label>
                    ))}
                    <label>Nap from<input type="time" value={d.napFrom ?? ''} onChange={(e) => set(r.studentId, { napFrom: e.target.value || null })} /></label>
                    <label>to<input type="time" value={d.napTo ?? ''} onChange={(e) => set(r.studentId, { napTo: e.target.value || null })} /></label>
                  </div>
                  <input className="diary-note" placeholder={`A line for ${first}'s parents (optional)`} maxLength={2000}
                    value={d.teacherNote ?? ''} onChange={(e) => set(r.studentId, { teacherNote: e.target.value || null })} aria-label={`Note for ${first}'s parents`} />
                  <button type="button" className="link-button" aria-expanded={isOpen} onClick={() => setOpen(isOpen ? null : r.studentId)}>
                    {isOpen ? 'Fewer details' : 'Health, medicine and photo'}
                  </button>
                  {isOpen && (
                    <div className="diary-more">
                      <label>Temperature (°C)<input type="number" step="0.1" min={34} max={43} inputMode="decimal" value={d.temperature ?? ''}
                        onChange={(e) => set(r.studentId, { temperature: e.target.value === '' ? null : Number(e.target.value) })} /></label>
                      <label>Medicine given<input maxLength={300} value={d.medicine ?? ''} onChange={(e) => set(r.studentId, { medicine: e.target.value || null })} placeholder="Name, dose and time" /></label>
                      <label>Health note<input maxLength={500} value={d.healthNote ?? ''} onChange={(e) => set(r.studentId, { healthNote: e.target.value || null })} placeholder="e.g. a small scrape on the knee, cleaned" /></label>
                      <label>Nap note<input maxLength={200} value={d.napNote ?? ''} onChange={(e) => set(r.studentId, { napNote: e.target.value || null })} placeholder="e.g. slept well" /></label>
                      <div className="diary-photo-row">
                        {r.diary?.hasPhoto ? (
                          <>
                            <PrivateImage key={photoBust} path={`${dailyApi.diaryPhotoPath(r.studentId, date)}?v=${photoBust}`} alt={`${first} today`} className="thumb"
                              onClick={() => setViewing({ path: `${dailyApi.diaryPhotoPath(r.studentId, date)}?v=${photoBust}`, alt: `${first} today` })} />
                            <button type="button" className="secondary small" onClick={() => removePhoto(r)}><Trash2 size={14} aria-hidden /> Remove photo</button>
                          </>
                        ) : <PhotoPicker label={`Add a photo of ${first}`} onPick={(f) => addPhoto(r, f)} />}
                      </div>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
          {changed.length > 0 && (
            <div className="sticky-save">
              <span>{changed.length} not saved</span>
              <button type="button" className="primary" disabled={busy} onClick={save}>{busy ? 'Saving…' : 'Save diary'}</button>
            </div>
          )}
        </>
      )}
      {viewing && <PhotoViewer path={viewing.path} alt={viewing.alt} onClose={() => setViewing(null)} />}
    </div>
  );
}

export function PhotoPicker({ label, onPick, multiple }: { label: string; onPick: (file: File | undefined, all?: File[]) => void; multiple?: boolean }) {
  const ref = useRef<HTMLInputElement>(null);
  return (
    <>
      <button type="button" className="secondary small" onClick={() => ref.current?.click()}><Camera size={14} aria-hidden /> {label}</button>
      <input ref={ref} type="file" accept="image/*" capture={multiple ? undefined : 'environment'} multiple={multiple} hidden
        onChange={(e) => { const list = Array.from(e.target.files ?? []); onPick(list[0], list); e.target.value = ''; }} />
    </>
  );
}
