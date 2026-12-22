import { useEffect, useMemo, useRef, useState } from 'react';
import { useRouteTab } from '../routes';
import { jsPDF } from 'jspdf';
import { Check, CheckCircle2, Download, FilePlus2, FileSpreadsheet, Plus, RotateCcw, Save, ChevronRight, Trophy, Users, Sigma, NotebookPen } from 'lucide-react';
import autoTable from 'jspdf-autotable';
import { printAccentRgb, printTableHeadStyles } from '../theme';
import { reportCardPdf, reportCardsPdf, type ReportCard } from './reportCard';
import {
  createExam,
  createExamPaper,
  fetchAcademicYears,
  fetchVisibleClasses,
  fetchExamPapers,
  fetchExamResults,
  fetchExams,
  fetchPaperMarks,
  fetchProgressReports,
  fetchProgressTemplate,
  fetchStudentsByClass,
  fetchSubjects,
  saveMarks,
  saveProgressReport,
  updateExamStatus,
  type ExamPaper,
  type ExamSummary,
  type ProgressReport,
  type StudentResult
} from '../api';
import Dialog from './ui/Dialog';
import { BarList, ChartCard, Kpi, Meter } from './ui/charts';
import { initials } from './AppNav';

type Tab = 'progress' | 'marks' | 'results';

const EXAM_TYPES = [
  { value: 'TERM', label: 'Term' },
  { value: 'UNIT_TEST', label: 'Unit test' },
  { value: 'ASSESSMENT', label: 'Assessment' },
  { value: 'ANNUAL', label: 'Annual' }
];
const typeLabel = (t: string) => EXAM_TYPES.find((x) => x.value === t)?.label ?? t.replace('_', ' ').toLowerCase();

