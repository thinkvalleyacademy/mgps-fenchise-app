import { useEffect, useState } from 'react';
import { fetchClassAttendance, fetchVisibleClasses, type ClassAttendanceSheet } from '../api';
import { curriculumApi, type DayDetail } from '../curriculumApi';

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
  const today = todayIso();
  const weekend = [0, 6].includes(new Date(today + 'T00:00:00').getDay());

  useEffect(() => {
    let cancelled = false;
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
  }, [schoolId, today]);

  const dateLabel = new Date(today + 'T00:00:00').toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Today</p>
          <h2>{dateLabel}</h2>
        </div>
      </div>

      {error && <p className="error-text">{error}</p>}
      {!classes && !error && <p className="muted">Loading your classes…</p>}

      {classes && classes.length === 0 && (
        <div className="empty-state">
          <strong>No classes assigned to you yet</strong>
          <p>Ask the school admin to assign your classes from User Management → Classes.</p>
        </div>
      )}

      {classes && classes.length > 0 && (
        <div className="module-card-grid">
          {classes.map((c) => {
            const a = c.attendance;
            const marked = a ? a.rows.length - a.unmarkedCount : 0;
            const done = a && a.rows.length > 0 && a.unmarkedCount === 0;
            const periods = c.plan?.day.periods ?? [];
            return (
              <article key={c.classId} className="module-card">
                <h4>{c.name}</h4>
                {c.error ? <p className="error-text">{c.error}</p> : a && (
                  <p>
                    {a.rows.length === 0 ? 'No students in this class yet.'
                      : done ? `Attendance done: ${a.presentCount} present, ${a.absentCount} absent, ${a.leaveCount} on leave.`
                      : `Attendance: ${marked} of ${a.rows.length} marked.`}
                  </p>
                )}
                {!weekend && a && a.rows.length > 0 && !done && (
                  <button className="primary small" onClick={() => onOpen('Attendance')}>Take attendance</button>
                )}
                <div style={{ marginTop: 12 }}>
                  {c.plan ? (
                    <>
                      <p className="muted" style={{ marginBottom: 4 }}>
                        Week {c.plan.week.weekNo}: {c.plan.week.theme}{c.plan.day.title ? ` · ${c.plan.day.title}` : ''}
                      </p>
                      {periods.length > 0 ? (
                        <ul style={{ margin: 0, paddingLeft: 18 }}>
                          {periods.map((p) => (
                            <li key={p.id} style={{ textDecoration: p.done ? 'line-through' : undefined }}>
                              {p.subject}: {p.topic}
                            </li>
                          ))}
                        </ul>
                      ) : <p className="muted">No periods planned for today.</p>}
                      <button className="secondary small" style={{ marginTop: 8 }} onClick={() => onOpen('Curriculum')}>Open today's plan</button>
                    </>
                  ) : <p className="muted">{weekend ? 'No classes today.' : 'No curriculum plan for today.'}</p>}
                </div>
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}
