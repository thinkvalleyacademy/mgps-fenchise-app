import { useCallback, useEffect, useMemo, useState } from 'react';
import { Clock, Copy, Eraser } from 'lucide-react';
import { timetableApi } from '../../api';
import type { TtGrid, TtLesson, TtSetup, TtSlot } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import TimetableUploadsModule from '../TimetableUploadsModule';
import WeekGrid, { DAY_LONG, hmRange, sectionLabel } from './WeekGrid';
import { BellDialog, CellDialog, CopyDialog } from './TimetableDialogs';
import Substitutions from './Substitutions';

type Tab = 'builder' | 'cover' | 'teachers' | 'week' | 'classes' | 'child' | 'files';

const errText = (e: unknown, fallback: string) => (e instanceof Error ? e.message : fallback);

/**
 * The timetable (#59): a bell schedule for the school, a week per section built period by period,
 * teacher clashes refused at save, and cover for teachers on leave. Uploaded files stay as reference.
 */
export default function TimetableModule({ schoolId, roles }: { schoolId: string; roles: string[] }) {
  const manager = roles.some((r) => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r));
  const parent = !manager && roles.some((r) => ['PARENT', 'STUDENT'].includes(r));
  const teacher = !manager && !parent && roles.includes('TEACHER');
  const staff = !manager && !parent;

  const tabs: { id: Tab; label: string }[] = manager
    ? [{ id: 'builder', label: 'Class timetables' }, { id: 'cover', label: 'Cover' }, { id: 'teachers', label: 'Teachers' }, { id: 'files', label: 'Files' }]
    : parent ? [{ id: 'child', label: 'Timetable' }, { id: 'files', label: 'Files' }]
    : [...(teacher ? [{ id: 'week' as Tab, label: 'My week' }] : []), { id: 'classes', label: 'Classes' }, { id: 'cover', label: 'Cover' }, { id: 'files', label: 'Files' }];
  const [tab, setTab] = useState<Tab>(tabs[0].id);

  const [setup, setSetup] = useState<TtSetup | null>(null);
  const [setupErr, setSetupErr] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (parent) return;
    setSetupErr(null);
    timetableApi.setup().then(setSetup).catch((e) => setSetupErr(errText(e, 'Could not load the timetable')));
  }, [parent, attempt]);

  return (
    <div className="layout tt-module">
      <div className="module-header" style={{ marginBottom: 0, alignItems: 'center' }}>
        <div className="tabs" role="tablist">
          {tabs.map((t) => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id} className={tab === t.id ? 'active' : ''} onClick={() => setTab(t.id)}>{t.label}</button>
          ))}
        </div>
        {setup && <span className="muted small">Session {setup.academicYear.name}</span>}
      </div>

      {tab === 'files' ? <TimetableUploadsModule schoolId={schoolId} canManage={manager} embedded />
        : tab === 'child' ? <ChildView />
        : tab === 'cover' ? <Substitutions />
        : setupErr ? <ErrorState message={setupErr} onRetry={() => setAttempt((n) => n + 1)} />
        : !setup ? <section className="card"><SkeletonRows rows={6} label="Loading timetable" /></section>
        : tab === 'builder' ? <Builder setup={setup} onSetup={setSetup} />
        : tab === 'teachers' ? <TeacherView setup={setup} />
        : tab === 'week' ? <MyWeek />
        : staff ? <SectionView setup={setup} /> : null}
    </div>
  );
}

/** Loads one grid and keeps it in step with the week the user is looking at. */
function useGrid(load: ((weekOf?: string) => Promise<TtGrid>) | null, key: string) {
  const [grid, setGrid] = useState<TtGrid | null>(null);
  const [weekOf, setWeekOf] = useState<string | undefined>();
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => { setWeekOf(undefined); }, [key]);
  useEffect(() => {
    if (!load) return;
    let live = true;
    setError(null);
    load(weekOf).then((g) => { if (live) setGrid(g); }).catch((e) => { if (live) setError(errText(e, 'Could not load')); });
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, weekOf, attempt]);
  return { grid, setGrid, weekOf, setWeekOf, error, retry: () => setAttempt((n) => n + 1) };
}

function SectionPicker({ setup, value, onChange, label = 'Class' }: { setup: TtSetup; value: string; onChange: (id: string) => void; label?: string }) {
  return (
    <label className="tt-picker">{label}
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        {setup.sections.map((s) => <option key={s.id} value={s.id}>{sectionLabel(s)}</option>)}
      </select>
    </label>
  );
}

