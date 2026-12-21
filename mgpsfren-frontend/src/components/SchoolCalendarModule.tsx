import { useCallback, useEffect, useMemo, useState } from 'react';
import { CalendarOff, CalendarPlus, ChevronLeft, ChevronRight, Flag, Pencil, Trash2 } from 'lucide-react';
import {
  calendarApi,
  fetchAcademicYears,
  type CalendarDay,
  type CalendarEvent,
  type CalendarEventKind,
  type CalendarView,
  type Weekday
} from '../api';
import Dialog from './ui/Dialog';
import { ErrorState, SkeletonRows } from './ui/States';

const WEEKDAYS: { id: Weekday; short: string }[] = [
  { id: 'MONDAY', short: 'Mon' }, { id: 'TUESDAY', short: 'Tue' }, { id: 'WEDNESDAY', short: 'Wed' },
  { id: 'THURSDAY', short: 'Thu' }, { id: 'FRIDAY', short: 'Fri' }, { id: 'SATURDAY', short: 'Sat' }, { id: 'SUNDAY', short: 'Sun' }
];

const KIND_LABEL: Record<CalendarEventKind, string> = { HOLIDAY: 'Holiday', BREAK: 'Break', TERM: 'Term', EVENT: 'Event' };
const KIND_HELP: Record<CalendarEventKind, string> = {
  HOLIDAY: 'School closed, e.g. Diwali or Republic Day.',
  BREAK: 'School closed for a stretch, e.g. summer or winter break.',
  TERM: 'School open. Labels the days, e.g. Term 1.',
  EVENT: 'School open. A day parents should know about, e.g. Sports Day, Colour Day or a picnic.'
};

