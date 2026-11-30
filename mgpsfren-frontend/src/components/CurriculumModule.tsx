import { useCallback, useEffect, useMemo, useState } from 'react';
import { fetchAcademicYears, fetchClasses, fetchMyAccess } from '../api';
import {
  curriculumApi,
  ClassWeekView,
  CurriculumTrack,
  DAY_SHORT,
  DayDetail,
  DayPlanView,
  formatDate,
  guessTrack,
  LibrarySummary,
  LoadLibraryResult,
  ParentWeekSummary,
  PeriodInput,
  PeriodView,
  toIsoDate,
  TRACK_LABELS,
  WeekDetail,
  WeekSummary
} from '../curriculumApi';

type Tab = 'today' | 'planner' | 'setup' | 'parent';

interface SchoolClass {
  classId: string;
  name: string;
  code?: string | null;
}

interface AcademicYear {
  yearId: string;
  name: string;
  startDate: string;
  isActive?: boolean;
}

const ADMIN_ROLES = ['SUPER_ADMIN', 'SCHOOL_ADMIN', 'PRINCIPAL'];
const MANAGE_ROLES = [...ADMIN_ROLES, 'TEACHER'];

function errorText(err: unknown, fallback: string): string {
  if (!(err instanceof Error)) return fallback;
  try {
    const parsed = JSON.parse(err.message);
    return parsed?.error?.message ?? parsed?.message ?? fallback;
  } catch {
    return err.message || fallback;
  }
}

function currentWeek(weeks: WeekSummary[]): WeekSummary | undefined {
  const today = toIsoDate(new Date());
  return weeks.find(w => w.startDate <= today && today <= w.endDate)
    ?? weeks.find(w => w.startDate > today)
    ?? weeks[weeks.length - 1];
}

