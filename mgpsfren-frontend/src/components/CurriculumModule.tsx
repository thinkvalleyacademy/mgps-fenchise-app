import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useRouteTab } from '../routes';
import { calendarApi, fetchAcademicYears, fetchClasses, fetchMyAccess, ChildRef } from '../api';
import { SkeletonRows, ErrorState } from './ui/States';
import {
  curriculumApi,
  ClassWeekView,
  CurriculumTrack,
  CurriculumVersion,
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

type Tab = 'today' | 'planner' | 'setup';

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

/** Weeks in order, with the breaks between them (a gap of more than a week), named from the school calendar. */
type PlanRow = { kind: 'week'; week: WeekSummary } | { kind: 'break'; from: string; to: string; weeks: number; label: string };

function addDaysIso(iso: string, days: number): string {
  const [y, m, d] = iso.split('-').map(Number);
  return toIsoDate(new Date(y, m - 1, d + days));
}

function daysBetween(a: string, b: string): number {
  const [y1, m1, d1] = a.split('-').map(Number);
  const [y2, m2, d2] = b.split('-').map(Number);
  return Math.round((Date.UTC(y2, m2 - 1, d2) - Date.UTC(y1, m1 - 1, d1)) / 86400000);
}

export function planRows(weeks: WeekSummary[], closures: { title: string; startDate: string; endDate: string }[]): PlanRow[] {
  const rows: PlanRow[] = [];
  weeks.forEach((w, i) => {
    const prev = weeks[i - 1];
    if (prev) {
      const gap = Math.floor(daysBetween(prev.startDate, w.startDate) / 7) - 1;
      if (gap > 0) {
        const from = addDaysIso(prev.startDate, 7);
        const to = addDaysIso(w.startDate, -3);
        const named = closures.filter(c => c.startDate <= to && c.endDate >= from)
          .sort((a, b) => daysBetween(a.startDate, a.endDate) < daysBetween(b.startDate, b.endDate) ? 1 : -1)[0];
        rows.push({ kind: 'break', from, to, weeks: gap, label: named?.title ?? 'Break' });
      }
    }
    rows.push({ kind: 'week', week: w });
  });
  return rows;
}

function isCurrent(w: WeekSummary, today = toIsoDate(new Date())): boolean {
  return w.startDate <= today && today <= addDaysIso(w.startDate, 6);
}

function currentWeek(weeks: WeekSummary[]): WeekSummary | undefined {
  const today = toIsoDate(new Date());
  return weeks.find(w => w.startDate <= today && today <= w.endDate)
    ?? weeks.find(w => w.startDate > today)
    ?? weeks[weeks.length - 1];
}

export function CurriculumModule({ schoolId, role }: { schoolId: string; role: string }) {
  if (role === 'PARENT') {
    return <ParentCurriculum schoolId={schoolId} />;
  }
  return <StaffCurriculum schoolId={schoolId} role={role} />;
}

function StaffCurriculum({ schoolId, role }: { schoolId: string; role: string }) {
  const isAdmin = ADMIN_ROLES.includes(role);
  const canManage = MANAGE_ROLES.includes(role);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [attempt, setAttempt] = useState(0);

  const [years, setYears] = useState<AcademicYear[]>([]);
  const [yearId, setYearId] = useState('');
  const [classes, setClasses] = useState<SchoolClass[]>([]);
  const [classId, setClassId] = useState('');
  const [tab, setTab] = useRouteTab<Tab>(['today', 'planner', 'setup'], 'today');
  const [refreshKey, setRefreshKey] = useState(0);

  useEffect(() => {
    setLoading(true);
    setLoadError('');
    fetchAcademicYears(schoolId).then((list: AcademicYear[]) => {
      setYears(list);
      const active = list.find(y => y.isActive) ?? list[0];
      if (active) setYearId(active.yearId); else setLoading(false);
    }).catch(err => { setYears([]); setLoadError(errorText(err, 'Could not load sessions.')); setLoading(false); });
  }, [schoolId, attempt]);

  useEffect(() => {
    if (!yearId) return;
    setLoading(true);
    // Teachers see only their assigned classes.
    Promise.all([fetchClasses(schoolId, yearId), fetchMyAccess().catch(() => null)]).then(([all, access]) => {
      const allowed = access && !access.unrestricted ? new Set(access.classes.map(c => c.classId)) : null;
      const list: SchoolClass[] = allowed ? all.filter((c: SchoolClass) => allowed.has(c.classId)) : all;
      setClasses(list);
      setClassId(prev => (list.some(c => c.classId === prev) ? prev : list[0]?.classId ?? ''));
    }).catch(err => { setClasses([]); setLoadError(errorText(err, 'Could not load classes.')); })
      .finally(() => setLoading(false));
  }, [schoolId, yearId, attempt]);

  const year = years.find(y => y.yearId === yearId);
  const tabs: { id: Tab; label: string }[] = [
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
        <span className="badge">Set by head office</span>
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

      {loading && <SkeletonRows rows={4} label="Loading curriculum" />}
      {!loading && loadError && <ErrorState message={loadError} onRetry={() => setAttempt(a => a + 1)} />}
      {!loading && !loadError && !yearId && (
        <p className="cur-empty">{isAdmin ? 'Create an academic session first (Academic Session menu).' : 'The school has not set up this session yet.'}</p>
      )}
      {!loading && !loadError && yearId && classes.length === 0 && (
        <p className="cur-empty">{isAdmin
          ? 'No classes in this session yet. Add Playgroup, Nursery, LKG and UKG in Class Management.'
          : 'No classes are assigned to you yet. Ask the school office to assign your classes.'}</p>
      )}

      {!loading && yearId && classes.length > 0 && tab === 'today' && classId && (
        <TodayView key={`${classId}-${refreshKey}`} schoolId={schoolId} classId={classId} canManage={canManage} isAdmin={isAdmin} />
      )}
      {!loading && yearId && classes.length > 0 && tab === 'planner' && (
        <PlannerView key={`${yearId}-${refreshKey}`} schoolId={schoolId} yearId={yearId} classes={classes}
          classId={classId} canManage={canManage} isAdmin={isAdmin} canEditTheme={role === 'SUPER_ADMIN'} />
      )}
      {!loading && yearId && classes.length > 0 && tab === 'setup' && year && (
        <SetupView schoolId={schoolId} year={year} classes={classes}
          onLoaded={() => setRefreshKey(k => k + 1)} />
      )}
    </section>
  );
}

// ------------------------------------------------------------------ Today

function TodayView({ schoolId, classId, canManage, isAdmin }: { schoolId: string; classId: string; canManage: boolean; isAdmin: boolean }) {
  const [date, setDate] = useState(toIsoDate(new Date()));
  const [detail, setDetail] = useState<DayDetail | null>(null);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const [open, setOpen] = useState<number | null>(null);

  const [closedReason, setClosedReason] = useState<string | null>(null);

  const load = useCallback(() => {
    setError('');
    setClosedReason(null);
    calendarApi.day(schoolId, date).then(d => setClosedReason(d.open ? null : (d.reason || 'Closed'))).catch(() => undefined);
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
        <input type="date" aria-label="Day" value={date} onChange={e => setDate(e.target.value)} />
        <button type="button" className="secondary small" onClick={() => shiftDate(1)}>Next day</button>
        {date !== toIsoDate(new Date()) && (
          <button type="button" className="primary small" onClick={() => setDate(toIsoDate(new Date()))}>Back to today</button>
        )}
      </div>

      {closedReason && (
        <div className="card closed-day" role="status">
          <div>
            <strong>School closed · {closedReason}</strong>
            <span className="cur-muted">{formatDate(date, { weekday: 'long', day: 'numeric', month: 'long' })} is a closed day in the school calendar, so there are no lessons to teach.</span>
          </div>
        </div>
      )}
      {error && !closedReason && (
        <p className="cur-empty">
          {error.startsWith('No curriculum plan')
            ? `No lessons are planned for ${formatDate(date, { weekday: 'long', day: 'numeric', month: 'long' })}. Weekends, holidays and break weeks have no plan.`
            : error}{' '}
          {isAdmin
            ? 'If this is a school day, check the curriculum is loaded ("Load curriculum").'
            : 'If this is a school day, ask the school office to load the curriculum.'}
        </p>
      )}

      {detail && (
        <>
          <div className="cur-theme-banner">
            <div>
              <span className="cur-kicker">Week {detail.week.weekNo} · {detail.week.monthName} · {detail.week.theme}</span>
              <h3>{DAY_SHORT[detail.day.dayOfWeek]} {formatDate(detail.day.planDate)}: {detail.day.title ?? 'No title yet'}</h3>
              {detail.learningOutcome && <p><strong>This week:</strong> {detail.learningOutcome}</p>}
              {detail.classNote && <p className="cur-note">{detail.classNote}</p>}
            </div>
            {detail.day.closedReason && <span className="cur-closed-tag">Closed · {detail.day.closedReason}</span>}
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
                  {!p.mandated && <span className="cur-local-tag">Our addition</span>}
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

          {canManage && !detail.day.closedReason && (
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

function PlannerView({ schoolId, yearId, classes, classId, canManage, isAdmin, canEditTheme = false }: {
  schoolId: string; yearId: string; classes: SchoolClass[]; classId: string; canManage: boolean; isAdmin: boolean; canEditTheme?: boolean;
}) {
  const [weeks, setWeeks] = useState<WeekSummary[]>([]);
  const [weekId, setWeekId] = useState('');
  const [detail, setDetail] = useState<WeekDetail | null>(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState<{ day: DayPlanView; periodNo: number; period?: PeriodView } | null>(null);
  const [editingDay, setEditingDay] = useState<DayPlanView | null>(null);
  const [editingTheme, setEditingTheme] = useState(false);
  const [theme, setTheme] = useState('');
  const [closures, setClosures] = useState<{ title: string; startDate: string; endDate: string }[]>([]);
  const [version, setVersion] = useState<CurriculumVersion | null>(null);
  const listRef = useRef<HTMLElement>(null);

  const classNames = useMemo(() => Object.fromEntries(classes.map(c => [c.classId, c.name])), [classes]);

  const loadWeeks = useCallback(() => {
    curriculumApi.weeks(schoolId, yearId).then(list => {
      setWeeks(list);
      setWeekId(prev => (list.some(w => w.id === prev) ? prev : currentWeek(list)?.id ?? ''));
    }).catch(err => setError(errorText(err, 'Could not load weeks')));
  }, [schoolId, yearId]);

  useEffect(loadWeeks, [loadWeeks]);

  // Names for the breaks between weeks, from the school calendar.
  useEffect(() => {
    if (weeks.length === 0) return;
    calendarApi.range(schoolId, weeks[0].startDate, weeks[weeks.length - 1].endDate)
      .then(v => setClosures(v.events.filter(e => e.closesSchool)))
      .catch(() => setClosures([]));
  }, [schoolId, weeks]);

  useEffect(() => {
    if (!isAdmin) return;
    curriculumApi.version(schoolId, yearId).then(setVersion).catch(() => setVersion(null));
  }, [schoolId, yearId, isAdmin]);

  // Keep the open week in sight in the side list, without scrolling the page.
  useEffect(() => {
    const list = listRef.current;
    const el = list?.querySelector<HTMLElement>('.cur-week.active');
    if (list && el) list.scrollTop = el.offsetTop - list.offsetTop - list.clientHeight / 2 + el.clientHeight / 2;
  }, [weekId, weeks]);

  const loadWeek = useCallback(() => {
    if (!weekId) { setDetail(null); return; }
    curriculumApi.week(weekId, classId || undefined)
      .then(d => { setDetail(d); setTheme(d.week.theme); })
      .catch(err => setError(errorText(err, 'Could not load week')));
  }, [weekId, classId]);

  useEffect(loadWeek, [loadWeek]);

  const rows = useMemo(() => planRows(weeks, closures), [weeks, closures]);
  const thisWeek = useMemo(() => weeks.find(w => isCurrent(w)) ?? null, [weeks]);
  // In a break there's no "this week": the jump goes to the week lessons restart.
  const nowWeek = useMemo(() => thisWeek ?? currentWeek(weeks) ?? null, [thisWeek, weeks]);
  const breakNow = useMemo(() => {
    const today = toIsoDate(new Date());
    return thisWeek ? null : rows.find(r => r.kind === 'break' && r.from <= today && today <= addDaysIso(r.to, 2)) as Extract<PlanRow, { kind: 'break' }> | undefined;
  }, [thisWeek, rows]);
  const index = weeks.findIndex(w => w.id === weekId);
  const counts = useMemo(() => {
    const periods = (detail?.classes ?? []).flatMap(c => c.days.flatMap(d => d.periods));
    return { headOffice: periods.filter(p => p.mandated).length, ours: periods.filter(p => !p.mandated).length };
  }, [detail]);

  async function toggleParents(hidden: boolean) {
    if (!detail) return;
    try {
      const w = await curriculumApi.setParentVisibility(detail.week.id, hidden);
      setDetail({ ...detail, week: { ...detail.week, hiddenFromParents: w.hiddenFromParents } });
      setWeeks(list => list.map(x => (x.id === w.id ? { ...x, hiddenFromParents: w.hiddenFromParents } : x)));
    } catch (err) {
      setError(errorText(err, 'Could not change what parents see'));
    }
  }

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
    return <p className="cur-empty">{error || 'The curriculum is not loaded for this session yet.'} {isAdmin ? 'Use "Load curriculum" to set it up.' : 'Ask the school office to load it.'}</p>;
  }

  return (
    <div className="cur-planner">
      <aside className="cur-week-list" ref={listRef} aria-label="Weeks of the session">
        {rows.map((row, i) => {
          if (row.kind === 'break') {
            return (
              <div key={`break-${row.from}`} className="cur-break-row">
                <strong>{row.label}</strong>
                <span>{formatDate(row.from)} to {formatDate(row.to)} · {row.weeks} week{row.weeks === 1 ? '' : 's'}, no lessons</span>
              </div>
            );
          }
          const w = row.week;
          const prevWeek = rows.slice(0, i).reverse().find(r => r.kind === 'week') as { week: WeekSummary } | undefined;
          const newMonth = !prevWeek || prevWeek.week.monthName !== w.monthName;
          return (
            <div key={w.id}>
              {newMonth && <p className="cur-month">{w.monthName}</p>}
              <button type="button" className={`cur-week${w.id === weekId ? ' active' : ''}${isCurrent(w) ? ' now' : ''}`}
                aria-current={w.id === weekId ? 'true' : undefined} onClick={() => setWeekId(w.id)}>
                <span>W{w.weekNo} · {w.title ?? w.theme}{isCurrent(w) && <span className="cur-now-tag">This week</span>}</span>
                <span className="cur-muted">{formatDate(w.startDate)} to {formatDate(w.endDate)}{w.hiddenFromParents ? ' · hidden from parents' : ''}</span>
                {w.dayPlans > 0 && (
                  <span className="cur-progress"><span style={{ width: `${Math.round((100 * w.completedDayPlans) / w.dayPlans)}%` }} /></span>
                )}
              </button>
            </div>
          );
        })}
      </aside>

      <div className="cur-week-detail">
        <div className="cur-week-nav">
          <button type="button" className="secondary small" disabled={index <= 0} onClick={() => setWeekId(weeks[index - 1].id)} aria-label="Previous week">‹</button>
          <select value={weekId} onChange={e => setWeekId(e.target.value)} aria-label="Week">
            {rows.map(row => row.kind === 'break'
              ? <option key={`b-${row.from}`} disabled>── {row.label} · {formatDate(row.from)} to {formatDate(row.to)} ──</option>
              : <option key={row.week.id} value={row.week.id}>W{row.week.weekNo} · {formatDate(row.week.startDate)} · {row.week.title ?? row.week.theme}{isCurrent(row.week) ? ' (this week)' : ''}</option>)}
          </select>
          <button type="button" className="secondary small" disabled={index < 0 || index >= weeks.length - 1} onClick={() => setWeekId(weeks[index + 1].id)} aria-label="Next week">›</button>
          {nowWeek && nowWeek.id !== weekId && (
            <button type="button" className="primary small" onClick={() => setWeekId(nowWeek.id)}>{thisWeek ? 'Back to this week' : 'Back to next lessons'}</button>
          )}
          {!thisWeek && nowWeek && (
            <span className="cur-muted">{breakNow ? `${breakNow.label} this week.` : 'No lessons this week.'} Lessons restart {formatDate(nowWeek.startDate)}.</span>
          )}
        </div>

        {isAdmin && version && version.appliedVersion !== null && (
          <p className={version.updateAvailable ? 'notice cur-version update' : 'cur-version'}>
            {version.appliedVersion > 0 ? `Head office curriculum v${version.appliedVersion}` : 'Built-in curriculum'}
            {version.appliedAt ? `, loaded ${formatDate(version.appliedAt.slice(0, 10))}` : ''}.
            {version.updateAvailable
              ? ` Version ${version.availableVersion} (${version.availableTitle}) is ready: use "Load curriculum" to update. Completed days and your own activities are kept.`
              : ' Up to date.'}
          </p>
        )}

        {error && <p className="alert alert-error">{error}</p>}
        {detail && (
          <>
            <div className="cur-theme-banner">
              <div>
                <span className="cur-kicker">Week {detail.week.weekNo} · {formatDate(detail.week.startDate)} to {formatDate(detail.week.endDate)}</span>
                {editingTheme && canEditTheme ? (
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
                  {canEditTheme && <button type="button" className="secondary small" onClick={() => setEditingTheme(true)}>Edit theme</button>}
                  <button type="button" className="secondary small" title="Holiday: move this week and all later weeks one week later" onClick={() => shift(1)}>Holiday: push 1 week</button>
                  <button type="button" className="secondary small" title="Move this week and all later weeks one week earlier" onClick={() => shift(-1)}>Pull back 1 week</button>
                </div>
              )}
            </div>

            <div className="cur-legend">
              <span className="cur-legend-item"><span className="cur-swatch mandated" aria-hidden /> Set by head office ({counts.headOffice})</span>
              <span className="cur-legend-item"><span className="cur-swatch local" aria-hidden /> Added by your school ({counts.ours})</span>
              {isAdmin ? (
                <label className="check cur-parent-toggle">
                  <input type="checkbox" checked={!detail.week.hiddenFromParents} onChange={e => toggleParents(!e.target.checked)} />
                  Parents can see this week
                </label>
              ) : detail.week.hiddenFromParents ? <span className="cur-muted">Hidden from parents</span> : null}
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
              <tr key={day.id} className={day.closedReason ? 'closed' : day.status === 'COMPLETED' ? 'done' : undefined}>
                <th scope="row">
                  <button type="button" className="cur-link" disabled={!canManage} onClick={() => onEditDay(day)}>
                    <strong>{DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</strong>
                    <span className="cur-muted">{day.title ?? 'Add title'}</span>
                  </button>
                  {day.status === 'COMPLETED' && <span className="cur-status done">Done</span>}
                  {day.closedReason && <span className="cur-closed-tag">Closed · {day.closedReason}</span>}
                </th>
                {periodNos.map(n => {
                  const period = day.periods.find(p => p.periodNo === n);
                  return (
                    <td key={n}>
                      {period ? (
                        <button type="button" className={`cur-cell${period.done ? ' done' : ''}${period.mandated ? '' : ' local'}`}
                          onClick={() => onEditPeriod(day, n, period)} title={period.mandated ? 'Set by head office' : 'Added by your school'}>
                          <span className="cur-subject">{period.subject}</span>
                          <span>{period.topic}</span>
                          {!period.mandated && <span className="cur-local-tag">Ours</span>}
                        </button>
                      ) : canManage ? (
                        <button type="button" className="cur-cell empty" onClick={() => onEditPeriod(day, n)} aria-label={`Add your own activity in P${n}`} title="Add your own activity">+</button>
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
          <h3>{period ? '' : 'Add your own activity · '}P{periodNo} · {DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</h3>
          <button type="button" className="secondary small" onClick={onClose}>Close</button>
        </div>
        {period && (period.mandated || !canManage) ? (
          <>
            {period.mandated && (
              <p className="notice">Set by head office. You can tick it done on the Today screen and write notes on the day, but not change it. Add your own activity in a free period.</p>
            )}
            <p><strong>{period.subject}</strong>: {period.topic}</p>
            <PeriodDetails period={period} />
          </>
        ) : (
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
  const [error, setError] = useState('');

  async function save(e: React.FormEvent) {
    e.preventDefault();
    try {
      await curriculumApi.updateDay(day.id, {
        ...(day.title ? {} : { title }),
        ...(day.homeConnection ? {} : { homeConnection }),
        teacherNote
      });
      onSaved();
    } catch (err) {
      setError(errorText(err, 'Could not save the day'));
    }
  }

  return (
    <div className="cur-drawer-overlay" onClick={onClose}>
      <aside className="cur-drawer" onClick={e => e.stopPropagation()}>
        <div className="cur-drawer-head">
          <h3>{DAY_SHORT[day.dayOfWeek]} {formatDate(day.planDate)}</h3>
          <button type="button" className="secondary small" onClick={onClose}>Close</button>
        </div>
        <form onSubmit={save} className="cur-form">
          {day.title
            ? <p><strong>Day title</strong> (head office): {day.title}</p>
            : <label>Day title<input value={title} onChange={e => setTitle(e.target.value)} /></label>}
          {day.homeConnection
            ? <p><strong>Home connection</strong> (head office, shown to parents): {day.homeConnection}</p>
            : <label>Home connection (shown to parents)<textarea rows={3} value={homeConnection} onChange={e => setHomeConnection(e.target.value)} /></label>}
          <label>Teacher note (staff only)<textarea rows={3} value={teacherNote} onChange={e => setTeacherNote(e.target.value)} /></label>
          {error && <p className="alert alert-error">{error}</p>}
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

  useEffect(() => { curriculumApi.library(schoolId).then(setLibrary).catch(() => setLibrary(null)); }, [schoolId]);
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
        Copy head office's curriculum into <strong>{year.name}</strong>. Every week and day is created with real dates.
        Running this again later is safe: days already marked complete and activities your school added are kept.
      </p>
      {library && (
        <p className="cur-muted">
          {library.releaseVersion > 0 ? `Head office release v${library.releaseVersion}: ${library.releaseTitle}.` : `${library.releaseTitle}.`}{' '}
          {library.calendar.length} teaching weeks. Written so far: {Object.entries(library.contentWeeks)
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
          Done{result.releaseVersion > 0 ? ` (release v${result.releaseVersion})` : ''}: {result.weeksCreated} weeks and {result.dayPlansCreated} day plans created, {result.dayPlansFilled} days filled with lesson plans
          {result.dayPlansKept > 0 && `, ${result.dayPlansKept} completed days kept as taught`}.
        </p>
      )}
      <button type="button" className="primary" disabled={busy || mapped.length === 0} onClick={load}>
        {busy ? 'Loading...' : `Load curriculum for ${mapped.length} class${mapped.length === 1 ? '' : 'es'}`}
      </button>
    </div>
  );
}

// ------------------------------------------------------------------ Parent

function ParentCurriculum({ schoolId }: { schoolId: string }) {
  const [children, setChildren] = useState<ChildRef[] | null>(null);
  const [studentId, setStudentId] = useState('');
  const [weeks, setWeeks] = useState<WeekSummary[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setError('');
    setChildren(null);
    setWeeks(null);
    Promise.all([fetchMyAccess(attempt > 0), curriculumApi.currentSessionWeeks(schoolId)])
      .then(([access, list]) => {
        const placed = (access.children ?? []).filter(c => c.classId);
        setChildren(placed);
        setStudentId(prev => (placed.some(c => c.studentId === prev) ? prev : placed[0]?.studentId ?? ''));
        setWeeks(list);
      })
      .catch(err => setError(errorText(err, 'Could not load the lesson plans.')));
  }, [schoolId, attempt]);

  const child = children?.find(c => c.studentId === studentId);

  return (
    <section className="module-panel cur-module">
      <div className="module-header">
        <div>
          <p className="section-label">Curriculum</p>
          <h2>What {child ? child.studentName.split(' ')[0] : 'your child'} is learning</h2>
        </div>
        {child?.className && <span className="badge">{child.className}</span>}
      </div>

      {error && <ErrorState message={error} onRetry={() => setAttempt(a => a + 1)} />}
      {!error && (children === null || weeks === null) && <SkeletonRows rows={4} label="Loading lesson plans" />}
      {!error && children && children.length === 0 && (
        <p className="cur-empty">Your child isn't placed in a class yet. Lesson plans appear here once the school assigns a class.</p>
      )}
      {!error && children && children.length > 1 && (
        <div className="cur-filters">
          <label>Child
            <select value={studentId} onChange={e => setStudentId(e.target.value)}>
              {children.map(c => <option key={c.studentId} value={c.studentId}>{c.studentName}{c.className ? ` (${c.className})` : ''}</option>)}
            </select>
          </label>
        </div>
      )}
      {!error && child?.classId && weeks && weeks.length === 0 && (
        <p className="cur-empty">The school hasn't published lesson plans for this session yet. They will appear here week by week.</p>
      )}
      {!error && child?.classId && weeks && weeks.length > 0 && (
        <ParentView key={child.classId} weeks={weeks} classId={child.classId} />
      )}
    </section>
  );
}

function ParentView({ weeks, classId }: { weeks: WeekSummary[]; classId: string }) {
  const [weekId, setWeekId] = useState(() => currentWeek(weeks)?.id ?? '');
  const [summary, setSummary] = useState<ParentWeekSummary | null>(null);
  const [loading, setLoading] = useState(true);
  const [missing, setMissing] = useState(false);

  useEffect(() => {
    if (!weekId) return;
    setLoading(true);
    setMissing(false);
    curriculumApi.parentWeek(weekId, classId).then(setSummary)
      .catch(() => { setSummary(null); setMissing(true); })
      .finally(() => setLoading(false));
  }, [weekId, classId]);

  return (
    <div className="cur-parent">
      <label className="cur-field">Week
        <select value={weekId} onChange={e => setWeekId(e.target.value)}>
          {weeks.map(w => <option key={w.id} value={w.id}>W{w.weekNo} · {formatDate(w.startDate)} · {w.title ?? w.theme}</option>)}
        </select>
      </label>
      {loading && <SkeletonRows rows={3} label="Loading the week" />}
      {!loading && missing && <p className="cur-empty">There's no plan for your child's class this week (it may be a holiday week).</p>}
      {!loading && summary && (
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
                {d.closedReason && <span className="cur-closed-tag">No school · {d.closedReason}</span>}
                {d.title && <p><strong>{d.title}</strong></p>}
                {d.topics.length > 0 ? <ul>{d.topics.map(t => <li key={t}>{t}</li>)}</ul> : <p className="cur-muted">No lessons planned.</p>}
                {d.homeConnection && <p className="cur-home"><strong>At home:</strong> {d.homeConnection}</p>}
              </article>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
