import { useEffect, useState } from 'react';
import { CheckCircle2, AlertTriangle } from 'lucide-react';
import {
  applyBulkStudents, fetchAcademicYears, fetchClasses, fetchSections, previewBulkStudents,
  type BulkAction, type BulkPreview, type BulkRequest
} from '../../api';
import Dialog from '../ui/Dialog';

const nameOf = (s: any) => `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();
const today = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); };

const TITLES: Record<BulkAction, string> = {
  PROMOTE: 'Move up to the next class',
  MOVE: 'Move to another class',
  MARK_LEFT: 'Mark as left the school'
};

/**
 * Promote, move or mark-left many children. Step 1 chooses; step 2 shows exactly what will
 * happen to each child (and who will be skipped, and why); step 3 applies it.
 */
export default function BulkStudentsDialog({ schoolId, action, students, onClose, onDone }: {
  schoolId: string; action: BulkAction; students: any[]; onClose: () => void; onDone: (message: string) => void;
}) {
  const [years, setYears] = useState<any[]>([]);
  const [classes, setClasses] = useState<any[]>([]);
  const [sections, setSections] = useState<any[]>([]);
  const [targetYearId, setTargetYearId] = useState('');
  const [classId, setClassId] = useState('');
  const [sectionId, setSectionId] = useState('');
  const [leftStatus, setLeftStatus] = useState<'TRANSFERRED' | 'DROPPED_OUT' | 'GRADUATED'>('TRANSFERRED');
  const [leftDate, setLeftDate] = useState(today());
  const [preview, setPreview] = useState<BulkPreview | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (action === 'PROMOTE') {
      fetchAcademicYears(schoolId).then((list) => {
        const sorted = [...list].sort((a, b) => (a.startDate ?? '').localeCompare(b.startDate ?? ''));
        setYears(sorted);
        const active = sorted.find((y) => y.isActive);
        const next = sorted.find((y) => active && (y.startDate ?? '') > (active.startDate ?? ''));
        setTargetYearId(next?.yearId ?? '');
      }).catch(() => setError('Could not load sessions.'));
    }
    if (action === 'MOVE') fetchClasses(schoolId).then(setClasses).catch(() => setError('Could not load classes.'));
  }, [schoolId, action]);

  useEffect(() => {
    setSectionId('');
    setSections([]);
    if (classId) fetchSections(classId).then((list) => { setSections(list); if (list.length === 1) setSectionId(list[0].id); }).catch(() => {});
  }, [classId]);

  // Any change to the choices makes the preview stale.
  useEffect(() => { setPreview(null); }, [targetYearId, classId, sectionId, leftStatus, leftDate]);

  const body = (): BulkRequest => ({
    schoolId, action, studentIds: students.map((s) => s.studentId),
    ...(action === 'PROMOTE' ? { targetYearId } : {}),
    ...(action === 'MOVE' ? { classId, sectionId: sectionId || undefined } : {}),
    ...(action === 'MARK_LEFT' ? { leftStatus, leftDate } : {})
  });

  const canPreview = action === 'PROMOTE' ? !!targetYearId : action === 'MOVE' ? !!classId : !!leftDate;

  async function runPreview() {
    setBusy(true); setError(null);
    try { setPreview(await previewBulkStudents(body())); } catch (e: any) { setError(e.message || 'Could not check the change.'); }
    finally { setBusy(false); }
  }

  async function apply() {
    setBusy(true); setError(null);
    try {
      const done = await applyBulkStudents(body());
      const verb = action === 'PROMOTE' ? 'Moved up' : action === 'MOVE' ? 'Moved' : 'Marked as left:';
      onDone(`${verb} ${done.ready} ${done.ready === 1 ? 'child' : 'children'}${done.blocked ? ` · ${done.blocked} skipped` : ''}.`);
    } catch (e: any) {
      setError(e.message || 'Could not apply the change.');
    } finally { setBusy(false); }
  }

  const footer = preview ? <>
    <button type="button" className="secondary" onClick={() => setPreview(null)} disabled={busy}>Back</button>
    <button type="button" className="primary" onClick={apply} disabled={busy || preview.ready === 0}>
      {busy ? 'Saving…' : `Apply to ${preview.ready} ${preview.ready === 1 ? 'child' : 'children'}`}
    </button>
  </> : <>
    <button type="button" className="secondary" onClick={onClose} disabled={busy}>Cancel</button>
    <button type="button" className="primary" onClick={runPreview} disabled={busy || !canPreview}>{busy ? 'Checking…' : 'Preview'}</button>
  </>;

  return (
    <Dialog title={TITLES[action]} subtitle={`${students.length} ${students.length === 1 ? 'child' : 'children'} selected`}
      size={preview ? 'lg' : 'sm'} onClose={busy ? () => {} : onClose} footer={footer}>
      {!preview && <>
        <p className="muted" style={{ margin: 0 }}>{students.slice(0, 5).map(nameOf).join(', ')}{students.length > 5 ? ` and ${students.length - 5} more` : ''}</p>
        {action === 'PROMOTE' && <>
          <label className="field">Into session
            <select value={targetYearId} onChange={(e) => setTargetYearId(e.target.value)}>
              <option value="">Choose a session</option>
              {years.filter((y) => !y.isActive).map((y) => <option key={y.yearId} value={y.yearId}>{y.name}</option>)}
            </select>
          </label>
          {years.length > 0 && years.filter((y) => !y.isActive).length === 0 && (
            <p className="notice" style={{ margin: 0 }}>There is no next session yet. Create it in Academic Session (with its classes), then come back.</p>
          )}
          <p className="muted" style={{ margin: 0, fontSize: '0.85rem' }}>Each child moves one class up: Playgroup → Nursery → LKG → UKG. Children finishing the top class are marked Graduated. Sections keep their letter where the new class has it.</p>
        </>}
        {action === 'MOVE' && <>
          <label className="field">Class
            <select value={classId} onChange={(e) => setClassId(e.target.value)}>
              <option value="">Choose a class</option>
              {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
            </select>
          </label>
          {classId && (
            <label className="field">Section
              <select value={sectionId} onChange={(e) => setSectionId(e.target.value)}>
                <option value="">{sections.length ? 'Keep the same letter where possible' : 'No sections in this class'}</option>
                {sections.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </label>
          )}
        </>}
        {action === 'MARK_LEFT' && <>
          <label className="field">Reason
            <select value={leftStatus} onChange={(e) => setLeftStatus(e.target.value as typeof leftStatus)}>
              <option value="TRANSFERRED">Transferred to another school</option>
              <option value="DROPPED_OUT">Dropped out</option>
              <option value="GRADUATED">Graduated</option>
            </select>
          </label>
          <label className="field">Leaving date
            <input type="date" value={leftDate} onChange={(e) => setLeftDate(e.target.value)} />
          </label>
          <p className="muted" style={{ margin: 0, fontSize: '0.85rem' }}>Their records, fees and attendance history are kept. They move to “Left the school” in the directory.</p>
        </>}
      </>}

      {preview && <>
        <p style={{ margin: 0 }}>
          <strong>{preview.ready}</strong> will change{preview.blocked > 0 && <>, <strong>{preview.blocked}</strong> will be skipped</>}.
          {preview.targetYearName && <> Session: <strong>{preview.targetYearName}</strong>.</>}
        </p>
        <div className="table-wrap" style={{ maxHeight: 360, overflow: 'auto' }}>
          <table className="module-table">
            <thead><tr><th>Child</th><th>Now</th><th>After</th><th></th></tr></thead>
            <tbody>
              {preview.rows.map((r) => (
                <tr key={r.studentId} className={r.ok ? undefined : 'row-muted'}>
                  <td><strong>{r.name}</strong>{r.admissionNumber && <div className="muted" style={{ fontSize: '0.78rem' }}>{r.admissionNumber}</div>}</td>
                  <td>{r.from ?? '—'}</td>
                  <td>{r.ok ? r.to : <span className="muted">No change</span>}</td>
                  <td>{r.ok ? <CheckCircle2 size={16} className="ok-icon" aria-label="Will change" />
                    : <span className="bulk-problem"><AlertTriangle size={15} aria-hidden /> {r.problem}</span>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </>}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