export function CurriculumModule({ schoolId, role }: { schoolId: string; role: string }) {
  const isAdmin = ADMIN_ROLES.includes(role);
  const canManage = MANAGE_ROLES.includes(role);
  const isParent = role === 'PARENT';

  const [years, setYears] = useState<AcademicYear[]>([]);
  const [yearId, setYearId] = useState('');
  const [classes, setClasses] = useState<SchoolClass[]>([]);
  const [classId, setClassId] = useState('');
  const [tab, setTab] = useState<Tab>(isParent ? 'parent' : 'today');
  const [refreshKey, setRefreshKey] = useState(0);

  useEffect(() => {
    fetchAcademicYears(schoolId).then((list: AcademicYear[]) => {
      setYears(list);
      const active = list.find(y => y.isActive) ?? list[0];
      if (active) setYearId(active.yearId);
    }).catch(() => setYears([]));
  }, [schoolId]);

  useEffect(() => {
    if (!yearId) return;
    // Teachers see only their assigned classes, parents only their children's classes.
    Promise.all([fetchClasses(schoolId, yearId), fetchMyAccess().catch(() => null)]).then(([all, access]) => {
      const allowed = access && !access.unrestricted ? new Set(access.classes.map(c => c.classId)) : null;
      const list: SchoolClass[] = allowed ? all.filter((c: SchoolClass) => allowed.has(c.classId)) : all;
      setClasses(list);
      setClassId(prev => (list.some(c => c.classId === prev) ? prev : list[0]?.classId ?? ''));
    }).catch(() => setClasses([]));
  }, [schoolId, yearId]);

  const year = years.find(y => y.yearId === yearId);
  const tabs: { id: Tab; label: string }[] = isParent
    ? [{ id: 'parent', label: 'This week' }]
    : [
        { id: 'today', label: 'Today' },
        { id: 'planner', label: 'Week planner' },
        ...(isAdmin ? [{ id: 'setup' as Tab, label: 'Load curriculum' }] : [])
      ];

  return (
    <section className="module-panel cur-module">
      <div className="module-header">
        <div>
          <p className="section-label">Curriculum</p>
          <h2>Daily class-wise lesson plans</h2>
        </div>
        <span className="badge">Mother Goose curriculum</span>
      </div>

      <div className="cur-toolbar">
        <div className="cur-tabs" role="tablist">
          {tabs.map(t => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id}
              className={tab === t.id ? 'cur-tab active' : 'cur-tab'} onClick={() => setTab(t.id)}>
              {t.label}
            </button>
          ))}
        </div>
        <div className="cur-filters">
          <label>Session
            <select value={yearId} onChange={e => setYearId(e.target.value)}>
              {years.map(y => <option key={y.yearId} value={y.yearId}>{y.name}</option>)}
            </select>
          </label>
          {tab !== 'setup' && (
            <label>Class
              <select value={classId} onChange={e => setClassId(e.target.value)}>
                {tab === 'planner' && <option value="">All classes</option>}
                {classes.map(c => <option key={c.classId} value={c.classId}>{c.name}</option>)}
              </select>
            </label>
          )}
        </div>
      </div>

      {!yearId && <p className="cur-empty">Create an academic session first (Academic Session menu).</p>}
      {yearId && classes.length === 0 && <p className="cur-empty">No classes in this session yet. Add Playgroup, Nursery, LKG and UKG in Class Management.</p>}

      {yearId && classes.length > 0 && tab === 'today' && classId && (
        <TodayView key={`${classId}-${refreshKey}`} schoolId={schoolId} classId={classId} canManage={canManage} />
      )}
      {yearId && classes.length > 0 && tab === 'planner' && (
        <PlannerView key={`${yearId}-${refreshKey}`} schoolId={schoolId} yearId={yearId} classes={classes}
          classId={classId} canManage={canManage} isAdmin={isAdmin} />
      )}
      {yearId && classes.length > 0 && tab === 'setup' && year && (
        <SetupView schoolId={schoolId} year={year} classes={classes}
          onLoaded={() => setRefreshKey(k => k + 1)} />
      )}
      {yearId && classes.length > 0 && tab === 'parent' && classId && (
        <ParentView schoolId={schoolId} yearId={yearId} classId={classId} />
      )}
    </section>
  );
}

// ------------------------------------------------------------------ Today

