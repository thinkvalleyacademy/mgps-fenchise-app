import { useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { timetableApi } from '../../api';
import type { TtGrid, TtLesson, TtSetup, TtSlot } from '../../api';
import Dialog from '../ui/Dialog';
import { DAY_LONG, hm, hmRange, sectionLabel } from './WeekGrid';

/** Edit one period of one section's week. Clashes come back from the server and are shown here. */
export function CellDialog({ setup, sectionId, day, slot, lesson, onClose, onSaved }: {
  setup: TtSetup; sectionId: string; day: number; slot: TtSlot; lesson?: TtLesson;
  onClose: () => void; onSaved: (g: TtGrid) => void;
}) {
  const section = setup.sections.find((s) => s.id === sectionId);
  const subjects = setup.subjects.filter((s) => !s.classId || s.classId === section?.classId);
  const [activity, setActivity] = useState(lesson?.activity ?? '');
  const [subjectId, setSubjectId] = useState(lesson?.subjectId ?? '');
  const [teacherId, setTeacherId] = useState(lesson?.teacherId ?? '');
  const [room, setRoom] = useState(lesson?.room ?? '');
  const [notes, setNotes] = useState(lesson?.notes ?? '');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const suggestions = Array.from(new Set([...subjects.map((s) => s.name), ...setup.activities]));

  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (!activity.trim()) { setErr('Say what happens in this period, e.g. Phonics'); return; }
    setBusy(true); setErr(null);
    try {
      onSaved(await timetableApi.saveCell(sectionId, { day, slotId: slot.id, activity: activity.trim(), subjectId: subjectId || null, teacherId: teacherId || null, room: room.trim() || undefined, notes: notes.trim() || undefined }));
    } catch (e2) { setErr(e2 instanceof Error ? e2.message : 'Could not save'); setBusy(false); }
  }

  async function clear() {
    if (!lesson) return;
    setBusy(true); setErr(null);
    try { await timetableApi.deleteLesson(lesson.id); onSaved(await timetableApi.section(sectionId)); }
    catch (e2) { setErr(e2 instanceof Error ? e2.message : 'Could not clear'); setBusy(false); }
  }

  return (
    <Dialog title={`${sectionLabel(section)} · ${DAY_LONG[day]}`} subtitle={`${slot.label}, ${hmRange(slot.start, slot.end)}`} size="sm" onClose={onClose}
      footer={<>
        {lesson && <button type="button" className="secondary" disabled={busy} onClick={clear}><Trash2 size={15} aria-hidden /> Clear</button>}
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="submit" form="tt-cell-form" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
      </>}>
      <form id="tt-cell-form" className="tt-form" onSubmit={save}>
        <label>Activity
          <input list="tt-activities" value={activity} maxLength={80} autoFocus onChange={(e) => {
            setActivity(e.target.value);
            const match = subjects.find((s) => s.name.toLowerCase() === e.target.value.trim().toLowerCase());
            if (match) setSubjectId(match.id);
          }} placeholder="e.g. Phonics" />
          <datalist id="tt-activities">{suggestions.map((a) => <option key={a} value={a} />)}</datalist>
        </label>
        {subjects.length > 0 && (
          <label>Subject <small className="hint">(optional, links it to the curriculum)</small>
            <select value={subjectId} onChange={(e) => setSubjectId(e.target.value)}>
              <option value="">None</option>
              {subjects.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </select>
          </label>
        )}
        <label>Teacher
          <select value={teacherId} onChange={(e) => setTeacherId(e.target.value)}>
            <option value="">No teacher</option>
            {setup.teachers.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
          </select>
        </label>
        <label>Room <small className="hint">(optional)</small>
          <input value={room} maxLength={40} onChange={(e) => setRoom(e.target.value)} placeholder="e.g. Activity room" />
        </label>
        <label>Note <small className="hint">(optional)</small>
          <input value={notes} maxLength={200} onChange={(e) => setNotes(e.target.value)} />
        </label>
        {err && <p className="error" role="alert">{err}</p>}
      </form>
    </Dialog>
  );
}

type SlotRow = { id?: string; label: string; start: string; end: string; kind: 'PERIOD' | 'BREAK' };

/** The school's bell schedule and working days. */
export function BellDialog({ setup, onClose, onSaved }: { setup: TtSetup; onClose: () => void; onSaved: (s: TtSetup) => void }) {
  const [rows, setRows] = useState<SlotRow[]>(setup.slots.map((s) => ({ id: s.id, label: s.label, start: s.start.slice(0, 5), end: s.end.slice(0, 5), kind: s.kind })));
  const [days, setDays] = useState<number[]>(setup.days);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const set = (i: number, patch: Partial<SlotRow>) => setRows((r) => r.map((x, j) => (j === i ? { ...x, ...patch } : x)));

  function addRow() {
    const last = rows[rows.length - 1];
    const start = last ? last.end : '09:00';
    const [h, m] = start.split(':').map(Number);
    const endMin = h * 60 + m + 30;
    const end = `${String(Math.floor(endMin / 60)).padStart(2, '0')}:${String(endMin % 60).padStart(2, '0')}`;
    setRows((r) => [...r, { label: `Period ${r.filter((x) => x.kind === 'PERIOD').length + 1}`, start, end, kind: 'PERIOD' }]);
  }

  async function save() {
    setBusy(true); setErr(null);
    try {
      let s = setup;
      if (days.join() !== setup.days.join()) s = await timetableApi.saveDays(days);
      s = await timetableApi.saveSlots(rows);
      onSaved(s);
    } catch (e) { setErr(e instanceof Error ? e.message : 'Could not save'); setBusy(false); }
  }

  async function template() {
    setBusy(true); setErr(null);
    try { onSaved(await timetableApi.playSchoolDay()); }
    catch (e) { setErr(e instanceof Error ? e.message : 'Could not set the periods'); setBusy(false); }
  }

  return (
    <Dialog title="Periods and days" subtitle={`Session ${setup.academicYear.name} · the same for every class`} size="lg" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy || rows.length === 0} onClick={save}>{busy ? 'Saving…' : 'Save'}</button></>}>
      <div className="tt-form">
        <fieldset className="acct-fieldset">
          <legend>School days</legend>
          <div className="chips">
            {[1, 2, 3, 4, 5, 6, 7].map((d) => (
              <label key={d} className="check"><input type="checkbox" checked={days.includes(d)}
                onChange={(e) => setDays((cur) => (e.target.checked ? [...cur, d].sort() : cur.filter((x) => x !== d)))} /> {DAY_LONG[d]}</label>
            ))}
          </div>
        </fieldset>

        {rows.length === 0 && (
          <div className="empty-state">
            <strong>No periods yet</strong>
            Start from a typical play-school morning (9:00–12:30, six periods and two breaks) and adjust, or add periods one by one.
            <div style={{ marginTop: 10 }}><button type="button" className="primary small" disabled={busy} onClick={template}>Use a play-school morning</button></div>
          </div>
        )}

        {rows.length > 0 && (
          <div className="table-wrap">
            <table className="module-table tt-bell">
              <thead><tr><th>Name</th><th>Starts</th><th>Ends</th><th>Type</th><th><span className="sr-only">Remove</span></th></tr></thead>
              <tbody>
                {rows.map((r, i) => (
                  <tr key={r.id ?? `new-${i}`}>
                    <td><input value={r.label} maxLength={30} aria-label="Period name" onChange={(e) => set(i, { label: e.target.value })} /></td>
                    <td><input type="time" value={r.start} aria-label="Starts" onChange={(e) => set(i, { start: e.target.value })} /></td>
                    <td><input type="time" value={r.end} aria-label="Ends" onChange={(e) => set(i, { end: e.target.value })} /></td>
                    <td>
                      <select value={r.kind} aria-label="Type" onChange={(e) => set(i, { kind: e.target.value as SlotRow['kind'] })}>
                        <option value="PERIOD">Period</option>
                        <option value="BREAK">Break</option>
                      </select>
                    </td>
                    <td><button type="button" className="secondary small" aria-label={`Remove ${r.label}`} onClick={() => setRows((x) => x.filter((_, j) => j !== i))}><Trash2 size={15} aria-hidden /></button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div><button type="button" className="secondary small" onClick={addRow}><Plus size={15} aria-hidden /> Add a period</button></div>
        <p className="muted small">A period that has lessons in the grid can't be removed or turned into a break until they are cleared.</p>
        {err && <p className="error" role="alert">{err}</p>}
      </div>
    </Dialog>
  );
}

export function CopyDialog({ setup, fromId, onClose, onDone }: { setup: TtSetup; fromId: string; onClose: () => void; onDone: (msg: string) => void }) {
  const from = setup.sections.find((s) => s.id === fromId);
  const [targets, setTargets] = useState<string[]>(() => setup.sections.filter((s) => s.id !== fromId && s.classId === from?.classId).map((s) => s.id));
  const [replace, setReplace] = useState(false);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  async function go() {
    if (targets.length === 0) { setErr('Choose at least one section'); return; }
    setBusy(true); setErr(null);
    try {
      const r = await timetableApi.copy(fromId, targets, replace);
      onDone(`Copied ${r.copied} lesson${r.copied === 1 ? '' : 's'}.${r.skippedTeachers ? ` ${r.skippedTeachers} had no free teacher, so the teacher was left blank: ${r.notes.slice(0, 3).join('; ')}${r.skippedTeachers > 3 ? '…' : ''}` : ''}`);
    } catch (e) { setErr(e instanceof Error ? e.message : 'Could not copy'); setBusy(false); }
  }

  return (
    <Dialog title={`Copy ${sectionLabel(from)}'s week`} size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy} onClick={go}>{busy ? 'Copying…' : 'Copy'}</button></>}>
      <div className="tt-form">
        <fieldset className="acct-fieldset">
          <legend>Copy to</legend>
          <div className="tt-copy-list">
            {setup.sections.filter((s) => s.id !== fromId).map((s) => (
              <label key={s.id} className="check"><input type="checkbox" checked={targets.includes(s.id)}
                onChange={(e) => setTargets((t) => (e.target.checked ? [...t, s.id] : t.filter((x) => x !== s.id)))} /> {sectionLabel(s)}</label>
            ))}
          </div>
        </fieldset>
        <label className="check"><input type="checkbox" checked={replace} onChange={(e) => setReplace(e.target.checked)} /> Replace what is already there (otherwise only empty periods are filled)</label>
        <p className="muted small">Teachers are copied only where they are free; a teacher can't be in two classes at once.</p>
        {err && <p className="error" role="alert">{err}</p>}
      </div>
    </Dialog>
  );
}