function iso(d: Date): string {
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

function fmt(isoDate: string, opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' }): string {
  return new Date(`${isoDate}T00:00:00`).toLocaleDateString('en-IN', opts);
}

function monthOf(isoDate: string): string {
  return isoDate.slice(0, 7);
}

function shiftMonth(month: string, by: number): string {
  const [y, m] = month.split('-').map(Number);
  return iso(new Date(y, m - 1 + by, 1)).slice(0, 7);
}

function errorText(err: unknown, fallback: string): string {
  return err instanceof Error && err.message ? err.message : fallback;
}

type Session = { name: string; from: string; to: string };

/**
 * The school's holiday and term calendar. Attendance, the staff register, the curriculum and the
 * parent view all follow it. School admins and principals edit it; everyone else reads it.
 */
export function SchoolCalendarModule({ schoolId, canManage }: { schoolId: string; canManage: boolean }) {
  const today = iso(new Date());
  const [session, setSession] = useState<Session | null>(null);
  const [view, setView] = useState<CalendarView | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [month, setMonth] = useState(monthOf(today));
  const [editing, setEditing] = useState<CalendarEvent | 'new' | null>(null);
  const [newDate, setNewDate] = useState<string | null>(null);
  const [deleting, setDeleting] = useState<CalendarEvent | null>(null);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    fetchAcademicYears(schoolId).then((years: any[]) => {
      const active = years.find((y) => y.isActive) ?? years[0];
      if (active?.startDate && active?.endDate) {
        setSession({ name: active.name, from: active.startDate, to: active.endDate });
      } else {
        const now = new Date();
        setSession({ name: 'This year', from: iso(new Date(now.getFullYear(), now.getMonth() - 3, 1)), to: iso(new Date(now.getFullYear(), now.getMonth() + 9, 0)) });
      }
    }).catch((err) => setError(errorText(err, 'Could not load the session.')));
  }, [schoolId, attempt]);

  const load = useCallback(() => {
    if (!session) return;
    setError('');
    calendarApi.range(schoolId, session.from, session.to).then(setView)
      .catch((err) => setError(errorText(err, 'Could not load the calendar.')));
  }, [schoolId, session]);
  useEffect(load, [load, attempt]);

  const byDate = useMemo(() => new Map((view?.days ?? []).map((d) => [d.date, d])), [view]);
  const closedCount = useMemo(() => (view?.days ?? []).filter((d) => !d.open && d.date >= today).length, [view, today]);
  const upcoming = useMemo(() => (view?.events ?? []).filter((e) => e.endDate >= today && (e.closesSchool || e.kind === 'EVENT')).slice(0, 3), [view, today]);

  async function toggleOff(day: Weekday) {
    if (!view) return;
    const next = view.weeklyOff.includes(day) ? view.weeklyOff.filter((d) => d !== day) : [...view.weeklyOff, day];
    try {
      await calendarApi.setWeeklyOff(schoolId, next);
      load();
    } catch (err) {
      setNotice(errorText(err, 'Could not save the weekly days off.'));
    }
  }

  async function addNational() {
    if (!session) return;
    try {
      const r = await calendarApi.addNationalHolidays(schoolId, session.from, session.to);
      setNotice(r.added ? `Added ${r.added} national holiday${r.added === 1 ? '' : 's'}.` : 'The national holidays are already in the calendar.');
      load();
    } catch (err) {
      setNotice(errorText(err, 'Could not add the national holidays.'));
    }
  }

  async function confirmDelete() {
    if (!deleting) return;
    try {
      await calendarApi.remove(deleting.id);
      setDeleting(null);
      load();
    } catch (err) {
      setNotice(errorText(err, 'Could not remove the entry.'));
      setDeleting(null);
    }
  }

  if (error) return <section className="module-panel"><ErrorState message={error} onRetry={() => setAttempt((a) => a + 1)} /></section>;

  return (
    <section className="module-panel school-cal">
      <div className="module-header">
        <div>
          <p className="section-label">School calendar</p>
          <h2>Holidays, breaks and terms{session ? ` · ${session.name}` : ''}</h2>
        </div>
        {canManage && (
          <div className="actions">
            <button type="button" className="secondary" onClick={addNational}><Flag size={16} aria-hidden /> Add national holidays</button>
            <button type="button" className="primary" onClick={() => { setNewDate(null); setEditing('new'); }}><CalendarPlus size={16} aria-hidden /> Add holiday or break</button>
          </div>
        )}
      </div>

      <p className="muted" style={{ marginTop: 0 }}>
        Closed days here apply everywhere: there is no class or staff register on them, lesson plans show them as closed, and parents see them on the attendance calendar.
      </p>
      {notice && <p className="note info" role="status">{notice}</p>}

      {!view ? <SkeletonRows rows={8} label="Loading calendar" /> : (
        <div className="school-cal-layout">
          <div className="card school-cal-month">
            <div className="month-nav">
              <button type="button" className="icon-button" aria-label="Previous month" onClick={() => setMonth((m) => shiftMonth(m, -1))}><ChevronLeft size={18} /></button>
              <strong>{fmt(`${month}-01`, { month: 'long', year: 'numeric' })}</strong>
              <button type="button" className="icon-button" aria-label="Next month" onClick={() => setMonth((m) => shiftMonth(m, 1))}><ChevronRight size={18} /></button>
            </div>
            <MonthGrid month={month} byDate={byDate} today={today}
              onPick={canManage ? (d) => { setNewDate(d); setEditing('new'); } : undefined} />
            <div className="legend" style={{ marginTop: 12 }}>
              <span><i className="cal-key closed" />Closed</span>
              <span><i className="cal-key term" />Term label</span>
              {canManage && <span className="muted">Tap a day to add a holiday on it.</span>}
            </div>
          </div>

          <div className="school-cal-side">
            <div className="card">
              <h3 className="school-cal-h3">Weekly days off</h3>
              <div className="chips" role="group" aria-label="Weekly days off">
                {WEEKDAYS.map((d) => {
                  const on = view.weeklyOff.includes(d.id);
                  return canManage ? (
                    <button key={d.id} type="button" className={`chip ${on ? 'on' : ''}`} aria-pressed={on} onClick={() => toggleOff(d.id)}>{d.short}</button>
                  ) : on ? <span key={d.id} className="chip on">{d.short}</span> : null;
                })}
              </div>
              <p className="muted small" style={{ marginBottom: 0 }}>
                {closedCount} closed day{closedCount === 1 ? '' : 's'} left this session.
                {upcoming[0] && (upcoming[0].startDate <= today
                  ? <> Now: <strong>{upcoming[0].title}</strong>, until {fmt(upcoming[0].endDate)}.</>
                  : <> Next: <strong>{upcoming[0].title}</strong> ({fmt(upcoming[0].startDate)}).</>)}
              </p>
            </div>

            <div className="card">
              <h3 className="school-cal-h3">This session</h3>
              {view.events.length === 0 ? (
                <p className="muted">No holidays or breaks yet.{canManage ? ' Start with the national holidays, then add festivals and breaks.' : ''}</p>
              ) : (
                <ul className="school-cal-list">
                  {view.events.map((e) => (
                    <li key={e.id} className={e.endDate < today ? 'past' : undefined}>
                      <span className={`school-cal-kind ${e.kind.toLowerCase()}`}>{KIND_LABEL[e.kind]}</span>
                      <div className="school-cal-what">
                        <strong>{e.title}</strong>
                        <span className="muted">{e.startDate === e.endDate ? fmt(e.startDate, { weekday: 'short', day: 'numeric', month: 'short' }) : `${fmt(e.startDate)} – ${fmt(e.endDate)} · ${e.days} days`}</span>
                      </div>
                      {canManage && (
                        <span className="school-cal-actions">
                          <button type="button" className="icon-button" aria-label={`Edit ${e.title}`} onClick={() => setEditing(e)}><Pencil size={15} /></button>
                          <button type="button" className="icon-button" aria-label={`Remove ${e.title}`} onClick={() => setDeleting(e)}><Trash2 size={15} /></button>
                        </span>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </div>
      )}

      {editing && (
        <EventDialog schoolId={schoolId} event={editing === 'new' ? null : editing} defaultDate={newDate ?? today}
          onClose={() => setEditing(null)} onSaved={() => { setEditing(null); load(); }} />
      )}
      {deleting && (
        <Dialog title={`Remove ${deleting.title}?`} size="sm" onClose={() => setDeleting(null)}
          footer={<>
            <button type="button" className="secondary" onClick={() => setDeleting(null)}>Keep it</button>
            <button type="button" className="danger-button" onClick={confirmDelete}>Remove</button>
          </>}>
          <p>{deleting.closesSchool
            ? 'The school will be open on these days again: registers can be taken and lessons show as normal.'
            : 'The days stay open; they just lose this term label.'}</p>
        </Dialog>
      )}
    </section>
  );
}

function MonthGrid({ month, byDate, today, onPick }: {
  month: string; byDate: Map<string, CalendarDay>; today: string; onPick?: (date: string) => void;
}) {
  const [y, m] = month.split('-').map(Number);
  const lead = (new Date(y, m - 1, 1).getDay() + 6) % 7;
  const count = new Date(y, m, 0).getDate();
  const cells: (number | null)[] = [...Array(lead).fill(null), ...Array.from({ length: count }, (_, i) => i + 1)];
  return (
    <div className="cal school-cal-grid" role="grid" aria-label={`School calendar for ${fmt(`${month}-01`, { month: 'long', year: 'numeric' })}`}>
      {WEEKDAYS.map((d) => <span key={d.id} className="cal-dow">{d.short}</span>)}
      {cells.map((day, i) => {
        if (day == null) return <span key={`x${i}`} />;
        const date = `${month}-${String(day).padStart(2, '0')}`;
        const info = byDate.get(date);
        const closed = info && !info.open;
        const event = !closed && info?.kind === 'EVENT';
        const named = (closed && info?.kind) || event;
        const label = closed ? `Closed: ${info?.reason}` : event ? `Event: ${info?.reason}` : info?.term ? info.term : 'Open';
        const Tag = onPick && !closed ? 'button' : 'span';
        return (
          <Tag key={date} role="gridcell" {...(Tag === 'button' ? { type: 'button', onClick: () => onPick!(date) } : {})}
            className={`cal-day ${closed ? 'closed' : ''} ${event ? 'event' : ''} ${info?.term && !closed ? 'term' : ''} ${date === today ? 'today' : ''}`}
            title={label} aria-label={`${fmt(date, { weekday: 'long', day: 'numeric', month: 'long' })}: ${label}`}>
            <span className="cal-num">{day}</span>
            {named && <span className="school-cal-reason">{info?.reason}</span>}
            {closed && !named && <CalendarOff size={12} aria-hidden className="school-cal-off" />}
          </Tag>
        );
      })}
    </div>
  );
}

function EventDialog({ schoolId, event, defaultDate, onClose, onSaved }: {
  schoolId: string; event: CalendarEvent | null; defaultDate: string; onClose: () => void; onSaved: () => void;
}) {
  const [kind, setKind] = useState<CalendarEventKind>(event?.kind ?? 'HOLIDAY');
  const [title, setTitle] = useState(event?.title ?? '');
  const [startDate, setStartDate] = useState(event?.startDate ?? defaultDate);
  const [endDate, setEndDate] = useState(event?.endDate ?? defaultDate);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (endDate < startDate) {
      setError("The last day can't be before the first day.");
      return;
    }
    setBusy(true);
    setError('');
    const body = { schoolId, kind, title, startDate, endDate };
    try {
      if (event) await calendarApi.update(event.id, body); else await calendarApi.create(body);
      onSaved();
    } catch (err) {
      setError(errorText(err, 'Could not save.'));
      setBusy(false);
    }
  }

  return (
    <Dialog title={event ? `Edit ${event.title}` : 'Add to the calendar'} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="submit" form="cal-event-form" className="primary" disabled={busy || !title.trim()}>{busy ? 'Saving…' : 'Save'}</button>
      </>}>
      <form id="cal-event-form" className="form-grid" onSubmit={save}>
        <fieldset className="chips" style={{ border: 0, padding: 0, margin: 0, gridColumn: '1 / -1' }}>
          <legend className="sr-only">Type</legend>
          {(Object.keys(KIND_LABEL) as CalendarEventKind[]).map((k) => (
            <button key={k} type="button" className={`chip ${kind === k ? 'on' : ''}`} aria-pressed={kind === k} onClick={() => setKind(k)}>{KIND_LABEL[k]}</button>
          ))}
        </fieldset>
        <p className="muted small" style={{ gridColumn: '1 / -1', margin: 0 }}>{KIND_HELP[kind]}</p>
        <label style={{ gridColumn: '1 / -1' }}>Name
          <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={150}
            placeholder={kind === 'BREAK' ? 'Winter break' : kind === 'TERM' ? 'Term 2' : kind === 'EVENT' ? 'Sports Day' : 'Diwali'} />
        </label>
        <label>First day
          <input type="date" value={startDate} required onChange={(e) => { setStartDate(e.target.value); if (e.target.value > endDate) setEndDate(e.target.value); }} />
        </label>
        <label>Last day
          <input type="date" value={endDate} min={startDate} required onChange={(e) => setEndDate(e.target.value)} />
        </label>
        {error && <p className="error" style={{ gridColumn: '1 / -1' }}>{error}</p>}
      </form>
    </Dialog>
  );
}
