import { useEffect, useMemo, useState } from 'react';
import { jsPDF } from 'jspdf';
import { printAccentRgb } from '../theme';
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

type Tab = 'progress' | 'marks' | 'results';

const EXAM_TYPES = ['TERM', 'UNIT_TEST', 'ASSESSMENT', 'ANNUAL'];

function studentName(s: any): string {
  return `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();
}

export default function ExamModule({ schoolId, schoolName }: { schoolId: string; schoolName?: string }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classId, setClassId] = useState('');
  const [exams, setExams] = useState<ExamSummary[]>([]);
  const [examId, setExamId] = useState('');
  const [students, setStudents] = useState<any[]>([]);
  const [tab, setTab] = useState<Tab>('progress');
  const [showNewExam, setShowNewExam] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchVisibleClasses(schoolId)
      .then((list) => {
        setClasses(list);
        if (list.length > 0) setClassId((c) => c || list[0].classId);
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

  const classExams = useMemo(() => exams.filter((e) => e.classId === classId), [exams, classId]);
  const exam = classExams.find((e) => e.examId === examId) ?? null;
  const className = classes.find((c) => c.classId === classId)?.name ?? '';

  useEffect(() => {
    if (!classExams.some((e) => e.examId === examId)) setExamId(classExams[0]?.examId ?? '');
  }, [classExams, examId]);

  async function changeStatus(status: ExamSummary['status']) {
    if (!exam) return;
    try {
      const updated = await updateExamStatus(exam.examId, status);
      setExams((list) => list.map((e) => (e.examId === updated.examId ? updated : e)));
    } catch (e: any) {
      setError(e.message);
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Examination</p>
          <h2>Assessments and report cards</h2>
        </div>
        <button className="primary small" onClick={() => setShowNewExam((v) => !v)}>{showNewExam ? 'Cancel' : 'New exam'}</button>
      </div>

      <div className="form-grid" style={{ marginBottom: 16 }}>
        <label>Class
          <select value={classId} onChange={(e) => setClassId(e.target.value)}>
            {classes.length === 0 && <option value="">No classes yet</option>}
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
        </label>
        <label>Exam / term
          <select value={examId} onChange={(e) => setExamId(e.target.value)}>
            {classExams.length === 0 && <option value="">No exams for this class yet</option>}
            {classExams.map((e) => <option key={e.examId} value={e.examId}>{e.name} ({e.status.toLowerCase()})</option>)}
          </select>
        </label>
      </div>

      {error && <p className="error-text">{error}</p>}

      {showNewExam && (
        <NewExamForm
          schoolId={schoolId}
          classId={classId}
          onCreated={(created) => {
            setExams((list) => [...list, created]);
            setExamId(created.examId);
            setShowNewExam(false);
          }}
          onError={setError}
        />
      )}

      {exam && (
        <>
          <div className="actions" style={{ marginBottom: 16, flexWrap: 'wrap' }}>
            <div className="tabs" role="tablist">
              {(['progress', 'marks', 'results'] as Tab[]).map((t) => (
                <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? 'primary small' : 'secondary'} onClick={() => setTab(t)}>
                  {t === 'progress' ? 'Progress reports' : t === 'marks' ? 'Marks' : 'Results'}
                </button>
              ))}
            </div>
            {exam.status === 'SCHEDULED' && <button className="secondary" onClick={() => changeStatus('COMPLETED')}>Mark exam completed</button>}
            {exam.status === 'COMPLETED' && <button className="secondary" onClick={() => changeStatus('SCHEDULED')}>Reopen exam</button>}
          </div>

          {students.length === 0 ? (
            <div className="empty-state"><strong>No students in this class.</strong><p>Assign students to the class in Student Management.</p></div>
          ) : tab === 'progress' ? (
            <ProgressReportsTab exam={exam} students={students} onError={setError} />
          ) : tab === 'marks' ? (
            <MarksTab exam={exam} classId={classId} students={students} onError={setError} />
          ) : (
            <ResultsTab exam={exam} classId={classId} className={className} schoolName={schoolName} students={students} onError={setError} />
          )}
        </>
      )}
    </section>
  );
}

function NewExamForm({ schoolId, classId, onCreated, onError }: {
  schoolId: string; classId: string; onCreated: (e: ExamSummary) => void; onError: (m: string) => void;
}) {
  const [form, setForm] = useState({ name: '', examType: 'TERM', startDate: '', endDate: '' });
  const [saving, setSaving] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    try {
      const years = await fetchAcademicYears(schoolId);
      const active = years.find((y: any) => y.isActive);
      if (!active) throw new Error('Activate an academic session first (Academic Session module).');
      const created = await createExam({
        schoolId, classId, academicYearId: active.yearId, name: form.name, examType: form.examType,
        startDate: form.startDate || undefined, endDate: form.endDate || undefined
      });
      onCreated(created);
    } catch (err: any) {
      onError(err.message || 'Could not create exam');
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={submit} className="card-form-wrap" style={{ marginBottom: 20 }}>
      <div className="form-grid">
        <label>Name <input value={form.name} placeholder="Term 1 assessment" onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
        <label>Type
          <select value={form.examType} onChange={(e) => setForm({ ...form, examType: e.target.value })}>
            {EXAM_TYPES.map((t) => <option key={t} value={t}>{t.replace('_', ' ').toLowerCase()}</option>)}
          </select>
        </label>
        <label>Start date <input type="date" value={form.startDate} onChange={(e) => setForm({ ...form, startDate: e.target.value })} /></label>
        <label>End date <input type="date" value={form.endDate} onChange={(e) => setForm({ ...form, endDate: e.target.value })} /></label>
      </div>
      <button type="submit" className="primary" style={{ marginTop: 16 }} disabled={saving || !classId}>{saving ? 'Creating…' : 'Create exam'}</button>
    </form>
  );
}

function ProgressReportsTab({ exam, students, onError }: { exam: ExamSummary; students: any[]; onError: (m: string) => void }) {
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

  useEffect(() => {
    if (!studentId && students.length > 0) setStudentId(students[0].studentId);
  }, [students, studentId]);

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

  async function save(goNext: boolean) {
    setSaving(true);
    try {
      const payload = {
        overallRemarks: remarks || undefined,
        ratings: areas.filter((a) => ratings[a]).map((a) => ({ skillArea: a, rating: ratings[a] }))
      };
      const saved = await saveProgressReport(exam.examId, studentId, payload);
      setReports((r) => ({ ...r, [studentId]: saved }));
      setMessage('Saved.');
      if (goNext) {
        const i = students.findIndex((s) => s.studentId === studentId);
        if (i >= 0 && i < students.length - 1) setStudentId(students[i + 1].studentId);
      }
    } catch (e: any) {
      onError(e.message || 'Could not save report');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="exam-progress">
      <p className="hint" style={{ marginBottom: 12 }}>{doneCount} of {students.length} reports written</p>
      <div className="exam-progress-layout">
        <ul className="exam-student-list">
          {students.map((s) => (
            <li key={s.studentId}>
              <button type="button" className={`exam-student ${s.studentId === studentId ? 'selected' : ''}`} onClick={() => setStudentId(s.studentId)}>
                <span>{studentName(s)}</span>
                <span className={`status-pill ${reports[s.studentId] ? 'paid' : 'inactive'}`}>{reports[s.studentId] ? 'Done' : 'To do'}</span>
              </button>
            </li>
          ))}
        </ul>
        <div className="exam-progress-form">
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Skill area</th><th>Rating</th></tr></thead>
              <tbody>
                {areas.map((area) => (
                  <tr key={area}>
                    <td>{area}</td>
                    <td>
                      <select value={ratings[area] ?? ''} onChange={(e) => setRatings({ ...ratings, [area]: e.target.value })}>
                        <option value="">Not rated</option>
                        {template.ratingScale.map((r) => <option key={r} value={r}>{r}</option>)}
                      </select>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <label style={{ marginTop: 16 }}>Teacher's remarks
            <textarea rows={4} value={remarks} placeholder="Strengths, interests and what to work on next" onChange={(e) => setRemarks(e.target.value)} />
          </label>
          <div className="actions" style={{ marginTop: 16 }}>
            <button className="primary" disabled={saving || !studentId} onClick={() => save(true)}>{saving ? 'Saving…' : 'Save and next'}</button>
            <button className="secondary" disabled={saving || !studentId} onClick={() => save(false)}>Save</button>
            {message && <span className="hint">{message}</span>}
          </div>
        </div>
      </div>
    </div>
  );
}

function MarksTab({ exam, classId, students, onError }: { exam: ExamSummary; classId: string; students: any[]; onError: (m: string) => void }) {
  const [papers, setPapers] = useState<ExamPaper[]>([]);
  const [subjects, setSubjects] = useState<any[]>([]);
  const [paperId, setPaperId] = useState('');
  const [marks, setMarks] = useState<Record<string, { marks: string; absent: boolean; remarks: string }>>({});
  const [showPaperForm, setShowPaperForm] = useState(false);
  const [paperForm, setPaperForm] = useState({ subjectId: '', examDate: '', startTime: '09:30', endTime: '10:30', maxMarks: '25' });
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
        setMarks(Object.fromEntries(students.map((s) => {
          const m = byStudent[s.studentId];
          return [s.studentId, { marks: m?.marksObtained != null ? String(m.marksObtained) : '', absent: m?.absent ?? false, remarks: m?.remarks ?? '' }];
        })));
      })
      .catch((e) => onError(e.message));
  }, [paperId, students]);

  const subjectName = (id: string) => subjects.find((s) => s.id === id)?.name ?? 'Subject';
  const paper = papers.find((p) => p.scheduleId === paperId);

  async function addPaper(e: React.FormEvent) {
    e.preventDefault();
    try {
      const created = await createExamPaper({
        examId: exam.examId, subjectId: paperForm.subjectId, examDate: paperForm.examDate,
        startTime: paperForm.startTime, endTime: paperForm.endTime, maxMarks: Number(paperForm.maxMarks)
      });
      setPapers((p) => [...p, created]);
      setPaperId(created.scheduleId);
      setShowPaperForm(false);
    } catch (err: any) {
      onError(err.message || 'Could not add paper');
    }
  }

  async function save() {
    if (!paper) return;
    const entries = students
      .map((s) => ({ s, m: marks[s.studentId] }))
      .filter(({ m }) => m && (m.absent || m.marks !== ''))
      .map(({ s, m }) => ({ studentId: s.studentId, absent: m.absent, marksObtained: m.absent ? null : Number(m.marks), remarks: m.remarks || null }));
    const over = entries.find((e) => e.marksObtained != null && (e.marksObtained < 0 || e.marksObtained > paper.maxMarks));
    if (over) { onError(`Marks must be between 0 and ${paper.maxMarks}.`); return; }
    setSaving(true);
    try {
      await saveMarks(paper.scheduleId, entries);
      setMessage(`Saved marks for ${entries.length} students.`);
    } catch (e: any) {
      onError(e.message || 'Could not save marks');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div>
      <div className="form-grid" style={{ marginBottom: 16 }}>
        <label>Paper
          <select value={paperId} onChange={(e) => setPaperId(e.target.value)}>
            {papers.length === 0 && <option value="">No papers yet</option>}
            {papers.map((p) => <option key={p.scheduleId} value={p.scheduleId}>{subjectName(p.subjectId)} · {p.examDate} · out of {p.maxMarks}</option>)}
          </select>
        </label>
        <div style={{ alignSelf: 'end' }}>
          <button type="button" className="secondary" onClick={() => setShowPaperForm((v) => !v)}>{showPaperForm ? 'Cancel' : 'Add paper'}</button>
        </div>
      </div>

      {showPaperForm && (
        <form onSubmit={addPaper} className="card-form-wrap" style={{ marginBottom: 16 }}>
          <div className="form-grid">
            <label>Subject
              <select value={paperForm.subjectId} onChange={(e) => setPaperForm({ ...paperForm, subjectId: e.target.value })} required>
                <option value="">Select subject</option>
                {subjects.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </label>
            <label>Date <input type="date" value={paperForm.examDate} onChange={(e) => setPaperForm({ ...paperForm, examDate: e.target.value })} required /></label>
            <label>Start <input type="time" value={paperForm.startTime} onChange={(e) => setPaperForm({ ...paperForm, startTime: e.target.value })} required /></label>
            <label>End <input type="time" value={paperForm.endTime} onChange={(e) => setPaperForm({ ...paperForm, endTime: e.target.value })} required /></label>
            <label>Max marks <input type="number" min="1" value={paperForm.maxMarks} onChange={(e) => setPaperForm({ ...paperForm, maxMarks: e.target.value })} required /></label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 16 }}>Add paper</button>
        </form>
      )}

      {paper && (
        <>
          <div className="table-wrap">
            <table className="module-table">
              <thead><tr><th>Student</th><th>Marks (/{paper.maxMarks})</th><th>Absent</th><th>Remark</th></tr></thead>
              <tbody>
                {students.map((s) => {
                  const m = marks[s.studentId] ?? { marks: '', absent: false, remarks: '' };
                  const set = (patch: Partial<typeof m>) => setMarks((all) => ({ ...all, [s.studentId]: { ...m, ...patch } }));
                  return (
                    <tr key={s.studentId}>
                      <td>{studentName(s)}</td>
                      <td><input type="number" min="0" max={paper.maxMarks} step="0.5" value={m.marks} disabled={m.absent} onChange={(e) => set({ marks: e.target.value })} style={{ maxWidth: 110 }} /></td>
                      <td><input type="checkbox" checked={m.absent} onChange={(e) => set({ absent: e.target.checked })} style={{ width: 'auto' }} /></td>
                      <td><input value={m.remarks} placeholder="Optional" onChange={(e) => set({ remarks: e.target.value })} /></td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <div className="actions" style={{ marginTop: 16 }}>
            <button className="primary" onClick={save} disabled={saving}>{saving ? 'Saving…' : 'Save marks'}</button>
            {message && <span className="hint">{message}</span>}
          </div>
        </>
      )}
    </div>
  );
}

function ResultsTab({ exam, classId, className, schoolName, students, onError }: {
  exam: ExamSummary; classId: string; className: string; schoolName?: string; students: any[]; onError: (m: string) => void;
}) {
  const [results, setResults] = useState<StudentResult[]>([]);
  const [reports, setReports] = useState<Record<string, ProgressReport>>({});

  useEffect(() => {
    fetchExamResults(exam.examId, classId).then(setResults).catch((e) => onError(e.message));
    fetchProgressReports(exam.examId)
      .then((list) => setReports(Object.fromEntries(list.map((r) => [r.studentId, r]))))
      .catch((e) => onError(e.message));
  }, [exam.examId, classId]);

  const resultByStudent = Object.fromEntries(results.map((r) => [r.studentId, r]));

  function printReportCard(student: any) {
    const doc = new jsPDF();
    const result = resultByStudent[student.studentId];
    const report = reports[student.studentId];
    let y = 20;
    const accent = printAccentRgb();
    doc.setFontSize(16);
    doc.setTextColor(...accent);
    doc.text(schoolName || 'Progress report', 105, y, { align: 'center' });
    doc.setTextColor(0, 0, 0);
    doc.setDrawColor(...accent);
    doc.setLineWidth(0.8);
    doc.line(20, y + 3, 190, y + 3);
    doc.setLineWidth(0.2);
    doc.setDrawColor(0, 0, 0);
    y += 10;
    doc.setFontSize(12);
    doc.text(`${exam.name} · ${className}`, 105, y, { align: 'center' });
    y += 14;
    doc.setFontSize(11);
    doc.text(`Student: ${studentName(student)}`, 20, y);
    if (student.admissionNumber) doc.text(`Admission no: ${student.admissionNumber}`, 120, y);
    y += 12;

    if (result && result.totalMaxMarks) {
      doc.setFontSize(12);
      doc.text('Marks', 20, y); y += 7;
      doc.setFontSize(11);
      doc.text(`Total: ${result.totalMarksObtained ?? 0} / ${result.totalMaxMarks}   Percentage: ${result.percentage ?? 0}%   Grade: ${result.grade ?? '-'}`, 20, y);
      y += 12;
    }

    if (report && report.ratings.length > 0) {
      doc.setFontSize(12);
      doc.text('Skill areas', 20, y); y += 7;
      doc.setFontSize(11);
      report.ratings.forEach((r) => {
        doc.text(r.skillArea, 24, y);
        doc.text(r.rating, 130, y);
        y += 7;
      });
      y += 5;
    }

    if (report?.overallRemarks) {
      doc.setFontSize(12);
      doc.text("Teacher's remarks", 20, y); y += 7;
      doc.setFontSize(11);
      const lines = doc.splitTextToSize(report.overallRemarks, 170);
      doc.text(lines, 20, y);
      y += lines.length * 6 + 6;
    }

    y = Math.max(y + 20, 250);
    doc.text('Class teacher', 30, y);
    doc.text('Principal', 120, y);
    doc.text('Parent', 175, y, { align: 'right' });
    doc.save(`${studentName(student).replace(/\s+/g, '_')}_${exam.name.replace(/\s+/g, '_')}.pdf`);
  }

  return (
    <div className="table-wrap">
      <table className="module-table">
        <thead><tr><th>Student</th><th>Marks</th><th>%</th><th>Grade</th><th>Progress report</th><th></th></tr></thead>
        <tbody>
          {students.map((s) => {
            const r = resultByStudent[s.studentId];
            return (
              <tr key={s.studentId}>
                <td>{studentName(s)}</td>
                <td>{r && r.totalMaxMarks ? `${r.totalMarksObtained ?? 0} / ${r.totalMaxMarks}` : '-'}</td>
                <td>{r?.percentage ?? '-'}</td>
                <td>{r?.grade ?? '-'}</td>
                <td><span className={`status-pill ${reports[s.studentId] ? 'paid' : 'inactive'}`}>{reports[s.studentId] ? 'Written' : 'Missing'}</span></td>
                <td><button className="secondary" onClick={() => printReportCard(s)}>Report card PDF</button></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