function Builder({ setup, onSetup }: { setup: TtSetup; onSetup: (s: TtSetup) => void }) {
  const [sectionId, setSectionId] = useState(setup.sections[0]?.id ?? '');
  const load = useCallback((w?: string) => timetableApi.section(sectionId, w), [sectionId]);
  const { grid, setWeekOf, error, retry } = useGrid(sectionId ? load : null, sectionId);
  const [editing, setEditing] = useState<{ day: number; slot: TtSlot; lesson?: TtLesson } | null>(null);
  const [bells, setBells] = useState(false);
  const [copying, setCopying] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const [warnings, setWarnings] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const periods = setup.slots.filter((s) => s.kind === 'PERIOD').length;
  const section = setup.sections.find((s) => s.id === sectionId);
  const filled = grid?.lessons.length ?? 0;
  const total = periods * setup.days.length;

  async function clear() {
    if (!section || !window.confirm(`Clear every period of ${sectionLabel(section)}? Cover arranged for those lessons goes too.`)) return;
    setBusy(true);
    try { const r = await timetableApi.clearSection(sectionId); setNote(`Cleared ${r.cleared} period${r.cleared === 1 ? '' : 's'}.`); retry(); }
    catch (e) { setNote(errText(e, 'Could not clear')); }
    finally { setBusy(false); }
  }

  if (setup.sections.length === 0) {
    return <section className="card empty-state"><strong>No sections yet</strong>Add classes and sections in Section Management first.</section>;
  }

  return (
    <section className="card tt-builder">
      <div className="tt-toolbar">
        <SectionPicker setup={setup} value={sectionId} onChange={(id) => { setSectionId(id); setNote(null); setWarnings([]); }} />
        <div className="tt-toolbar-actions">
          <button type="button" className="secondary small" onClick={() => setBells(true)}><Clock size={15} aria-hidden /> Periods &amp; days</button>
          <button type="button" className="secondary small" disabled={!filled} onClick={() => setCopying(true)}><Copy size={15} aria-hidden /> Copy to…</button>
          <button type="button" className="secondary small" disabled={!filled || busy} onClick={clear}><Eraser size={15} aria-hidden /> Clear</button>
        </div>
      </div>

      {setup.slots.length === 0 ? (
        <div className="empty-state">
          <strong>Set the school day first</strong>
          Add the periods and breaks once; every class uses the same bell times.
          <div style={{ marginTop: 12 }}><button type="button" className="primary" onClick={() => setBells(true)}>Set periods &amp; days</button></div>
        </div>
      ) : (
        <>
          <p className="muted small tt-summary">
            {setup.days.map((d) => DAY_LONG[d].slice(0, 3)).join(', ')} · {hmRange(setup.slots[0].start, setup.slots[setup.slots.length - 1].end)} · {periods} periods a day
            {grid && <> · <strong>{filled}</strong> of {total} filled</>}. Click a period to set what happens and who teaches it.
          </p>
          {note && <p className="hint" role="status">{note}</p>}
          {warnings.map((w) => <p key={w} className="hint warning-inline" role="status">{w}</p>)}
          {error && !grid ? <ErrorState message={error} onRetry={retry} /> : !grid ? <SkeletonRows rows={6} label="Loading class" /> : (
            <WeekGrid grid={grid} show="teacher" onWeek={setWeekOf} onCell={(day, slot, lesson) => setEditing({ day, slot, lesson })} />
          )}
        </>
      )}

      {editing && (
        <CellDialog setup={setup} sectionId={sectionId} day={editing.day} slot={editing.slot} lesson={editing.lesson}
          onClose={() => setEditing(null)} onSaved={(g) => { setWarnings(g.warnings ?? []); setEditing(null); retry(); }} />
      )}
      {bells && <BellDialog setup={setup} onClose={() => setBells(false)} onSaved={(s) => { onSetup(s); setBells(false); retry(); }} />}
      {copying && <CopyDialog setup={setup} fromId={sectionId} onClose={() => setCopying(false)} onDone={(msg) => { setCopying(false); setNote(msg); }} />}
    </section>
  );
}

