import { useEffect, useState } from 'react';
import { BookOpenCheck, CalendarCheck, CheckCircle2, Circle, ClipboardCheck, Users } from 'lucide-react';
import { fetchClassAttendance, fetchVisibleClasses, type ClassAttendanceSheet } from '../api';
import { curriculumApi, type DayDetail } from '../curriculumApi';
import { Kpi, Meter, SegmentedBar } from './ui/charts';
import { ErrorState, SkeletonRows } from './ui/States';
import TeacherPriorities from './TeacherPriorities';
import { reopenLabel, useReopenDate } from './reopen';

function todayIso(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

type ClassToday = {
  classId: string;
  name: string;
  attendance?: ClassAttendanceSheet;
  plan?: DayDetail | null;
  error?: string;
};

/** Teacher home: for each assigned class, today's register and today's curriculum plan. */
export default function TeacherTodayDashboard({ schoolId, onOpen }: { schoolId: string; onOpen: (module: string) => void }) {
  const [classes, setClasses] = useState<ClassToday[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const today = todayIso();

  useEffect(() => {
    let cancelled = false;
    setError(null);
    (async () => {
      try {
        const visible = await fetchVisibleClasses(schoolId);
        const rows = await Promise.all(visible.map(async (c: any): Promise<ClassToday> => {
          const row: ClassToday = { classId: c.classId, name: c.name };
          const [attendance, plan] = await Promise.allSettled([
            fetchClassAttendance(schoolId, c.classId, today),
            curriculumApi.day(schoolId, c.classId, today)
          ]);
          if (attendance.status === 'fulfilled') row.attendance = attendance.value;
          else row.error = 'Could not load the register';
          row.plan = plan.status === 'fulfilled' ? plan.value : null;
          return row;
        }));
        if (!cancelled) setClasses(rows);
      } catch (err) {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Could not load your classes');
      }
    })();
    return () => { cancelled = true; };
  }, [schoolId, today, attempt]);

  const list = classes ?? [];
  // The school calendar decides closed days (weekly off, holidays, breaks); every register reports it.
  const closedSheet = list.find((c) => c.attendance?.closed);
  const weekend = !!closedSheet;
  const closedReason = closedSheet?.attendance?.closedReason || 'Closed';
  const withKids = list.filter((c) => (c.attendance?.rows.length ?? 0) > 0);
  const registersDone = withKids.filter((c) => c.attendance!.unmarkedCount === 0).length;
  const present = list.reduce((n, c) => n + (c.attendance?.presentCount ?? 0), 0);
  const children = list.reduce((n, c) => n + (c.attendance?.rows.length ?? 0), 0);
  // "0 of 24 present" reads like nobody came; before any register is taken, say so instead.
  const marked = list.reduce((n, c) => n + ((c.attendance?.rows.length ?? 0) - (c.attendance?.unmarkedCount ?? 0)), 0);
  const reopens = useReopenDate(schoolId, today, weekend);
  const closedLine = `School closed today · ${closedReason}.${reopens ? ` Reopens ${reopenLabel(reopens)}.` : ''}`;
  const periods = list.flatMap((c) => c.plan?.day.periods ?? []);
  const lessonsDone = periods.filter((p) => p.done).length;

  return (
    <div className="layout" style={{ gap: 16 }}>
      <TeacherPriorities schoolId={schoolId} closed={weekend ? closedReason : undefined} />
      {error && <ErrorState message={error} onRetry={() => { setClasses(null); setAttempt((n) => n + 1); }} />}
      {!classes && !error && (
        <>
          <div className="kpi-row">
            <Kpi loading label="Registers taken" icon={<ClipboardCheck size={18} />} value="" />
            <Kpi loading label="Present today" icon={<Users size={18} />} value="" />
            <Kpi loading label="Lessons done" icon={<BookOpenCheck size={18} />} value="" />
          </div>
          <div className="today-grid">
            {[0, 1].map((i) => <article key={i} className="card today-card"><SkeletonRows rows={5} label="Loading your classes" /></article>)}
          </div>
        </>
      )}

      {classes && classes.length === 0 && (
        <div className="empty-state">
          <strong>No classes assigned to you yet</strong>
          Ask the school admin to assign your classes from User Management → Classes.
        </div>
      )}

      {classes && classes.length > 0 && (
        <>
          {weekend && <p className="note info" style={{ margin: 0 }}>{closedLine} No register or lessons{reopens ? " until then" : ""}.</p>}
          <div className="kpi-row">
            <Kpi label="Registers taken" icon={<ClipboardCheck size={18} />} value={weekend ? '—' : `${registersDone} of ${withKids.length}`}
              sub={weekend ? `School closed · ${closedReason}` : withKids.length === 0 ? 'No children in your classes yet' : registersDone === withKids.length ? 'All done for today' : `${withKids.length - registersDone} class${withKids.length - registersDone === 1 ? '' : 'es'} to mark`}>
              {withKids.length > 0 && !weekend && <Meter value={registersDone} max={withKids.length} status={registersDone === withKids.length ? 'good' : undefined} label="Registers taken" />}
            </Kpi>
            <Kpi label="Present today" icon={<Users size={18} />} value={weekend || marked === 0 ? '—' : `${present} of ${children}`}
              sub={weekend ? (reopens ? `Reopens ${reopenLabel(reopens)}` : 'No register today') : marked === 0 ? (children ? 'Registers not yet taken' : 'No children yet')
                : marked < children ? `${children - marked} not marked yet` : `across ${list.length} class${list.length === 1 ? '' : 'es'}`} />
            <Kpi label="Lessons done" icon={<BookOpenCheck size={18} />} value={periods.length ? `${lessonsDone} of ${periods.length}` : '—'}
              sub={periods.length ? 'from today’s plans' : 'No lessons planned today'}>
              {periods.length > 0 && <Meter value={lessonsDone} max={periods.length} status={lessonsDone === periods.length ? 'good' : undefined} label="Lessons done" />}
            </Kpi>
          </div>

          <div className="today-grid">
            {classes.map((c) => {
              const a = c.attendance;
              const total = a?.rows.length ?? 0;
              const done = !!a && total > 0 && a.unmarkedCount === 0;
              const ps = c.plan?.day.periods ?? [];
              return (
                <article key={c.classId} className="card today-card">
                  <div className="today-card-head">
                    <h3 style={{ margin: 0 }}>{c.name}</h3>
                    {total > 0 && !weekend && <span className={`status-pill ${done ? 'paid' : 'pending'}`}>{done ? 'Register done' : 'Register to do'}</span>}
                  </div>

                  <div className="today-block">
                    <span className="today-label"><CalendarCheck size={15} aria-hidden /> Attendance</span>
                    {c.error ? <p className="error" style={{ margin: 0 }}>{c.error}</p>
                      : a?.closed ? <p className="muted" style={{ margin: 0 }}>School closed · {a.closedReason || 'Closed'}. No register today.</p>
                      : total === 0 ? <p className="muted" style={{ margin: 0 }}>No children in this class yet.</p>
                      : (
                        <>
                          <SegmentedBar segments={[
                            { key: 'p', name: 'Present', value: a!.presentCount, color: 'var(--good)' },
                            { key: 'a', name: 'Absent', value: a!.absentCount, color: 'var(--critical)' },
                            { key: 'l', name: 'Leave', value: a!.leaveCount, color: 'var(--warning)', darkInk: true },
                            { key: 'u', name: 'Not marked', value: a!.unmarkedCount, color: 'var(--border-strong)', darkInk: true }
                          ]} />
                          <span className="muted" style={{ fontSize: '0.82rem' }}>
                            {a!.presentCount} present · {a!.absentCount} absent · {a!.leaveCount} leave{a!.unmarkedCount ? ` · ${a!.unmarkedCount} not marked` : ''}
                          </span>
                          {!weekend && !done && <button type="button" className="primary" onClick={() => onOpen('Attendance')}>Take attendance</button>}
                        </>
                      )}
                  </div>

                  <div className="today-block">
                    <span className="today-label"><BookOpenCheck size={15} aria-hidden /> Today’s plan</span>
                    {c.plan ? (
                      <>
                        <span className="muted" style={{ fontSize: '0.84rem' }}>Week {c.plan.week.weekNo} · {c.plan.week.theme}{c.plan.day.title ? ` · ${c.plan.day.title}` : ''}</span>
                        {ps.length > 0 ? (
                          <ul className="lesson-list">
                            {ps.map((p) => (
                              <li key={p.id} className={p.done ? 'done' : ''}>
                                {p.done ? <CheckCircle2 size={16} aria-label="Done" /> : <Circle size={16} aria-label="Not done" />}
                                <span><strong>{p.subject}</strong> · {p.topic}</span>
                              </li>
                            ))}
                          </ul>
                        ) : <p className="muted" style={{ margin: 0 }}>No periods planned for today.</p>}
                        <button type="button" className="secondary" onClick={() => onOpen('Curriculum')}>Open today’s plan</button>
                      </>
                    ) : <p className="muted" style={{ margin: 0 }}>{weekend ? 'No classes today.' : 'No curriculum plan for today.'}</p>}
                  </div>
                </article>
              );
            })}
          </div>
        </>
      )}
    </div>
  );
}