function TodayView({ schoolId, classId, canManage }: { schoolId: string; classId: string; canManage: boolean }) {
  const [date, setDate] = useState(toIsoDate(new Date()));
  const [detail, setDetail] = useState<DayDetail | null>(null);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const [open, setOpen] = useState<number | null>(null);

  const load = useCallback(() => {
    setError('');
    curriculumApi.day(schoolId, classId, date)
      .then(d => { setDetail(d); setNote(d.day.teacherNote ?? ''); })
      .catch(err => { setDetail(null); setError(errorText(err, 'No plan for this date.')); });
  }, [schoolId, classId, date]);

  useEffect(load, [load]);

  async function togglePeriod(p: PeriodView) {
    const updated = await curriculumApi.setPeriodDone(p.id, !p.done);
    setDetail(d => d && { ...d, day: { ...d.day, periods: d.day.periods.map(x => (x.id === p.id ? updated : x)) } });
  }

  async function complete(completed: boolean) {
    if (!detail) return;
    const day = await curriculumApi.completeDay(detail.day.id, completed, note);
    setDetail({ ...detail, day });
  }

  function shiftDate(days: number) {
    const [y, m, d] = date.split('-').map(Number);
    setDate(toIsoDate(new Date(y, m - 1, d + days)));
  }

  return (
    <div className="cur-today">
      <div className="cur-date-bar">
        <button type="button" className="secondary small" onClick={() => shiftDate(-1)}>Previous day</button>
        <input type="date" value={date} onChange={e => setDate(e.target.value)} />
        <button type="button" className="secondary small" onClick={() => shiftDate(1)}>Next day</button>
        <button type="button" className="secondary small" onClick={() => setDate(toIsoDate(new Date()))}>Today</button>
      </div>

      {error && <p className="cur-empty">{error} If the curriculum is not loaded yet, an admin can load it from "Load curriculum".</p>}

      {detail && (
        <>
          <div className="cur-theme-banner">
            <div>
              <span className="cur-kicker">Week {detail.week.weekNo} · {detail.week.monthName} · {detail.week.theme}</span>
              <h3>{DAY_SHORT[detail.day.dayOfWeek]} {formatDate(detail.day.planDate)}: {detail.day.title ?? 'No title yet'}</h3>
              {detail.learningOutcome && <p><strong>This week:</strong> {detail.learningOutcome}</p>}
              {detail.classNote && <p className="cur-note">{detail.classNote}</p>}
            </div>
            <span className={detail.day.status === 'COMPLETED' ? 'cur-status done' : 'cur-status'}>
              {detail.day.status === 'COMPLETED' ? 'Completed' : 'Planned'}
            </span>
          </div>

          {detail.day.periods.length === 0 && <p className="cur-empty">No periods planned for this day yet.</p>}
          <ol className="cur-period-list">
            {detail.day.periods.map(p => (
              <li key={p.id} className={p.done ? 'cur-period-card done' : 'cur-period-card'}>
                <div className="cur-period-head">
                  {canManage && (
                    <input type="checkbox" checked={p.done} onChange={() => togglePeriod(p)} aria-label={`Mark P${p.periodNo} done`} />
                  )}
                  <button type="button" className="cur-link" onClick={() => setOpen(open === p.periodNo ? null : p.periodNo)}>
                    <span className="cur-pno">P{p.periodNo}</span>
                    <span className="cur-subject">{p.subject}</span>
                    <span className="cur-topic">{p.topic}</span>
                  </button>
                  {p.durationMinutes && <span className="cur-muted">{p.durationMinutes} min</span>}
                </div>
                {open === p.periodNo && <PeriodDetails period={p} />}
              </li>
            ))}
          </ol>

          {detail.day.homeConnection && (
            <p className="cur-home"><strong>Home connection:</strong> {detail.day.homeConnection}</p>
          )}

          {detail.assessmentChecklist.length > 0 && (
            <details className="cur-checklist">
              <summary>Weekly assessment checklist</summary>
              <ul>{detail.assessmentChecklist.map(item => <li key={item}>{item}</li>)}</ul>
            </details>
          )}

          {canManage && (
            <div className="cur-complete">
              <label>Teacher note
                <textarea rows={2} value={note} onChange={e => setNote(e.target.value)} placeholder="How did the day go? Anything to carry over?" />
              </label>
              {detail.day.status === 'COMPLETED'
                ? <button type="button" className="secondary" onClick={() => complete(false)}>Reopen day</button>
                : <button type="button" className="primary" onClick={() => complete(true)}>Mark day complete</button>}
            </div>
          )}
        </>
      )}
    </div>
  );
}

function PeriodDetails({ period }: { period: PeriodView }) {
  return (
    <div className="cur-period-body">
      {period.learningDomain && <p><strong>Domain:</strong> {period.learningDomain}</p>}
      {period.objective && <p><strong>Objective:</strong> {period.objective}</p>}
      {period.materials && <p><strong>Materials:</strong> {period.materials}</p>}
      {period.activitySteps.length > 0 && (
        <>
          <strong>Steps</strong>
          <ol>{period.activitySteps.map((s, i) => <li key={i}>{s}</li>)}</ol>
        </>
      )}
      {period.assessment && <p><strong>Check:</strong> {period.assessment}</p>}
      {period.videoUrl && <p><a href={period.videoUrl} target="_blank" rel="noreferrer">Video</a></p>}
    </div>
  );
}

// ------------------------------------------------------------------ Planner