function TeacherView({ setup }: { setup: TtSetup }) {
  const [teacherId, setTeacherId] = useState(setup.teachers[0]?.id ?? '');
  const load = useCallback((w?: string) => timetableApi.teacher(teacherId, w), [teacherId]);
  const { grid, setWeekOf, error, retry } = useGrid(teacherId ? load : null, teacherId);
  if (setup.teachers.length === 0) return <section className="card empty-state"><strong>No teachers yet</strong>Add teaching staff in Staff Management.</section>;
  return (
    <section className="card">
      <div className="tt-toolbar">
        <label className="tt-picker">Teacher
          <select value={teacherId} onChange={(e) => setTeacherId(e.target.value)}>
            {setup.teachers.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
          </select>
        </label>
        {grid && <span className="muted small">{grid.lessons.length} period{grid.lessons.length === 1 ? '' : 's'} a week</span>}
      </div>
      {error && !grid ? <ErrorState message={error} onRetry={retry} /> : !grid ? <SkeletonRows rows={6} label="Loading teacher" /> : (
        <><WeekGrid grid={grid} show="section" onWeek={setWeekOf} /><Covers grid={grid} /></>
      )}
    </section>
  );
}

function SectionView({ setup }: { setup: TtSetup }) {
  const [sectionId, setSectionId] = useState(setup.sections[0]?.id ?? '');
  const load = useCallback((w?: string) => timetableApi.section(sectionId, w), [sectionId]);
  const { grid, setWeekOf, error, retry } = useGrid(sectionId ? load : null, sectionId);
  if (setup.sections.length === 0) return <section className="card empty-state"><strong>No classes yet</strong></section>;
  return (
    <section className="card">
      <div className="tt-toolbar"><SectionPicker setup={setup} value={sectionId} onChange={setSectionId} /></div>
      {error && !grid ? <ErrorState message={error} onRetry={retry} /> : !grid ? <SkeletonRows rows={6} label="Loading class" /> : <WeekGrid grid={grid} show="teacher" onWeek={setWeekOf} />}
    </section>
  );
}

/** Cover this teacher takes for others this week. */
function Covers({ grid }: { grid: TtGrid }) {
  if (!grid.covers?.length) return null;
  const slot = (id: string) => grid.slots.find((s) => s.id === id);
  return (
    <div className="tt-covers">
      <h3>Covering this week</h3>
      <ul>
        {grid.covers.map((c) => {
          const s = slot(c.slotId);
          return (
            <li key={c.id}>
              <strong>{new Date(`${c.date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })}</strong>
              {' · '}{s ? `${s.label} ${hmRange(s.start, s.end)}` : ''} · {c.sectionName} · {c.activity}
              {c.forTeacherName && <span className="muted"> for {c.forTeacherName}</span>}
            </li>
          );
        })}
      </ul>
    </div>
  );
}

type Mine = Awaited<ReturnType<typeof timetableApi.mine>>;

function useMine() {
  const [data, setData] = useState<Mine | null>(null);
  const [weekOf, setWeekOf] = useState<string | undefined>();
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let live = true;
    setError(null);
    timetableApi.mine(weekOf).then((d) => { if (live) setData(d); }).catch((e) => { if (live) setError(errText(e, 'Could not load your timetable')); });
    return () => { live = false; };
  }, [weekOf, attempt]);
  return { data, setWeekOf, error, retry: () => setAttempt((n) => n + 1) };
}

function MyWeek() {
  const { data, setWeekOf, error, retry } = useMine();
  if (error && !data) return <ErrorState message={error} onRetry={retry} />;
  if (!data) return <section className="card"><SkeletonRows rows={6} label="Loading your week" /></section>;
  const g = data.teacher;
  if (!g) return <section className="card empty-state"><strong>No timetable for you yet</strong>The school office hasn't put you on any class timetable.</section>;
  return (
    <section className="card">
      <p className="muted small tt-summary">{g.lessons.length} period{g.lessons.length === 1 ? '' : 's'} a week. Cover you've been asked to take shows below the grid.</p>
      <WeekGrid grid={g} show="section" onWeek={setWeekOf} />
      <Covers grid={g} />
    </section>
  );
}

function ChildView() {
  const { data, setWeekOf, error, retry } = useMine();
  const children = useMemo(() => data?.children ?? [], [data]);
  const [pick, setPick] = useState('');
  const current = children.find((c) => c.studentId === pick) ?? children[0];
  if (error && !data) return <ErrorState message={error} onRetry={retry} />;
  if (!data) return <section className="card"><SkeletonRows rows={6} label="Loading timetable" /></section>;
  if (children.length === 0) return <section className="card empty-state"><strong>No children linked</strong>Ask the school office to link your child to your account.</section>;
  return (
    <section className="card">
      {children.length > 1 && (
        <div className="chips" role="tablist" aria-label="Child">
          {children.map((c) => (
            <button key={c.studentId} type="button" role="tab" aria-selected={current?.studentId === c.studentId} className={`chip ${current?.studentId === c.studentId ? 'on' : ''}`} onClick={() => setPick(c.studentId)}>{c.studentName}</button>
          ))}
        </div>
      )}
      {!current?.grid ? (
        <div className="empty-state"><strong>No timetable yet</strong>{current?.studentName}'s class timetable hasn't been set up. The school may have shared it under Files.</div>
      ) : current.grid.lessons.length === 0 ? (
        <div className="empty-state"><strong>{current.grid.title}: nothing planned yet</strong>The school may have shared the timetable under Files.</div>
      ) : (
        <>
          <p className="muted small tt-summary">{current.studentName} · {current.grid.title}</p>
          <WeekGrid grid={current.grid} show="teacher" onWeek={setWeekOf} />
        </>
      )}
    </section>
  );
}
