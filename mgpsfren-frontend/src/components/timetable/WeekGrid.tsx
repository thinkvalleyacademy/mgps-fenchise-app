import { useEffect, useState } from 'react';
import { ChevronLeft, ChevronRight, Plus, Repeat } from 'lucide-react';
import type { TtGrid, TtLesson, TtSlot } from '../../api';

export const DAY_SHORT = ['', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
export const DAY_LONG = ['', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];

/** 09:30 → 9:30 */
/** "13:30" → "1:30 pm". */
export const hm = (t: string) => {
  const [h, m] = t.split(':').map(Number);
  return `${((h + 11) % 12) + 1}:${String(m).padStart(2, '0')} ${h < 12 ? 'am' : 'pm'}`;
};

/** "9:00–9:40 am", or "11:40 am–12:20 pm" when the range crosses noon. */
export const hmRange = (a: string, b: string) => {
  const [x, y] = [hm(a), hm(b)];
  return x.slice(-2) === y.slice(-2) ? `${x.slice(0, -3)}–${y}` : `${x}–${y}`;
};

export function isoDay(d: Date) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export function addDays(iso: string, n: number) {
  const d = new Date(`${iso}T00:00:00`);
  d.setDate(d.getDate() + n);
  return isoDay(d);
}

/** Today's weekday as 1 (Mon) … 7 (Sun). */
/** "LKG" + "A" reads "LKG A"; a section already named "LKG A" is not doubled. */
export function sectionLabel(s?: { className: string; name: string }) {
  if (!s) return '';
  return s.name.toLowerCase().startsWith(s.className.toLowerCase()) ? s.name : `${s.className} ${s.name}`.trim();
}

export function todayDow() {
  const d = new Date().getDay();
  return d === 0 ? 7 : d;
}

function dateOf(weekOf: string, day: number) {
  return new Date(`${addDays(weekOf, day - 1)}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
}

/**
 * A week as days × periods. Desktop: a table with periods down the side. Phones: one day at a time.
 * Cover arranged for this week shows on the lesson it replaces.
 */
export default function WeekGrid({ grid, show, onCell, onWeek }: {
  grid: TtGrid;
  /** What each cell names besides the activity: the teacher (section view) or the class (teacher view). */
  show: 'teacher' | 'section';
  onCell?: (day: number, slot: TtSlot, lesson?: TtLesson) => void;
  onWeek?: (weekOf: string) => void;
}) {
  const [day, setDay] = useState(() => (grid.days.includes(todayDow()) ? todayDow() : grid.days[0] ?? 1));
  useEffect(() => { if (!grid.days.includes(day)) setDay(grid.days[0] ?? 1); }, [grid.days, day]);
  const at = (d: number, slotId: string) => grid.lessons.find((l) => l.day === d && l.slotId === slotId);
  const thisWeek = isoDay(new Date(new Date().setDate(new Date().getDate() - (todayDow() - 1)))) === grid.weekOf;

  const cell = (d: number, s: TtSlot) => {
    const l = at(d, s.id);
    if (s.kind === 'BREAK') return <div className="tt-break">{s.label}</div>;
    const body = l ? (
      <>
        <strong className="tt-activity">{l.activity}</strong>
        <span className="tt-who">{show === 'teacher' ? (l.teacherName ?? 'No teacher') : l.sectionName}{l.room ? ` · ${l.room}` : ''}</span>
        {l.substitution && (
          <span className="tt-cover" title={l.substitution.reason ?? undefined}><Repeat size={11} aria-hidden /> Cover: {l.substitution.substituteName}</span>
        )}
      </>
    ) : onCell ? <span className="tt-empty"><Plus size={14} aria-hidden /> Add</span> : <span className="tt-empty muted">—</span>;
    return onCell ? (
      <button type="button" className={`tt-cell ${l ? 'filled' : ''}`} onClick={() => onCell(d, s, l)}
        aria-label={`${DAY_LONG[d]} ${s.label}${l ? `: ${l.activity}` : ': empty'}`}>{body}</button>
    ) : <div className={`tt-cell ${l ? 'filled' : ''}`}>{body}</div>;
  };

  return (
    <div className="week-grid">
      {onWeek && (
        <div className="tt-weekbar">
          <button type="button" className="secondary small" onClick={() => onWeek(addDays(grid.weekOf, -7))} aria-label="Previous week"><ChevronLeft size={16} aria-hidden /></button>
          <span>Week of {new Date(`${grid.weekOf}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })}{thisWeek ? ' (this week)' : ''}</span>
          <button type="button" className="secondary small" onClick={() => onWeek(addDays(grid.weekOf, 7))} aria-label="Next week"><ChevronRight size={16} aria-hidden /></button>
        </div>
      )}

      {grid.slots.length === 0 ? (
        <div className="empty-state"><strong>No periods yet</strong>Set the school's period times first.</div>
      ) : (
        <>
          <div className="tt-table-wrap">
            <table className="tt-table">
              <thead>
                <tr>
                  <th className="tt-slot-h">Period</th>
                  {grid.days.map((d) => (
                    <th key={d} className={thisWeek && d === todayDow() ? 'tt-today' : ''}>{DAY_SHORT[d]}<span className="tt-date">{dateOf(grid.weekOf, d)}</span></th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {grid.slots.map((s) => (
                  <tr key={s.id} className={s.kind === 'BREAK' ? 'tt-break-row' : ''}>
                    <th className="tt-slot-h"><span>{s.label}</span><span className="tt-time">{hmRange(s.start, s.end)}</span></th>
                    {s.kind === 'BREAK'
                      ? <td colSpan={grid.days.length}><div className="tt-break">{s.label}</div></td>
                      : grid.days.map((d) => <td key={d} className={thisWeek && d === todayDow() ? 'tt-today' : ''}>{cell(d, s)}</td>)}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="tt-mobile">
            <div className="chips tt-daychips" role="tablist" aria-label="Day">
              {grid.days.map((d) => (
                <button key={d} type="button" role="tab" aria-selected={day === d} className={`chip ${day === d ? 'on' : ''}`} onClick={() => setDay(d)}>
                  {DAY_SHORT[d]}{thisWeek && d === todayDow() ? ' · today' : ''}
                </button>
              ))}
            </div>
            <ol className="tt-daylist">
              {grid.slots.map((s) => (
                <li key={s.id} className={s.kind === 'BREAK' ? 'tt-break-item' : ''}>
                  <div className="tt-time-col"><strong>{hm(s.start)}</strong><span>{hm(s.end)}</span></div>
                  <div className="tt-item-body">{s.kind === 'BREAK' ? <div className="tt-break">{s.label}</div> : cell(day, s)}</div>
                </li>
              ))}
            </ol>
          </div>
        </>
      )}
    </div>
  );
}
