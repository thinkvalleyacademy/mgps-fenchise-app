import { useEffect, useState } from 'react';
import { ChevronLeft, ChevronRight, Thermometer, Pill, Moon, Utensils, Camera, BookOpen, DoorOpen, ShieldAlert } from 'lucide-react';
import { dailyApi, openPrivateFile, timetableApi, type ChildDay, type HomeworkItem } from '../../api';
import { hmRange, todayDow } from '../timetable/WeekGrid';
import { ErrorState, SkeletonRows } from '../ui/States';
import { MEAL_LABEL, MOOD_OF, PhotoViewer, PrivateImage, clock, dayLabel, hhmm, isoToday, shiftDay, shortDate } from './shared';

/** A parent's view of one school day: the teacher's diary, class photos, homework set, and who collected the child. */
export function ChildToday({ studentId }: { studentId: string }) {
  const [date, setDate] = useState(isoToday());
  const [day, setDay] = useState<ChildDay | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [viewing, setViewing] = useState<{ path: string; alt: string } | null>(null);

  useEffect(() => {
    let live = true;
    setDay(null);
    setError('');
    dailyApi.day(studentId, date).then((d) => live && setDay(d)).catch((e) => live && setError(e.message || 'Could not load the day'));
    return () => { live = false; };
  }, [studentId, date, attempt]);

  const d = day?.diary;
  const first = day?.studentName.split(' ')[0] ?? 'Your child';
  const nothing = day && !d && day.updates.length === 0 && day.homework.length === 0 && day.pickups.length === 0;

  return (
    <section className="card layout child-day" style={{ gap: 14 }}>
      <div className="month-nav">
        <button type="button" className="icon-button" aria-label="Previous day" onClick={() => setDate((x) => shiftDay(x, -1))}><ChevronLeft size={18} /></button>
        <strong>{dayLabel(date)}</strong>
        <button type="button" className="icon-button" aria-label="Next day" disabled={date >= isoToday()} onClick={() => setDate((x) => shiftDay(x, 1))}><ChevronRight size={18} /></button>
      </div>
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : !day ? <SkeletonRows rows={4} height={30} label="Loading the day" /> : (
        <>
          {day.closed && <p className="note info" style={{ margin: 0 }}>School closed{day.dayNote ? `: ${day.dayNote}` : ''}.</p>}
          {!day.closed && day.dayNote && <p className="note info" style={{ margin: 0 }}>Today at school: {day.dayNote}</p>}
          {day.attendance === 'ABSENT' && <p className="muted" style={{ margin: 0 }}>{first} was marked absent.</p>}
          {nothing && !day.closed && (
            <div className="empty-state"><strong>Nothing written yet</strong>The teacher writes the diary during the day. You’ll get a notification when it’s ready.</div>
          )}

          {d && (
            <div className="diary-card">
              <div className="diary-head">
                {d.mood && <span className="diary-mood" aria-label={`Mood: ${MOOD_OF[d.mood].label}`}>{MOOD_OF[d.mood].emoji} <strong>{MOOD_OF[d.mood].label}</strong></span>}
                {d.updatedAt && <span className="muted small">Updated {clock(d.updatedAt)}</span>}
              </div>
              <dl className="diary-facts">
                {(d.breakfast || d.lunch || d.snack) && (
                  <div><dt><Utensils size={15} aria-hidden /> Meals</dt>
                    <dd>{[d.breakfast && `Breakfast: ${MEAL_LABEL[d.breakfast]}`, d.lunch && `Lunch: ${MEAL_LABEL[d.lunch]}`, d.snack && `Snack: ${MEAL_LABEL[d.snack]}`].filter(Boolean).join(' · ')}</dd></div>
                )}
                {(d.napFrom || d.napNote) && (
                  <div><dt><Moon size={15} aria-hidden /> Nap</dt><dd>{d.napFrom ? `${hhmm(d.napFrom)}${d.napTo ? ` – ${hhmm(d.napTo)}` : ''}` : ''}{d.napNote ? `${d.napFrom ? ' · ' : ''}${d.napNote}` : ''}</dd></div>
                )}
                {d.temperature != null && <div><dt><Thermometer size={15} aria-hidden /> Temperature</dt><dd className={d.temperature >= 37.8 ? 'amount-due' : ''}>{d.temperature} °C</dd></div>}
                {d.medicine && <div><dt><Pill size={15} aria-hidden /> Medicine</dt><dd>{d.medicine}</dd></div>}
                {d.healthNote && <div><dt><ShieldAlert size={15} aria-hidden /> Health</dt><dd>{d.healthNote}</dd></div>}
              </dl>
              {d.teacherNote && <blockquote className="teacher-note">{d.teacherNote}</blockquote>}
              {d.hasPhoto && (
                <PrivateImage path={dailyApi.diaryPhotoPath(studentId, date)} alt={`${first} on ${dayLabel(date)}`} className="diary-photo"
                  onClick={() => setViewing({ path: dailyApi.diaryPhotoPath(studentId, date), alt: `${first} on ${dayLabel(date)}` })} />
              )}
            </div>
          )}

          {day.updates.map((u) => (
            <div key={u.updateId} className="class-update">
              <h4><Camera size={16} aria-hidden /> {u.title}</h4>
              {u.body && <p>{u.body}</p>}
              {u.photoIds.length > 0 && (
                <div className="photo-grid">
                  {u.photoIds.map((p, i) => (
                    <PrivateImage key={p} path={dailyApi.updatePhotoPath(u.updateId, p)} alt={`${u.title}, photo ${i + 1}`}
                      onClick={() => setViewing({ path: dailyApi.updatePhotoPath(u.updateId, p), alt: `${u.title}, photo ${i + 1}` })} />
                  ))}
                </div>
              )}
              <p className="muted small" style={{ margin: 0 }}>{u.createdByName} · {clock(u.createdAt)}</p>
            </div>
          ))}

          {day.homework.length > 0 && (
            <div className="list-rows">
              {day.homework.map((h) => <div key={h.homeworkId}><span><BookOpen size={15} aria-hidden /> Homework: {h.title}</span><span className="muted">{h.dueOn ? `by ${shortDate(h.dueOn)}` : ''}</span></div>)}
            </div>
          )}

          {day.pickups.map((p) => (
            <p key={p.logId} className={`pickup-line ${p.authorised ? '' : 'flagged'}`}>
              <DoorOpen size={16} aria-hidden /> Collected at {clock(p.pickedAt)} by <strong>{p.collectedBy}</strong>{p.relation ? ` (${p.relation})` : ''}
              {!p.authorised && <span className="status-pill pending" style={{ marginLeft: 6 }}>Not on your list</span>}
            </p>
          ))}
        </>
      )}
      {viewing && <PhotoViewer path={viewing.path} alt={viewing.alt} onClose={() => setViewing(null)} />}
    </section>
  );
}