function PlannerView({ schoolId, yearId, classes, classId, canManage, isAdmin }: {
  schoolId: string; yearId: string; classes: SchoolClass[]; classId: string; canManage: boolean; isAdmin: boolean;
}) {
  const [weeks, setWeeks] = useState<WeekSummary[]>([]);
  const [weekId, setWeekId] = useState('');
  const [detail, setDetail] = useState<WeekDetail | null>(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState<{ day: DayPlanView; periodNo: number; period?: PeriodView } | null>(null);
  const [editingDay, setEditingDay] = useState<DayPlanView | null>(null);
  const [editingTheme, setEditingTheme] = useState(false);
  const [theme, setTheme] = useState('');

  const classNames = useMemo(() => Object.fromEntries(classes.map(c => [c.classId, c.name])), [classes]);

  const loadWeeks = useCallback(() => {
    curriculumApi.weeks(schoolId, yearId).then(list => {
      setWeeks(list);
      setWeekId(prev => (list.some(w => w.id === prev) ? prev : currentWeek(list)?.id ?? ''));
    }).catch(err => setError(errorText(err, 'Could not load weeks')));
  }, [schoolId, yearId]);

  useEffect(loadWeeks, [loadWeeks]);

  const loadWeek = useCallback(() => {
    if (!weekId) { setDetail(null); return; }
    curriculumApi.week(weekId, classId || undefined)
      .then(d => { setDetail(d); setTheme(d.week.theme); })
      .catch(err => setError(errorText(err, 'Could not load week')));
  }, [weekId, classId]);

  useEffect(loadWeek, [loadWeek]);

  const months = useMemo(() => {
    const groups: { month: string; weeks: WeekSummary[] }[] = [];
    weeks.forEach(w => {
      const last = groups[groups.length - 1];
      if (last && last.month === w.monthName) last.weeks.push(w); else groups.push({ month: w.monthName, weeks: [w] });
    });
    return groups;
  }, [weeks]);

  async function saveTheme() {
    if (!detail) return;
    await curriculumApi.updateWeek(detail.week.id, { theme });
    setEditingTheme(false);
    loadWeeks();
    loadWeek();
  }

  async function shift(by: number) {
    if (!detail) return;
    try {
      await curriculumApi.shiftWeeks(detail.week.id, by);
      loadWeeks();
      loadWeek();
    } catch (err) {
      setError(errorText(err, 'Could not move weeks'));
    }
  }

  if (weeks.length === 0) {
    return <p className="cur-empty">{error || 'The curriculum is not loaded for this session yet.'} {isAdmin && 'Use "Load curriculum" to set it up.'}</p>;
  }

  return (
    <div className="cur-planner">
      <aside className="cur-week-list">
        {months.map(g => (
          <div key={g.month + g.weeks[0].weekNo}>
            <p className="cur-month">{g.month}</p>
            {g.weeks.map(w => (
              <button key={w.id} type="button" className={w.id === weekId ? 'cur-week active' : 'cur-week'} onClick={() => setWeekId(w.id)}>
                <span>W{w.weekNo} · {w.title ?? w.theme}</span>
                <span className="cur-muted">{formatDate(w.startDate)} to {formatDate(w.endDate)}</span>
                {w.dayPlans > 0 && (
                  <span className="cur-progress"><span style={{ width: `${Math.round((100 * w.completedDayPlans) / w.dayPlans)}%` }} /></span>
                )}
              </button>
            ))}
          </div>
        ))}
      </aside>

      <div className="cur-week-detail">
        {error && <p className="alert alert-error">{error}</p>}
        {detail && (
          <>
            <div className="cur-theme-banner">
              <div>
                <span className="cur-kicker">Week {detail.week.weekNo} · {formatDate(detail.week.startDate)} to {formatDate(detail.week.endDate)}</span>
                {editingTheme ? (
                  <div className="cur-inline-edit">
                    <input value={theme} onChange={e => setTheme(e.target.value)} />
                    <button type="button" className="primary small" onClick={saveTheme}>Save</button>
                    <button type="button" className="secondary small" onClick={() => setEditingTheme(false)}>Cancel</button>
                  </div>
                ) : (
                  <h3>{detail.week.theme}{detail.week.title ? `: ${detail.week.title}` : ''}</h3>
                )}
              </div>
              {isAdmin && !editingTheme && (
                <div className="cur-actions">
                  <button type="button" className="secondary small" onClick={() => setEditingTheme(true)}>Edit theme</button>
                  <button type="button" className="secondary small" title="Holiday: move this week and all later weeks one week later" onClick={() => shift(1)}>Holiday: push 1 week</button>
                  <button type="button" className="secondary small" title="Move this week and all later weeks one week earlier" onClick={() => shift(-1)}>Pull back 1 week</button>
                </div>
              )}
            </div>

            {detail.classes.length === 0 && <p className="cur-empty">This class has no plan for this week. Load the curriculum for it from "Load curriculum".</p>}
            {detail.classes.map(cw => (
              <ClassWeekGrid key={cw.id} classWeek={cw} className={classNames[cw.classId] ?? 'Class'} canManage={canManage}
                onEditPeriod={(day, periodNo, period) => setEditing({ day, periodNo, period })}
                onEditDay={day => setEditingDay(day)} />
            ))}
          </>
        )}
      </div>

      {editing && (
        <PeriodDrawer day={editing.day} periodNo={editing.periodNo} period={editing.period} canManage={canManage}
          onClose={() => setEditing(null)} onSaved={() => { setEditing(null); loadWeek(); }} />
      )}
      {editingDay && (
        <DayDrawer day={editingDay} onClose={() => setEditingDay(null)} onSaved={() => { setEditingDay(null); loadWeek(); }} />
      )}
    </div>
  );
}

function ClassWeekGrid({ classWeek, className, canManage, onEditPeriod, onEditDay }: {
  classWeek: ClassWeekView; className: string; canManage: boolean;
  onEditPeriod: (day: DayPlanView, periodNo: number, period?: PeriodView) => void;
  onEditDay: (day: DayPlanView) => void;
}) {
  const periodCount = Math.max(4, ...classWeek.days.flatMap(d => d.periods.map(p => p.periodNo)));
  const periodNos = Array.from({ length: periodCount }, (_, i) => i + 1);

  return (
    <div className="cur-class-week">
      <div className="cur-class-head">
        <h4>{className} <span className="cur-track">{TRACK_LABELS[classWeek.track]}</span></h4>
        {classWeek.learningOutcome && <p>{classWeek.learningOutcome}</p>}
        {classWeek.classNote && <p className="cur-note">{classWeek.classNote}</p>}
      </div>
      <div className="table-wrap">
        <table className="cur-grid">
          <thead>
            <tr>
              <th>Day</th>
              {periodNos.map(n => <th key={n}>P{n}</th>)}
              <th>Home connection</th>
            </tr>
          </thead>
          <tbody>
            {classWeek.days.map(day => (
              <tr key={day.id} className={day.status === 'COMPLETED' ? 'done' : undefined}>
                <th scope="row">
                  <button type="button" className="cur-link" disabled={!canManage} onClick={() => onEditDay(day)}>
                    <strong>{DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</strong>
                    <span className="cur-muted">{day.title ?? 'Add title'}</span>
                  </button>
                  {day.status === 'COMPLETED' && <span className="cur-status done">Done</span>}
                </th>
                {periodNos.map(n => {
                  const period = day.periods.find(p => p.periodNo === n);
                  return (
                    <td key={n}>
                      {period ? (
                        <button type="button" className={period.done ? 'cur-cell done' : 'cur-cell'} onClick={() => onEditPeriod(day, n, period)}>
                          <span className="cur-subject">{period.subject}</span>
                          <span>{period.topic}</span>
                        </button>
                      ) : canManage ? (
                        <button type="button" className="cur-cell empty" onClick={() => onEditPeriod(day, n)} aria-label={`Add P${n}`}>+</button>
                      ) : <span className="cur-muted">-</span>}
                    </td>
                  );
                })}
                <td className="cur-home-cell">{day.homeConnection ?? ''}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {classWeek.assessmentChecklist.length > 0 && (
        <details className="cur-checklist">
          <summary>Friday assessment checklist</summary>
          <ul>{classWeek.assessmentChecklist.map(item => <li key={item}>{item}</li>)}</ul>
        </details>
      )}
    </div>
  );
}

function PeriodDrawer({ day, periodNo, period, canManage, onClose, onSaved }: {
  day: DayPlanView; periodNo: number; period?: PeriodView; canManage: boolean; onClose: () => void; onSaved: () => void;
}) {
  const [form, setForm] = useState({
    subject: period?.subject ?? '',
    learningDomain: period?.learningDomain ?? '',
    topic: period?.topic ?? '',
    objective: period?.objective ?? '',
    materials: period?.materials ?? '',
    steps: (period?.activitySteps ?? []).join('\n'),
    assessment: period?.assessment ?? '',
    videoUrl: period?.videoUrl ?? '',
    durationMinutes: period?.durationMinutes?.toString() ?? ''
  });
  const [error, setError] = useState('');
  const set = (key: keyof typeof form) => (e: { target: { value: string } }) => setForm({ ...form, [key]: e.target.value });

  async function save(e: React.FormEvent) {
    e.preventDefault();
    const body: PeriodInput = {
      subject: form.subject,
      learningDomain: form.learningDomain || null,
      topic: form.topic,
      objective: form.objective || null,
      materials: form.materials || null,
      activitySteps: form.steps.split('\n').map(s => s.trim()).filter(Boolean),
      assessment: form.assessment || null,
      videoUrl: form.videoUrl || null,
      durationMinutes: form.durationMinutes ? Number(form.durationMinutes) : null
    };
    try {
      await curriculumApi.savePeriod(day.id, periodNo, body);
      onSaved();
    } catch (err) {
      setError(errorText(err, 'Could not save the period'));
    }
  }

  async function remove() {
    if (!window.confirm(`Delete P${periodNo} from this day?`)) return;
    await curriculumApi.deletePeriod(day.id, periodNo);
    onSaved();
  }

  return (
    <div className="cur-drawer-overlay" onClick={onClose}>
      <aside className="cur-drawer" onClick={e => e.stopPropagation()}>
        <div className="cur-drawer-head">
          <h3>P{periodNo} · {DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</h3>
          <button type="button" className="secondary small" onClick={onClose}>Close</button>
        </div>
        {!canManage && period ? <PeriodDetails period={period} /> : (
          <form onSubmit={save} className="cur-form">
            <label>Subject<input value={form.subject} onChange={set('subject')} required placeholder="English" /></label>
            <label>Topic<input value={form.topic} onChange={set('topic')} required placeholder="Phonics /s/" /></label>
            <label>Learning domain<input value={form.learningDomain} onChange={set('learningDomain')} placeholder="Language and literacy" /></label>
            <label>Objective<textarea rows={2} value={form.objective} onChange={set('objective')} /></label>
            <label>Materials<textarea rows={2} value={form.materials} onChange={set('materials')} /></label>
            <label>Activity steps (one per line)<textarea rows={5} value={form.steps} onChange={set('steps')} /></label>
            <label>Assessment<textarea rows={2} value={form.assessment} onChange={set('assessment')} /></label>
            <div className="cur-form-row">
              <label>Minutes<input type="number" min={5} max={120} value={form.durationMinutes} onChange={set('durationMinutes')} /></label>
              <label>Video link<input type="url" value={form.videoUrl} onChange={set('videoUrl')} placeholder="https://" /></label>
            </div>
            {error && <p className="alert alert-error">{error}</p>}
            <div className="cur-drawer-foot">
              {period && <button type="button" className="secondary error-text" onClick={remove}>Delete</button>}
              <button type="submit" className="primary">Save period</button>
            </div>
          </form>
        )}
      </aside>
    </div>
  );
}

function DayDrawer({ day, onClose, onSaved }: { day: DayPlanView; onClose: () => void; onSaved: () => void }) {
  const [title, setTitle] = useState(day.title ?? '');
  const [homeConnection, setHomeConnection] = useState(day.homeConnection ?? '');
  const [teacherNote, setTeacherNote] = useState(day.teacherNote ?? '');

  async function save(e: React.FormEvent) {
    e.preventDefault();
    await curriculumApi.updateDay(day.id, { title, homeConnection, teacherNote });
    onSaved();
  }

  return (
    <div className="cur-drawer-overlay" onClick={onClose}>
      <aside className="cur-drawer" onClick={e => e.stopPropagation()}>
        <div className="cur-drawer-head">
          <h3>{DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</h3>
          <button type="button" className="secondary small" onClick={onClose}>Close</button>
        </div>
        <form onSubmit={save} className="cur-form">
          <label>Day title<input value={title} onChange={e => setTitle(e.target.value)} /></label>
          <label>Home connection (shown to parents)<textarea rows={3} value={homeConnection} onChange={e => setHomeConnection(e.target.value)} /></label>
          <label>Teacher note (staff only)<textarea rows={3} value={teacherNote} onChange={e => setTeacherNote(e.target.value)} /></label>
          <div className="cur-drawer-foot"><button type="submit" className="primary">Save day</button></div>
        </form>
      </aside>
    </div>
  );
}

// ------------------------------------------------------------------ Setup

function firstMondayOnOrAfter(iso: string): string {
  const [y, m, d] = iso.split('-').map(Number);
  const date = new Date(y, m - 1, d);
  while (date.getDay() !== 1) date.setDate(date.getDate() + 1);
  return toIsoDate(date);
}

function SetupView({ schoolId, year, classes, onLoaded }: {
  schoolId: string; year: AcademicYear; classes: SchoolClass[]; onLoaded: () => void;
}) {
  const [firstMonday, setFirstMonday] = useState(firstMondayOnOrAfter(year.startDate));
  const [tracks, setTracks] = useState<Record<string, CurriculumTrack | ''>>(
    () => Object.fromEntries(classes.map(c => [c.classId, guessTrack(c.name, c.code)]))
  );
  const [library, setLibrary] = useState<LibrarySummary | null>(null);
  const [result, setResult] = useState<LoadLibraryResult | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => { curriculumApi.library().then(setLibrary).catch(() => setLibrary(null)); }, []);
  useEffect(() => { setFirstMonday(firstMondayOnOrAfter(year.startDate)); }, [year.startDate]);

  const mapped = classes.filter(c => tracks[c.classId]);

  async function load() {
    setError('');
    setResult(null);
    if (firstMondayOnOrAfter(firstMonday) !== firstMonday) {
      setError('The first teaching day must be a Monday.');
      return;
    }
    setBusy(true);
    try {
      const res = await curriculumApi.load({
        schoolId,
        academicYearId: year.yearId,
        firstMonday,
        classes: mapped.map(c => ({ classId: c.classId, track: tracks[c.classId] as CurriculumTrack }))
      });
      setResult(res);
      onLoaded();
    } catch (err) {
      setError(errorText(err, 'Could not load the curriculum'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="cur-setup">
      <p>
        Copy the Mother Goose curriculum into <strong>{year.name}</strong>. Every week and day is created with real dates.
        Running this again later is safe: it adds newly released weeks and never overwrites days your teachers have edited or completed.
      </p>
      {library && (
        <p className="cur-muted">
          Library: {library.calendar.length} teaching weeks. Written so far: {Object.entries(library.contentWeeks)
            .map(([t, w]) => `${TRACK_LABELS[t as CurriculumTrack]} ${w.length}`).join(', ')}.
        </p>
      )}
      <label className="cur-field">First teaching Monday
        <input type="date" value={firstMonday} onChange={e => setFirstMonday(e.target.value)} />
      </label>

      <div className="table-wrap">
        <table className="module-table">
          <thead><tr><th>Class</th><th>Curriculum track</th></tr></thead>
          <tbody>
            {classes.map(c => (
              <tr key={c.classId}>
                <td>{c.name}</td>
                <td>
                  <select value={tracks[c.classId] ?? ''} onChange={e => setTracks({ ...tracks, [c.classId]: e.target.value as CurriculumTrack | '' })}>
                    <option value="">Not included</option>
                    {(Object.keys(TRACK_LABELS) as CurriculumTrack[]).map(t => <option key={t} value={t}>{TRACK_LABELS[t]}</option>)}
                  </select>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {error && <p className="alert alert-error">{error}</p>}
      {result && (
        <p className="cur-success">
          Done: {result.weeksCreated} weeks and {result.dayPlansCreated} day plans created, {result.dayPlansFilled} days filled with lesson plans
          {result.dayPlansSkippedCustomized > 0 && `, ${result.dayPlansSkippedCustomized} edited days kept as they were`}.
        </p>
      )}
      <button type="button" className="primary" disabled={busy || mapped.length === 0} onClick={load}>
        {busy ? 'Loading...' : `Load curriculum for ${mapped.length} class${mapped.length === 1 ? '' : 'es'}`}
      </button>
    </div>
  );
}

// ------------------------------------------------------------------ Parent

function ParentView({ schoolId, yearId, classId }: { schoolId: string; yearId: string; classId: string }) {
  const [weeks, setWeeks] = useState<WeekSummary[]>([]);
  const [weekId, setWeekId] = useState('');
  const [summary, setSummary] = useState<ParentWeekSummary | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    curriculumApi.weeks(schoolId, yearId).then(list => {
      setWeeks(list);
      setWeekId(currentWeek(list)?.id ?? '');
    }).catch(err => setError(errorText(err, 'Could not load weeks')));
  }, [schoolId, yearId]);

  useEffect(() => {
    if (!weekId) return;
    setError('');
    curriculumApi.parentWeek(weekId, classId).then(setSummary)
      .catch(err => { setSummary(null); setError(errorText(err, 'No plan for this week')); });
  }, [weekId, classId]);

  return (
    <div className="cur-parent">
      <label className="cur-field">Week
        <select value={weekId} onChange={e => setWeekId(e.target.value)}>
          {weeks.map(w => <option key={w.id} value={w.id}>W{w.weekNo} · {formatDate(w.startDate)} · {w.title ?? w.theme}</option>)}
        </select>
      </label>
      {error && <p className="cur-empty">{error}</p>}
      {summary && (
        <>
          <div className="cur-theme-banner">
            <div>
              <span className="cur-kicker">{summary.monthName} · Week {summary.weekNo}</span>
              <h3>{summary.theme}{summary.title ? `: ${summary.title}` : ''}</h3>
              {summary.learningOutcome && <p>{summary.learningOutcome}</p>}
            </div>
          </div>
          <div className="cur-parent-days">
            {summary.days.map(d => (
              <article key={d.planDate} className="cur-parent-day">
                <h4>{DAY_SHORT[d.dayOfWeek]} {formatDate(d.planDate)} {d.status === 'COMPLETED' && <span className="cur-status done">Done</span>}</h4>
                {d.title && <p><strong>{d.title}</strong></p>}
                <ul>{d.topics.map(t => <li key={t}>{t}</li>)}</ul>
                {d.homeConnection && <p className="cur-home"><strong>At home:</strong> {d.homeConnection}</p>}
              </article>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