function studentName(s: any): string {
  return `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();
}
const fmt = (iso?: string | null) => (iso ? new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '');
const dateRange = (e: ExamSummary) => (e.startDate ? (e.endDate && e.endDate !== e.startDate ? `${fmt(e.startDate)} – ${fmt(e.endDate)}` : fmt(e.startDate)) : 'No dates set');

function StatusPill({ status }: { status: ExamSummary['status'] }) {
  const cls = status === 'COMPLETED' ? 'paid' : status === 'CANCELLED' ? 'inactive' : 'pending';
  const label = status === 'COMPLETED' ? 'Completed' : status === 'CANCELLED' ? 'Cancelled' : 'Scheduled';
  return <span className={`status-pill ${cls}`}>{label}</span>;
}

const todayIso = () => new Date().toLocaleDateString('en-CA');

/**
 * The assessment a teacher or admin most likely wants on opening: the most recent completed one;
 * failing that, the most recent that has started (and was not cancelled); failing that, the next one coming.
 * Exams come sorted newest first.
 */
export function latestAssessment(exams: ExamSummary[], today = todayIso()): ExamSummary | null {
  const live = exams.filter((e) => e.status !== 'CANCELLED');
  const done = live.filter((e) => e.status === 'COMPLETED');
  const latestDone = [...done].sort((a, b) => (b.endDate ?? b.startDate ?? '').localeCompare(a.endDate ?? a.startDate ?? ''))[0];
  if (latestDone) return latestDone;
  const started = live.find((e) => !e.startDate || e.startDate <= today);
  if (started) return started;
  return [...live].sort((a, b) => (a.startDate ?? '').localeCompare(b.startDate ?? ''))[0] ?? exams[0] ?? null;
}

export default function ExamModule({ schoolId, schoolName, canManage = false }: { schoolId: string; schoolName?: string; canManage?: boolean }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classId, setClassId] = useState(() => sessionStorage.getItem('mgps-exam-class') || '');
  const [exams, setExams] = useState<ExamSummary[]>([]);
  const [examId, setExamId] = useState('');
  const [students, setStudents] = useState<any[]>([]);
  const [tab, setTab] = useRouteTab<Tab>(['progress', 'marks', 'results'], 'progress', 'mgps-exam-tab');
  const [showNewExam, setShowNewExam] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => { if (classId) sessionStorage.setItem('mgps-exam-class', classId); }, [classId]);

  useEffect(() => {
    fetchVisibleClasses(schoolId)
      .then((list) => {
        setClasses(list);
        setClassId((c) => (c && list.some((x: any) => x.classId === c) ? c : list[0]?.classId ?? ''));
      })
      .catch((e) => setError(e.message));
    fetchExams(schoolId).then(setExams).catch((e) => setError(e.message));
  }, [schoolId]);

  useEffect(() => {
    if (!classId) return;
    fetchStudentsByClass(schoolId, classId)
      .then((list) => setStudents(list.sort((a, b) => studentName(a).localeCompare(studentName(b)))))
      .catch((e) => setError(e.message));
  }, [schoolId, classId]);

  const classExams = useMemo(
    () => exams.filter((e) => e.classId === classId).sort((a, b) => (b.startDate ?? '').localeCompare(a.startDate ?? '')),
    [exams, classId]
  );
  const exam = classExams.find((e) => e.examId === examId) ?? null;
  const className = classes.find((c) => c.classId === classId)?.name ?? '';

  const latestId = useMemo(() => latestAssessment(classExams)?.examId ?? '', [classExams]);
  useEffect(() => {
    if (!classExams.some((e) => e.examId === examId)) setExamId(latestId || classExams[0]?.examId || '');
  }, [classExams, examId, latestId]);


  /** Re-read the exam so its marks / reports counts match what was just saved. */
  async function refreshExams() {
    try { setExams(await fetchExams(schoolId)); } catch { /* the next load will catch up */ }
  }
  const marksMissing = exam && exam.marksExpected != null ? Math.max(0, exam.marksExpected - (exam.marksEntered ?? 0)) : 0;

  async function changeStatus(status: ExamSummary['status']) {
    if (!exam) return;
    try {
      const updated = await updateExamStatus(exam.examId, status);
      setExams((list) => list.map((e) => (e.examId === updated.examId ? updated : e)));
      setError(null);
    } catch (e: any) {
      setError(e.message);
    }
  }

  return (
    <div className="layout" style={{ gap: 16 }}>
      <section className="card exam-toolbar">
        <div className="exam-toolbar-top">
          <label className="field" style={{ minWidth: 220 }}>Class
            <select value={classId} onChange={(e) => setClassId(e.target.value)}>
              {classes.length === 0 && <option value="">No classes yet</option>}
              {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
            </select>
          </label>
          {canManage && <button type="button" className="secondary" onClick={() => setShowNewExam(true)} disabled={!classId}><Plus size={16} aria-hidden /> New exam</button>}
        </div>
        {classExams.length > 0 && (
          <div className="exam-cards" role="listbox" aria-label="Exams">
            {classExams.map((e) => (
              <button key={e.examId} type="button" role="option" aria-selected={e.examId === examId}
                className={`exam-card ${e.examId === examId ? 'on' : ''}`} onClick={() => setExamId(e.examId)}>
                <strong>{e.name}</strong>
                <span className="muted">{typeLabel(e.examType)} · {dateRange(e)}</span>
                <span className="exam-card-pills"><StatusPill status={e.status} />{e.examId === latestId && <span className="exam-latest-tag">Latest result</span>}</span>
                {e.marksExpected != null && (e.papers ?? 0) > 0 && (
                  <span className="muted exam-card-progress">Marks {e.marksEntered ?? 0}/{e.marksExpected} · Reports {e.reportsWritten ?? 0}/{e.students ?? 0}</span>
                )}
              </button>
            ))}
          </div>
        )}
      </section>

      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}

      {showNewExam && (
        <NewExamDialog schoolId={schoolId} classId={classId} className={className} onClose={() => setShowNewExam(false)}
          onCreated={(created) => {
            setExams((list) => [...list, created]);
            setExamId(created.examId);
            setShowNewExam(false);
          }} />
      )}

      {!exam && classExams.length === 0 && classId && (
        <div className="empty-state">
          <strong>No exams for {className} yet.</strong>
          {canManage ? <>
            Create one to write progress reports and record marks.
            <div style={{ marginTop: 12 }}><button type="button" className="primary" onClick={() => setShowNewExam(true)}><FilePlus2 size={16} aria-hidden /> New exam</button></div>
          </> : 'The school admin sets up exams. Once one is created you can write progress reports and enter marks here.'}
        </div>
      )}

      {exam && (
        <>
          <div className="exam-head">
            <div className="tabs" role="tablist">
              {([['progress', 'Progress reports'], ['marks', 'Marks'], ['results', 'Results']] as [Tab, string][]).map(([t, label]) => (
                <button key={t} type="button" role="tab" aria-selected={tab === t} className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>{label}</button>
              ))}
            </div>
            {canManage && exam.status === 'SCHEDULED' && <button type="button" className="secondary" onClick={() => changeStatus('COMPLETED')} disabled={marksMissing > 0}
              title={marksMissing > 0 ? `${marksMissing} marks still to enter` : undefined}><CheckCircle2 size={16} aria-hidden /> Mark exam completed</button>}
            {canManage && exam.status === 'COMPLETED' && <button type="button" className="secondary" onClick={() => changeStatus('SCHEDULED')}><RotateCcw size={16} aria-hidden /> Reopen exam</button>}
          </div>

          {canManage && exam.status === 'SCHEDULED' && marksMissing > 0 && (
            <p className="muted" style={{ margin: 0, fontSize: '0.85rem' }}>
              {marksMissing} of {exam.marksExpected} marks still to enter. The exam can be completed once every child has a mark (or is marked absent) in every paper.
            </p>
          )}
          {exam.status !== 'SCHEDULED' && (
            <p className="notice" role="status" style={{ margin: 0 }}>
              {exam.status === 'COMPLETED'
                ? (canManage ? 'This exam is completed, so marks and progress reports are locked. Reopen it to make a correction.'
                  : 'This exam is completed, so marks and progress reports are locked. Ask the school admin to reopen it if something needs correcting.')
                : 'This exam was cancelled, so marks and progress reports can’t be changed.'}
            </p>
          )}

          {students.length === 0 ? (
            <div className="empty-state"><strong>No children in this class.</strong>{canManage ? 'Put children in this class from Student Management.' : 'Ask the school office to add children to this class.'}</div>
          ) : tab === 'progress' ? (
            <ProgressReportsTab exam={exam} students={students} onError={setError} onSaved={refreshExams} />
          ) : tab === 'marks' ? (
            <MarksTab exam={exam} classId={classId} students={students} canManage={canManage} onError={setError} onSaved={refreshExams} />
          ) : (
            <ResultsTab exam={exam} classId={classId} className={className} schoolName={schoolName} students={students} onError={setError} />
          )}
        </>
      )}
    </div>
  );
}

function NewExamDialog({ schoolId, classId, className, onCreated, onClose }: {
  schoolId: string; classId: string; className: string; onCreated: (e: ExamSummary) => void; onClose: () => void;
}) {
  const [form, setForm] = useState({ name: '', examType: 'TERM', startDate: '', endDate: '' });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit() {
    if (!form.name.trim()) { setError('Give the exam a name.'); return; }
    if (form.startDate && form.endDate && form.endDate < form.startDate) { setError('The end date is before the start date.'); return; }
    setSaving(true);
    setError(null);
    try {
      const years = await fetchAcademicYears(schoolId);
      const active = years.find((y: any) => y.isActive);
      if (!active) throw new Error('Make an academic session current first (School setup → Academic Session).');
      const created = await createExam({
        schoolId, classId, academicYearId: active.yearId, name: form.name.trim(), examType: form.examType,
        startDate: form.startDate || undefined, endDate: form.endDate || undefined
      });
      onCreated(created);
    } catch (err: any) {
      setError(err.message || 'Could not create the exam');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog title="New exam" subtitle={`For ${className}`} onClose={onClose} size="sm"
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" onClick={submit} disabled={saving}>{saving ? 'Creating…' : 'Create exam'}</button>
      </>}>
      <div className="layout" style={{ gap: 14 }}>
        <label className="field">Name
          <input autoFocus value={form.name} placeholder="e.g. Term 1 assessment" onChange={(e) => setForm({ ...form, name: e.target.value })} />
        </label>
        <div className="field">
          <span>Type</span>
          <div className="chips">
            {EXAM_TYPES.map((t) => (
              <button key={t.value} type="button" className={`chip ${form.examType === t.value ? 'on' : ''}`} onClick={() => setForm({ ...form, examType: t.value })}>{t.label}</button>
            ))}
          </div>
        </div>
        <div className="form-row-2">
          <label className="field"><span>Starts <span className="help">optional</span></span><input type="date" value={form.startDate} onChange={(e) => setForm({ ...form, startDate: e.target.value })} /></label>
          <label className="field"><span>Ends <span className="help">optional</span></span><input type="date" value={form.endDate} min={form.startDate || undefined} onChange={(e) => setForm({ ...form, endDate: e.target.value })} /></label>
        </div>
        {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}

/* ------------------------------------------------------------------ Progress reports */

/** What each point of the default scale means, in words a teacher can apply the same way across children. */
const SCALE_MEANING: Record<string, string> = {
  'Excellent': 'Does it on their own, most days, and often goes further.',
  'Good': 'Does it on their own most of the time.',
  'Developing': 'Does it with a prompt or some help, or only sometimes.',
  'Needs support': 'Not yet, even with help. Plan what to try next.'
};

/** What to watch for in each default skill area: things you can see a young child do in class. */
const AREA_LOOK_FOR: Record<string, string> = {
  'Language and communication': 'Speaks in sentences, listens to a story, answers “why” and “what next”, knows sounds and letters.',
  'Early numeracy': 'Counts objects one by one, matches numbers to quantities, sorts by size, shape or colour.',
  'Fine motor skills': 'Holds a crayon or pencil, colours within lines, tears and pastes, threads beads, uses scissors.',
  'Gross motor skills': 'Runs, jumps, balances, throws and catches, climbs safely.',
  'Social and emotional': 'Takes turns, shares, says how they feel, settles after an upset, follows class routines.',
  'Creativity and expression': 'Draws, sings, moves to music, joins in pretend play, makes something of their own.',
  'General awareness': 'Names family, colours, animals, seasons; talks about the world around them.'
};

/** How to write an observational progress report: shown above the class list, open until the first report is saved. */
function ObservationGuide({ scale, openAtStart }: { scale: string[]; openAtStart: boolean }) {
  const [open, setOpen] = useState(openAtStart);
  useEffect(() => { setOpen(openAtStart); }, [openAtStart]);
  return (
    <details className="card obs-guide" open={open} onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary><strong>How to write a progress report</strong> <span className="muted">Rate what you have seen the child do, not a single test</span></summary>
      <div className="obs-guide-body">
        <ol>
          <li><strong>Observe over the term.</strong> Base each rating on what the child does in class across several days: activities, play, circle time. One good or bad day should not decide it.</li>
          <li><strong>Keep a real example.</strong> For each area, think of one thing you saw, such as “counts 10 blocks without help” or “waits for a turn on the slide”. If you have no example, watch for it this week before you rate.</li>
          <li><strong>Rate against the child, not the class.</strong> Use the scale below the same way for every child. Do not compare children with each other.</li>
          <li><strong>Write remarks parents can use.</strong> Start with a strength, mention what the child enjoys, and end with one next step the family can try at home. Avoid labels such as “slow” or “naughty”.</li>
        </ol>
        {scale.length > 0 && (
          <dl className="obs-scale">
            {scale.map((r) => (
              <div key={r}><dt>{r}</dt><dd>{SCALE_MEANING[r] ?? ''}</dd></div>
            ))}
          </dl>
        )}
        <p className="muted" style={{ margin: 0 }}>Each skill area below shows what to look for. Areas you leave blank do not appear on the report card.</p>
      </div>
    </details>
  );
}

function ProgressReportsTab({ exam, students, onError, onSaved }: { exam: ExamSummary; students: any[]; onError: (m: string) => void; onSaved?: () => void }) {
  const locked = exam.status !== 'SCHEDULED';
  const [template, setTemplate] = useState<{ skillAreas: string[]; ratingScale: string[] }>({ skillAreas: [], ratingScale: [] });
  const [reports, setReports] = useState<Record<string, ProgressReport>>({});
  const [studentId, setStudentId] = useState('');
  const [ratings, setRatings] = useState<Record<string, string>>({});
  const [remarks, setRemarks] = useState('');
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    fetchProgressTemplate().then(setTemplate).catch((e) => onError(e.message));
    fetchProgressReports(exam.examId)
      .then((list) => setReports(Object.fromEntries(list.map((r) => [r.studentId, r]))))
      .catch((e) => onError(e.message));
  }, [exam.examId]);

  // Open on the class list: no child's report is shown until someone picks a child.
  const formRef = useRef<HTMLElement | null>(null);
  function pick(id: string) {
    setStudentId(id);
    // On phones the form sits below the list; bring it into view.
    if (window.matchMedia('(max-width: 900px)').matches) {
      setTimeout(() => formRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 50);
    }
  }
  const firstTodo = students.find((s) => !reports[s.studentId]);

  useEffect(() => {
    const existing = reports[studentId];
    setRatings(Object.fromEntries((existing?.ratings ?? []).map((r) => [r.skillArea, r.rating])));
    setRemarks(existing?.overallRemarks ?? '');
    setMessage(null);
  }, [studentId, reports]);

  const areas = useMemo(() => {
    const extra = Object.values(reports).flatMap((r) => r.ratings.map((x) => x.skillArea));
    return Array.from(new Set([...template.skillAreas, ...extra]));
  }, [template, reports]);

  const doneCount = students.filter((s) => reports[s.studentId]).length;
  const student = students.find((s) => s.studentId === studentId);
  const ratedCount = areas.filter((a) => ratings[a]).length;

  function nextTodo(after: string): string | null {
    const i = students.findIndex((s) => s.studentId === after);
    const order = [...students.slice(i + 1), ...students.slice(0, i)];
    return order.find((s) => !reports[s.studentId] && s.studentId !== after)?.studentId ?? null;
  }

  async function save(goNext: boolean) {
    setSaving(true);
    try {
      const payload = {
        overallRemarks: remarks || undefined,
        ratings: areas.filter((a) => ratings[a]).map((a) => ({ skillArea: a, rating: ratings[a] }))
      };
      const saved = await saveProgressReport(exam.examId, studentId, payload);
      setReports((r) => ({ ...r, [studentId]: saved }));
      onSaved?.();
      if (goNext) {
        const next = nextTodo(studentId);
        if (next) setStudentId(next);
        else setMessage('Saved — every report is written.');
      } else {
        setMessage('Saved.');
      }
    } catch (e: any) {
      onError(e.message || 'Could not save report');
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
    {!locked && <ObservationGuide scale={template.ratingScale} openAtStart={doneCount === 0} />}
    <div className="exam-split">
      <section className="card exam-roster">
        <div className="exam-roster-head">
          {locked && doneCount === 0 ? (
            <div className="muted">No progress reports were written for this exam.</div>
          ) : <>
            <div><strong>{doneCount} of {students.length}</strong> <span className="muted">reports written</span></div>
            <Meter value={doneCount} max={students.length} status={doneCount === students.length ? 'good' : undefined} label="Reports written" />
          </>}
        </div>
        <ul>
          {students.map((s) => {
            const done = !!reports[s.studentId];
            return (
              <li key={s.studentId}>
                <button type="button" className={`roster-item ${s.studentId === studentId ? 'on' : ''}`} onClick={() => pick(s.studentId)}>
                  <span className={`avatar ${done ? 'done' : ''}`} aria-hidden>{done ? <Check size={15} /> : initials(s.firstName, s.lastName)}</span>
                  <span className="roster-name">{studentName(s)}</span>
                  <span className={done ? 'amount-ok' : 'muted'} style={{ fontSize: '0.78rem' }}>{done ? 'Done' : locked ? 'Not written' : 'To do'}</span>
                </button>
              </li>
            );
          })}
        </ul>
      </section>

      <section className="card exam-form" ref={formRef}>
        {!student && (
          <div className="empty-state" style={{ margin: 0 }}>
            <strong>Pick a child from the list</strong>
            {locked ? 'Their report opens here to read. This exam is closed, so reports cannot be changed.'
              : firstTodo ? 'Their report opens here. Reports still to write are marked “To do”.' : 'Every report for this exam is written. Pick a child to read or change theirs.'}
            {firstTodo && !locked && (
              <div style={{ marginTop: 12 }}>
                <button type="button" className="primary" onClick={() => pick(firstTodo.studentId)}>Start with {studentName(firstTodo)}</button>
              </div>
            )}
          </div>
        )}
        {student && (
          <>
            <div className="student-head" style={{ marginBottom: 4 }}>
              <span className="avatar" aria-hidden>{initials(student.firstName, student.lastName)}</span>
              <div style={{ minWidth: 0 }}>
                <h3 style={{ margin: 0 }}>{studentName(student)}</h3>
                <span className="muted" style={{ fontSize: '0.84rem' }}>{exam.name} · {ratedCount} of {areas.length} areas rated</span>
              </div>
            </div>
            <div className="rating-grid">
              {areas.map((area) => (
                <div key={area} className="rating-row">
                  <span className="rating-area">{area}{AREA_LOOK_FOR[area] && !locked && <small className="rating-hint">{AREA_LOOK_FOR[area]}</small>}</span>
                  <div className="chips" role="radiogroup" aria-label={area}>
                    {template.ratingScale.map((r) => (
                      <button key={r} type="button" role="radio" disabled={locked} aria-checked={ratings[area] === r}
                        className={`chip ${ratings[area] === r ? 'on' : ''}`}
                        onClick={() => setRatings((cur) => ({ ...cur, [area]: cur[area] === r ? '' : r }))}>{r}</button>
                    ))}
                  </div>
                </div>
              ))}
            </div>
            <label className="field" style={{ marginTop: 6 }}>Teacher’s remarks
              <textarea rows={4} disabled={locked} value={remarks} placeholder="Strengths, interests and what to work on next" onChange={(e) => setRemarks(e.target.value)} />
            </label>
            <div className="actions" style={{ marginTop: 4, alignItems: 'center', justifyContent: 'flex-start' }}>
              <button type="button" className="primary" disabled={locked || saving || !studentId} onClick={() => save(true)}>
                {saving ? 'Saving…' : <>Save and next <ChevronRight size={16} aria-hidden /></>}
              </button>
              <button type="button" className="secondary" disabled={locked || saving || !studentId} onClick={() => save(false)}><Save size={16} aria-hidden /> Save</button>
              {message && <span className="amount-ok" style={{ fontSize: '0.86rem' }}>{message}</span>}
            </div>
          </>
        )}
      </section>
    </div>
    </>
  );
}

/* ------------------------------------------------------------------ Marks */

type MarkDraft = { marks: string; absent: boolean; remarks: string };

function MarksTab({ exam, classId, students, canManage, onError, onSaved }: { exam: ExamSummary; classId: string; students: any[]; canManage: boolean; onError: (m: string) => void; onSaved?: () => void }) {
  const locked = exam.status !== 'SCHEDULED';
  const [papers, setPapers] = useState<ExamPaper[]>([]);
  const [subjects, setSubjects] = useState<any[]>([]);
  const [paperId, setPaperId] = useState('');
  const [marks, setMarks] = useState<Record<string, MarkDraft>>({});
  const [saved, setSaved] = useState<Record<string, MarkDraft>>({});
  const [showPaperForm, setShowPaperForm] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    fetchExamPapers(exam.examId).then((list) => { setPapers(list); setPaperId(list[0]?.scheduleId ?? ''); }).catch((e) => onError(e.message));
    fetchSubjects(classId).then(setSubjects).catch((e) => onError(e.message));
  }, [exam.examId, classId]);

  useEffect(() => {
    if (!paperId) return;
    setMessage(null);
    fetchPaperMarks(paperId)
      .then((list) => {
        const byStudent = Object.fromEntries(list.map((m) => [m.studentId, m]));
        const next = Object.fromEntries(students.map((s) => {
          const m = byStudent[s.studentId];
          return [s.studentId, { marks: m?.marksObtained != null ? String(m.marksObtained) : '', absent: m?.absent ?? false, remarks: m?.remarks ?? '' }];
        }));
        setMarks(next);
        setSaved(next);
      })
      .catch((e) => onError(e.message));
  }, [paperId, students]);

  const subjectName = (id: string) => subjects.find((s) => s.id === id)?.name ?? 'Subject';
  const paper = papers.find((p) => p.scheduleId === paperId);
  const max = paper?.maxMarks ?? 0;

  const stats = useMemo(() => {
    const vals = students.map((s) => marks[s.studentId]).filter((m) => m && !m.absent && m.marks !== '').map((m) => Number(m!.marks)).filter((n) => !Number.isNaN(n) && n >= 0 && n <= max);
    const absent = students.filter((s) => marks[s.studentId]?.absent).length;
    const avg = vals.length ? vals.reduce((a, b) => a + b, 0) / vals.length : null;
    return { entered: vals.length + absent, absent, avg, high: vals.length ? Math.max(...vals) : null, low: vals.length ? Math.min(...vals) : null };
  }, [marks, students, max]);

  const invalid = (m?: MarkDraft) => !!m && !m.absent && m.marks !== '' && (Number.isNaN(Number(m.marks)) || Number(m.marks) < 0 || Number(m.marks) > max);
  const invalidCount = students.filter((s) => invalid(marks[s.studentId])).length;
  const changed = students.filter((s) => JSON.stringify(marks[s.studentId]) !== JSON.stringify(saved[s.studentId])).length;

  async function save() {
    if (!paper) return;
    if (invalidCount > 0) { onError(`Marks must be between 0 and ${paper.maxMarks}. Fix the boxes outlined in red.`); return; }
    const entries = students
      .map((s) => ({ s, m: marks[s.studentId] }))
      .filter(({ m }) => m && (m.absent || m.marks !== ''))
      .map(({ s, m }) => ({ studentId: s.studentId, absent: m.absent, marksObtained: m.absent ? null : Number(m.marks), remarks: m.remarks || null }));
    setSaving(true);
    try {
      await saveMarks(paper.scheduleId, entries);
      setSaved(marks);
      setMessage(`Saved marks for ${entries.length} of ${students.length} children.`);
      onSaved?.();
    } catch (e: any) {
      onError(e.message || 'Could not save marks');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="layout" style={{ gap: 16 }}>
      <div className="chips" role="listbox" aria-label="Papers">
        {papers.map((p) => (
          <button key={p.scheduleId} type="button" role="option" aria-selected={p.scheduleId === paperId}
            className={`chip paper-chip ${p.scheduleId === paperId ? 'on' : ''}`} onClick={() => setPaperId(p.scheduleId)}>
            <strong>{subjectName(p.subjectId)}</strong><span>{fmt(p.examDate)} · out of {p.maxMarks}</span>
          </button>
        ))}
        {canManage && !locked && <button type="button" className="chip paper-chip add" onClick={() => setShowPaperForm(true)}><Plus size={14} aria-hidden /> Add a paper</button>}
      </div>

      {showPaperForm && (
        <AddPaperDialog exam={exam} subjects={subjects} usedSubjectIds={papers.map((p) => p.subjectId)} onClose={() => setShowPaperForm(false)}
          onCreated={(created) => { setPapers((p) => [...p, created]); setPaperId(created.scheduleId); setShowPaperForm(false); }} />
      )}

      {papers.length === 0 && (
        <div className="empty-state"><strong>No papers yet.</strong>Add a paper for each subject in this exam, then enter marks here.</div>
      )}

      {paper && (
        <>
          <div className="summary-strip">
            <div><span>Entered</span><strong>{stats.entered} of {students.length}</strong></div>
            <div><span>Class average</span><strong>{stats.avg == null ? '—' : `${Math.round(stats.avg * 10) / 10} / ${max}`}</strong></div>
            <div><span>Highest</span><strong>{stats.high ?? '—'}</strong></div>
            <div><span>Lowest</span><strong>{stats.low ?? '—'}</strong></div>
            <div><span>Absent</span><strong>{stats.absent}</strong></div>
          </div>

          <section className="card" style={{ padding: 0 }}>
            <div className="table-wrap" style={{ border: 0 }}>
              <table className="module-table marks-table">
                <thead><tr><th>Child</th><th>Marks out of {max}</th><th>Absent</th><th>Remark</th></tr></thead>
                <tbody>
                  {students.map((s) => {
                    const m = marks[s.studentId] ?? { marks: '', absent: false, remarks: '' };
                    const set = (patch: Partial<MarkDraft>) => { setMessage(null); setMarks((all) => ({ ...all, [s.studentId]: { ...m, ...patch } })); };
                    const bad = invalid(m);
                    const pctVal = !m.absent && m.marks !== '' && !bad && max ? Math.round((Number(m.marks) / max) * 100) : null;
                    return (
                      <tr key={s.studentId} className={m.absent ? 'is-absent' : ''}>
                        <td><span className="cell-person"><span className="avatar" aria-hidden>{initials(s.firstName, s.lastName)}</span><strong>{studentName(s)}</strong></span></td>
                        <td>
                          <span className="mark-cell">
                            <input type="number" inputMode="decimal" min="0" max={max} step="0.5" value={m.absent ? '' : m.marks} disabled={locked || m.absent}
                              className={bad ? 'invalid' : ''} aria-invalid={bad} aria-label={`Marks for ${studentName(s)}`}
                              onChange={(e) => set({ marks: e.target.value })} />
                            {pctVal != null && <span className="muted">{pctVal}%</span>}
                            {bad && <span className="error-inline">0–{max}</span>}
                          </span>
                        </td>
                        <td>
                          <button type="button" className={`chip ${m.absent ? 'on absent-chip' : ''}`} disabled={locked} aria-pressed={m.absent} onClick={() => set({ absent: !m.absent })}>
                            {m.absent ? 'Absent' : 'Present'}
                          </button>
                        </td>
                        <td><input disabled={locked} value={m.remarks} placeholder="Optional" onChange={(e) => set({ remarks: e.target.value })} aria-label={`Remark for ${studentName(s)}`} /></td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </section>

          {!locked && <div className="save-bar">
            <span className="save-bar-msg">
              {message ? <span className="amount-ok">{message}</span>
                : invalidCount > 0 ? <span className="amount-due">{invalidCount} mark{invalidCount === 1 ? '' : 's'} out of range</span>
                : changed > 0 ? <><strong>{changed}</strong> unsaved change{changed === 1 ? '' : 's'}</>
                : <span className="muted">{subjectName(paper.subjectId)} · all saved</span>}
            </span>
            <button type="button" className="primary" onClick={save} disabled={locked || saving || changed === 0}><Save size={16} aria-hidden /> {saving ? 'Saving…' : 'Save marks'}</button>
          </div>}
        </>
      )}
    </div>
  );
}

function AddPaperDialog({ exam, subjects, usedSubjectIds, onCreated, onClose }: {
  exam: ExamSummary; subjects: any[]; usedSubjectIds: string[]; onCreated: (p: ExamPaper) => void; onClose: () => void;
}) {
  const [form, setForm] = useState({ subjectId: '', examDate: exam.startDate ?? '', startTime: '09:30', endTime: '10:30', maxMarks: '25' });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const available = subjects.filter((s) => !usedSubjectIds.includes(s.id));

  async function submit() {
    if (!form.subjectId) { setError('Pick a subject.'); return; }
    if (!form.examDate) { setError('Pick the date of the paper.'); return; }
    if (!(Number(form.maxMarks) > 0)) { setError('Maximum marks must be more than 0.'); return; }
    if (form.endTime <= form.startTime) { setError('The paper must end after it starts.'); return; }
    setSaving(true);
    setError(null);
    try {
      onCreated(await createExamPaper({
        examId: exam.examId, subjectId: form.subjectId, examDate: form.examDate,
        startTime: form.startTime, endTime: form.endTime, maxMarks: Number(form.maxMarks)
      }));
    } catch (err: any) {
      setError(err.message || 'Could not add the paper');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog title="Add a paper" subtitle={exam.name} onClose={onClose} size="sm"
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" onClick={submit} disabled={saving}>{saving ? 'Adding…' : 'Add paper'}</button>
      </>}>
      <div className="layout" style={{ gap: 14 }}>
        <div className="field">
          <span>Subject</span>
          {available.length === 0 ? <p className="note" style={{ margin: 0 }}>Every subject of this class already has a paper. Add subjects in Subject Management.</p> : (
            <div className="chips">
              {available.map((s) => (
                <button key={s.id} type="button" className={`chip ${form.subjectId === s.id ? 'on' : ''}`} onClick={() => setForm({ ...form, subjectId: s.id })}>{s.name}</button>
              ))}
            </div>
          )}
        </div>
        <div className="form-row-2">
          <label className="field">Date<input type="date" value={form.examDate} onChange={(e) => setForm({ ...form, examDate: e.target.value })} /></label>
          <label className="field">Out of (max marks)<input type="number" min="1" value={form.maxMarks} onChange={(e) => setForm({ ...form, maxMarks: e.target.value })} /></label>
        </div>
        <div className="form-row-2">
          <label className="field">Starts<input type="time" value={form.startTime} onChange={(e) => setForm({ ...form, startTime: e.target.value })} /></label>
          <label className="field">Ends<input type="time" value={form.endTime} onChange={(e) => setForm({ ...form, endTime: e.target.value })} /></label>
        </div>
        {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}

/* ------------------------------------------------------------------ Results */

/** A+ before A before B…; A1 before A2. */
function gradeOrder(a: string, b: string): number {
  const key = (g: string) => [g.replace(/[^A-Z]/gi, '').toUpperCase(), g.includes('+') ? 0 : g.includes('-') ? 2 : 1, Number(g.replace(/\D/g, '') || 0)] as const;
  const [la, pa, na] = key(a); const [lb, pb, nb] = key(b);
  return la.localeCompare(lb) || pa - pb || na - nb;
}

function ResultsTab({ exam, classId, className, schoolName, students, onError }: {
  exam: ExamSummary; classId: string; className: string; schoolName?: string; students: any[]; onError: (m: string) => void;
}) {
  const [results, setResults] = useState<StudentResult[]>([]);
  const [reports, setReports] = useState<Record<string, ProgressReport>>({});
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    setLoaded(false);
    Promise.all([
      fetchExamResults(exam.examId, classId).then(setResults),
      fetchProgressReports(exam.examId).then((list) => setReports(Object.fromEntries(list.map((r) => [r.studentId, r]))))
    ]).catch((e) => onError(e.message)).finally(() => setLoaded(true));
  }, [exam.examId, classId]);

  const resultByStudent = Object.fromEntries(results.map((r) => [r.studentId, r]));
  const scored = results.filter((r) => r.totalMaxMarks && r.percentage != null);
  const avg = scored.length ? Math.round((scored.reduce((a, r) => a + (r.percentage ?? 0), 0) / scored.length) * 10) / 10 : null;
  const top = [...scored].sort((a, b) => (b.percentage ?? 0) - (a.percentage ?? 0))[0];
  const written = students.filter((s) => reports[s.studentId]).length;

  const grades = useMemo(() => {
    const counts = new Map<string, number>();
    scored.forEach((r) => { if (r.grade) counts.set(r.grade, (counts.get(r.grade) ?? 0) + 1); });
    return [...counts.entries()].sort((a, b) => gradeOrder(a[0], b[0]));
  }, [results]);

  const rows = [...students].sort((a, b) => {
    const ra = resultByStudent[a.studentId]?.rank ?? 9999;
    const rb = resultByStudent[b.studentId]?.rank ?? 9999;
    return ra - rb || studentName(a).localeCompare(studentName(b));
  });

  function cardFor(student: any): ReportCard {
    const result = resultByStudent[student.studentId];
    const report = reports[student.studentId];
    return {
      schoolName, examName: exam.name, examDate: exam.endDate ?? exam.startDate, className, studentName: studentName(student), admissionNumber: student.admissionNumber,
      marksObtained: result?.totalMarksObtained, maxMarks: result?.totalMaxMarks, percentage: result?.percentage,
      grade: result?.grade, rank: result?.rank, ratings: report?.ratings, remarks: report?.overallRemarks
    };
  }

  function printReportCard(student: any) {
    reportCardPdf(cardFor(student));
  }

  /** Children with something to show: marks or a written report. */
  const printable = rows.filter((s) => reports[s.studentId] || resultByStudent[s.studentId]?.totalMaxMarks);
  function printAllCards() {
    const ordered = [...printable].sort((a, b) => studentName(a).localeCompare(studentName(b)));
    reportCardsPdf(ordered.map(cardFor), `${className}_${exam.name}_report_cards`.replace(/\s+/g, '_').replace(/[^\w-]/g, '') + '.pdf');
  }

  /** The whole class in one file: one row per child, plus every report card for the PDF. */
  function resultTable() {
    const skills = [...new Set(rows.flatMap((s) => reports[s.studentId]?.ratings.map((r) => r.skillArea) ?? []))];
    const head = ['Rank', 'Child', 'Adm. no', 'Marks', 'Out of', 'Percentage', 'Grade', ...skills, 'Remarks'];
    const body = rows.map((s) => {
      const r = resultByStudent[s.studentId];
      const rep = reports[s.studentId];
      const has = r && r.totalMaxMarks;
      return [has ? r.rank ?? '' : '', studentName(s), s.admissionNumber ?? '', has ? r.totalMarksObtained ?? 0 : '', has ? r.totalMaxMarks : '',
        has ? r.percentage ?? '' : '', r?.grade ?? '', ...skills.map((k) => rep?.ratings.find((x) => x.skillArea === k)?.rating ?? ''), rep?.overallRemarks ?? ''];
    });
    return { head, body };
  }

  const fileBase = `${className}_${exam.name}_results`.replace(/\s+/g, '_').replace(/[^\w-]/g, '');

  function exportResultsCsv() {
    const { head, body } = resultTable();
    const cell = (v: unknown) => { const t = String(v ?? ''); return /[",\n]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t; };
    const csv = '\ufeff' + [head, ...body].map((r) => r.map(cell).join(',')).join('\n');
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }));
    const a = document.createElement('a'); a.href = url; a.download = `${fileBase}.csv`; a.click();
    URL.revokeObjectURL(url);
  }

  function exportResultsPdf() {
    const { head, body } = resultTable();
    const doc = new jsPDF({ orientation: 'landscape' });
    doc.setFontSize(15);
    doc.setTextColor(...printAccentRgb());
    doc.text(`${schoolName ?? ''} · ${exam.name} · ${className}`.replace(/^ · /, ''), 14, 16);
    doc.setTextColor(0, 0, 0);
    doc.setFontSize(10);
    doc.text(`${students.length} children · class average ${avg == null ? '-' : `${avg}%`} · printed ${new Date().toLocaleDateString('en-IN')}`, 14, 23);
    autoTable(doc, { startY: 28, head: [head], body: body.map((r) => r.map(String)), styles: { fontSize: 8 }, headStyles: printTableHeadStyles(), columnStyles: { [head.length - 1]: { cellWidth: 70 } } });
    doc.save(`${fileBase}.pdf`);
  }

  return (
    <div className="layout" style={{ gap: 16 }}>
      <div className="kpi-row">
        <Kpi label="Class average" icon={<Sigma size={18} />} value={avg == null ? '—' : `${avg}%`} sub={`${scored.length} of ${students.length} children with marks`}>
          {avg != null && <Meter value={avg} label="Class average" />}
        </Kpi>
        <Kpi label="Top of the class" icon={<Trophy size={18} />} value={top ? `${top.percentage}%` : '—'} sub={top ? top.studentName : 'No marks yet'} />
        {exam.status !== 'SCHEDULED' && written === 0 ? (
          <Kpi label="Progress reports" icon={<NotebookPen size={18} />} value="None" sub="Not written for this exam" />
        ) : (
          <Kpi label="Progress reports" icon={<NotebookPen size={18} />} value={`${written} of ${students.length}`} sub={written === students.length ? 'All written' : `${students.length - written} still to write`}>
            <Meter value={written} max={students.length || 1} status={written === students.length ? 'good' : undefined} label="Progress reports written" />
          </Kpi>
        )}
        <Kpi label="Children" icon={<Users size={18} />} value={students.length} sub={className} />
      </div>

      <div className="dash-grid" style={{ alignItems: 'start' }}>
        <ChartCard className="span-4" title="Grade spread" subtitle="Children per grade"
          table={{ columns: ['Grade', 'Children'], numeric: [false, true], rows: grades.map(([g, n]) => [g, n]) }}>
          <BarList empty={loaded ? 'Grades appear once marks are entered.' : 'Loading…'}
            items={grades.map(([g, n]) => ({ key: g, name: `Grade ${g}`, parts: [n], tip: `Grade ${g}: ${n} child${n === 1 ? '' : 'ren'}` }))} />
        </ChartCard>

        <section className="chart-card span-8">
          <div className="chart-card-head"><div><h3>Results</h3><p>Ranked by percentage · download each child’s report card</p></div>
            <div className="report-export">
              <button type="button" className="secondary small" disabled={!loaded} onClick={exportResultsCsv}><FileSpreadsheet size={14} aria-hidden /> Excel (CSV)</button>
              <button type="button" className="secondary small" disabled={!loaded} onClick={exportResultsPdf}><Download size={14} aria-hidden /> Class PDF</button>
              <button type="button" className="secondary small" disabled={!loaded || printable.length === 0} onClick={printAllCards}
                title={printable.length === 0 ? 'No marks or reports yet' : `One page per child (${printable.length})`}><Download size={14} aria-hidden /> All report cards</button>
            </div>
          </div>
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th className="num">#</th><th>Child</th><th className="num">Marks</th><th>Percentage</th><th>Grade</th><th>Report</th><th></th></tr></thead>
              <tbody>
                {rows.map((s) => {
                  const r = resultByStudent[s.studentId];
                  const has = r && r.totalMaxMarks;
                  return (
                    <tr key={s.studentId}>
                      <td className="num muted">{has ? r.rank ?? '—' : '—'}</td>
                      <td><strong>{studentName(s)}</strong></td>
                      <td className="num nowrap">{has ? `${r.totalMarksObtained ?? 0} / ${r.totalMaxMarks}` : '—'}</td>
                      <td style={{ minWidth: 140 }}>
                        {has ? <div className="inline-meter"><Meter value={r.percentage ?? 0} label={`${studentName(s)} percentage`} /><span>{r.percentage}%</span></div> : <span className="muted">—</span>}
                      </td>
                      <td>{r?.grade ? <span className="grade-badge">{r.grade}</span> : <span className="muted">—</span>}</td>
                      <td><span className={`status-pill ${reports[s.studentId] ? 'paid' : 'inactive'}`}>{reports[s.studentId] ? 'Written' : 'Missing'}</span></td>
                      <td className="nowrap"><button type="button" className="secondary small" onClick={() => printReportCard(s)}><Download size={14} aria-hidden /> Report card</button></td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </div>
  );
}