/** Homework set for the child's class over the last few weeks; the parent ticks off what's done. */
export function ChildHomework({ studentId }: { studentId: string }) {
  const [items, setItems] = useState<HomeworkItem[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [busy, setBusy] = useState<string | null>(null);

  useEffect(() => {
    setItems(null);
    setError('');
    dailyApi.childHomework(studentId).then(setItems).catch((e) => setError(e.message || 'Could not load homework'));
  }, [studentId, attempt]);

  async function toggle(h: HomeworkItem) {
    setBusy(h.homeworkId);
    try {
      const next = await dailyApi.markDone(studentId, h.homeworkId, !h.done);
      setItems((list) => (list ?? []).map((x) => (x.homeworkId === h.homeworkId ? next : x)));
    } catch (e: any) {
      setError(e.message || 'Could not save');
    } finally {
      setBusy(null);
    }
  }

  if (error && !items) return <section className="card"><ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /></section>;
  if (!items) return <section className="card"><SkeletonRows rows={4} label="Loading homework" /></section>;
  if (items.length === 0) return <div className="empty-state"><strong>No homework</strong>Homework the teacher sets appears here, and you’ll get a notification.</div>;
  const today = isoToday();
  return (
    <section className="card layout" style={{ gap: 10 }}>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      {items.map((h) => {
        const late = !h.done && h.dueOn && h.dueOn < today;
        return (
          <div key={h.homeworkId} className={`homework-item ${h.done ? 'done' : ''}`}>
            <label className="homework-check">
              <input type="checkbox" checked={!!h.done} disabled={busy === h.homeworkId} onChange={() => toggle(h)} />
              <span><strong>{h.title}</strong>
                <span className="muted small"> · set {shortDate(h.assignedOn)}{h.dueOn ? ` · due ${shortDate(h.dueOn)}` : ''}</span>
                {late && <span className="status-pill pending" style={{ marginLeft: 6 }}>Overdue</span>}
              </span>
            </label>
            {h.details && <p className="homework-details">{h.details}</p>}
            {h.attachmentName && (
              <button type="button" className="link-button" onClick={() => openPrivateFile(dailyApi.homeworkFilePath(h.homeworkId)).catch((e) => setError(e.message))}>
                {h.attachmentName}
              </button>
            )}
          </div>
        );
      })}
    </section>
  );
}

/** Today's periods for one child, from the class timetable (#86). Hidden when there are none. */
export function ChildTodayPeriods({ studentId }: { studentId: string }) {
  const [periods, setPeriods] = useState<{ time: string; what: string; teacher?: string }[] | null>(null);
  useEffect(() => {
    let live = true;
    Promise.all([timetableApi.mine(), dailyApi.day(studentId, isoToday()).catch(() => null)]).then(([m, day]) => {
      if (!live) return;
      if (day?.closed) { setPeriods([]); return; }
      const g = m.children.find((c) => c.studentId === studentId)?.grid;
      const dow = todayDow();
      if (!g || !g.days.includes(dow)) { setPeriods([]); return; }
      const slots = new Map(g.slots.map((s) => [s.id, s]));
      setPeriods(g.lessons.filter((l) => l.day === dow && slots.get(l.slotId))
        .sort((a, b) => slots.get(a.slotId)!.position - slots.get(b.slotId)!.position)
        .map((l) => { const s = slots.get(l.slotId)!; return { time: hmRange(s.start, s.end), what: l.subjectName || l.activity, teacher: l.substitution?.substituteName ?? l.teacherName }; }));
    }).catch(() => live && setPeriods([]));
    return () => { live = false; };
  }, [studentId]);
  if (!periods || periods.length === 0) return null;
  return (
    <section className="card today-periods" aria-label="Today's timetable">
      <h3 style={{ margin: 0 }}>Today’s timetable</h3>
      <ol>{periods.map((p, i) => <li key={i}><span className="nowrap muted">{p.time}</span><strong>{p.what}</strong>{p.teacher ? <span className="muted small">{p.teacher}</span> : null}</li>)}</ol>
    </section>
  );
}
