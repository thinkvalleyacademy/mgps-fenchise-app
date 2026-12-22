import { useEffect, useMemo, useState } from 'react';
import { admitStudent, fetchAcademicYears, fetchFeeStructures, fetchSections, fetchStudent, updateStudent, type StudentDetails } from '../../api';
import Dialog from '../ui/Dialog';
import { SkeletonRows } from '../ui/States';
import { ageInMonths, ageLabel, ageProblem } from './classLadder';

const RELATIONS = ['Mother', 'Father', 'Grandmother', 'Grandfather', 'Aunt', 'Uncle', 'Guardian'];
const BLOOD = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const IMMUNISATION = [['UP_TO_DATE', 'Up to date'], ['PARTIAL', 'Partly done'], ['NOT_KNOWN', 'Not known']];
const TRANSPORT = [['PARENT', 'Parent drops and collects'], ['SCHOOL_VAN', 'School van'], ['WALK', 'Walks'], ['OTHER', 'Other']];

type Form = {
  firstName: string; lastName: string; dateOfBirth: string; gender: string;
  classId: string; sectionId: string;
  parentName: string; parentPhone: string; email: string; address: string; medicalInfo: string;
} & Required<{ [K in keyof StudentDetails]: string }>;

const EMPTY: Form = {
  firstName: '', lastName: '', dateOfBirth: '', gender: '', classId: '', sectionId: '',
  parentName: '', parentPhone: '', email: '', address: '', medicalInfo: '',
  parentRelation: 'Mother', guardian2Name: '', guardian2Phone: '', guardian2Relation: 'Father',
  emergencyName: '', emergencyPhone: '', emergencyRelation: '', pickupPeople: '',
  bloodGroup: '', allergies: '', immunisationStatus: '', immunisationNotes: '',
  previousSchool: '', transportMode: '', transportRoute: ''
};
const DETAIL_KEYS: (keyof StudentDetails)[] = ['parentRelation', 'guardian2Name', 'guardian2Phone', 'guardian2Relation', 'emergencyName',
  'emergencyPhone', 'emergencyRelation', 'pickupPeople', 'bloodGroup', 'allergies', 'immunisationStatus', 'immunisationNotes',
  'previousSchool', 'transportMode', 'transportRoute'];

const digits = (v: string) => v.replace(/\D/g, '').replace(/^91(?=\d{10}$)/, '').replace(/^0(?=\d{10}$)/, '');
const phoneOk = (v: string) => !v || v.includes('•') || digits(v).length === 10;

/**
 * Admission and edit form for the full child record, in a drawer: the child, class and fees,
 * guardians, safety (emergency contact, who may collect), health, and background.
 */
export default function StudentForm({ schoolId, classes, studentId, onClose, onSaved, initial, enquiryId, title }: {
  schoolId: string; classes: any[]; studentId?: string; onClose: () => void; onSaved: (message: string) => void;
  /** Admission from an enquiry (#56): what the family already told us, so nobody types it again. */
  initial?: Partial<Record<keyof Form, string>>; enquiryId?: string; title?: string;
}) {
  const editing = !!studentId;
  const [form, setForm] = useState<Form>(() => ({ ...EMPTY, ...(initial ?? {}) }));
  const [loaded, setLoaded] = useState(!editing);
  const [sessionStart, setSessionStart] = useState<string | undefined>();
  const [activeYearId, setActiveYearId] = useState<string | undefined>();
  const [sections, setSections] = useState<any[]>([]);
  const [fees, setFees] = useState<any[]>([]);
  const [feeIds, setFeeIds] = useState<string[]>([]);
  const [ageOverride, setAgeOverride] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));

  useEffect(() => {
    fetchAcademicYears(schoolId).then((years) => {
      const active = years.find((y: any) => y.isActive);
      setSessionStart(active?.startDate);
      setActiveYearId(active?.yearId);
    }).catch(() => {});
    if (studentId) {
      fetchStudent(studentId).then((s) => {
        const d: StudentDetails = s.details ?? {};
        const next: Form = { ...EMPTY };
        (Object.keys(EMPTY) as (keyof Form)[]).forEach((k) => {
          const v = (DETAIL_KEYS as string[]).includes(k) ? (d as any)[k] : s[k];
          if (v != null && v !== '') (next as any)[k] = String(v);
        });
        setForm(next);
        setLoaded(true);
      }).catch((e) => setError(e.message || 'Could not load the child.'));
    }
  }, [schoolId, studentId]);

  // Sections and fee plans follow the chosen class (admission only).
  useEffect(() => {
    if (editing || !form.classId) { setSections([]); setFees([]); return; }
    fetchSections(form.classId).then((list) => {
      setSections(list);
      if (list.length === 1) set({ sectionId: list[0].id });
    }).catch(() => setSections([]));
    if (activeYearId) {
      fetchFeeStructures(schoolId, activeYearId).then((all) => {
        const forClass = all.filter((x: any) => (x.classId == null || x.classId === form.classId) && x.active !== false);
        setFees(forClass);
        setFeeIds(forClass.filter((x: any) => x.isDefault).map((x: any) => x.id));
      }).catch(() => setFees([]));
    }
  }, [form.classId, editing, schoolId, activeYearId]);

  const cls = classes.find((c) => c.classId === form.classId);
  const agePrb = !editing ? ageProblem(cls, form.dateOfBirth, sessionStart) : null;
  useEffect(() => { setAgeOverride(false); }, [agePrb]);

  const problems = useMemo(() => {
    const p: string[] = [];
    if (!form.firstName.trim()) p.push('Enter the child’s first name.');
    if (!editing && !form.classId) p.push('Choose the class.');
    if (!editing && sections.length > 1 && !form.sectionId) p.push('Choose the section.');
    if (!form.parentPhone.trim()) p.push('Enter a parent phone number.');
    if (!phoneOk(form.parentPhone)) p.push('The parent phone should have 10 digits.');
    if (!phoneOk(form.guardian2Phone)) p.push('The second guardian’s phone should have 10 digits.');
    if (!phoneOk(form.emergencyPhone)) p.push('The emergency phone should have 10 digits.');
    if (form.dateOfBirth && form.dateOfBirth > new Date().toISOString().slice(0, 10)) p.push('The date of birth is in the future.');
    if (agePrb && !ageOverride) p.push('Check the age, or tick “admit anyway”.');
    return p;
  }, [form, editing, sections, agePrb, ageOverride]);

  async function save() {
    if (problems.length) { setError(problems[0]); return; }
    setSaving(true); setError(null);
    const details = Object.fromEntries(DETAIL_KEYS.map((k) => [k, (form as any)[k] ?? ''])) as StudentDetails;
    const core = {
      firstName: form.firstName.trim(), lastName: form.lastName.trim(), dateOfBirth: form.dateOfBirth || undefined,
      gender: form.gender || undefined, parentName: form.parentName, parentPhone: form.parentPhone,
      email: form.email, address: form.address, medicalInfo: form.medicalInfo, details
    };
    try {
      if (editing) {
        await updateStudent(studentId!, core);
        onSaved(`Saved ${form.firstName}’s record.`);
      } else {
        const s = await admitStudent({ ...core, schoolId, classId: form.classId, sectionId: form.sectionId || undefined, feeStructureIds: feeIds, ageOverride, enquiryId });
        onSaved(`Admitted ${form.firstName} as ${s.admissionNumber}.`);
      }
    } catch (e: any) {
      setError(e.message || 'Could not save.');
    } finally { setSaving(false); }
  }

  const months = form.dateOfBirth && sessionStart ? ageInMonths(form.dateOfBirth, sessionStart) : null;
  const text = (k: keyof Form, label: string, props: React.InputHTMLAttributes<HTMLInputElement> = {}) => (
    <label>{label}<input value={form[k]} onChange={(e) => set({ [k]: e.target.value } as Partial<Form>)} {...props} /></label>
  );
  const select = (k: keyof Form, label: string, options: (string | string[])[], blank = 'Not set') => (
    <label>{label}
      <select value={form[k]} onChange={(e) => set({ [k]: e.target.value } as Partial<Form>)}>
        <option value="">{blank}</option>
        {options.map((o) => Array.isArray(o) ? <option key={o[0]} value={o[0]}>{o[1]}</option> : <option key={o} value={o}>{o}</option>)}
      </select>
    </label>
  );

  return (
    <Dialog variant="drawer" size="lg" title={editing ? `Edit ${form.firstName || 'child'}` : title ?? 'New admission'}
      subtitle={editing ? 'Changes are saved to the child’s record.' : 'Fields marked * are needed. The admission number is given automatically.'}
      onClose={saving ? () => {} : onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose} disabled={saving}>Cancel</button>
        <button type="button" className="primary" onClick={save} disabled={saving || !loaded}>{saving ? 'Saving…' : editing ? 'Save changes' : 'Save admission'}</button>
      </>}>
      {!loaded ? <SkeletonRows rows={8} label="Loading the child’s record" /> : <div className="student-form">
        <fieldset>
          <legend>Child</legend>
          <div className="form-grid">
            {text('firstName', 'First name *', { required: true, autoFocus: !editing })}
            {text('lastName', 'Last name')}
            <label>Date of birth
              <input type="date" value={form.dateOfBirth} max={new Date().toISOString().slice(0, 10)} onChange={(e) => set({ dateOfBirth: e.target.value })} />
              {months != null && months >= 0 && <span className="hint">{ageLabel(months)} on the session’s first day</span>}
            </label>
            {select('gender', 'Gender', [['FEMALE', 'Girl'], ['MALE', 'Boy'], ['OTHER', 'Other']])}
            {select('bloodGroup', 'Blood group', BLOOD, 'Not known')}
          </div>
        </fieldset>

        {!editing && (
          <fieldset>
            <legend>Class and fees</legend>
            <div className="form-grid">
              <label>Class *
                <select value={form.classId} onChange={(e) => set({ classId: e.target.value, sectionId: '' })}>
                  <option value="">Choose a class</option>
                  {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
                </select>
              </label>
              <label>Section{sections.length > 1 ? ' *' : ''}
                <select value={form.sectionId} onChange={(e) => set({ sectionId: e.target.value })} disabled={!form.classId}>
                  <option value="">{form.classId ? (sections.length ? 'Choose a section' : 'No sections') : 'Choose the class first'}</option>
                  {sections.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
                </select>
              </label>
            </div>
            {agePrb && (
              <div className="notice age-warning" role="alert">
                <span>{agePrb}</span>
                <label className="check"><input type="checkbox" checked={ageOverride} onChange={(e) => setAgeOverride(e.target.checked)} /> Admit anyway (noted in the audit log)</label>
              </div>
            )}
            {form.classId && (fees.length > 0 ? (
              <div className="fee-picks">
                <span className="hint">Fee plans (defaults are ticked)</span>
                {fees.map((f) => (
                  <label key={f.id} className="check">
                    <input type="checkbox" checked={feeIds.includes(f.id)} onChange={() => setFeeIds((ids) => ids.includes(f.id) ? ids.filter((x) => x !== f.id) : [...ids, f.id])} />
                    {f.feeCategoryName} · ₹{Number(f.amount).toLocaleString('en-IN')}
                  </label>
                ))}
              </div>
            ) : <p className="hint" style={{ margin: 0 }}>No fee plans for this class yet. Add them in Fees → Plans; you can assign later from the child’s fees.</p>)}
          </fieldset>
        )}

        <fieldset>
          <legend>Parents and guardians</legend>
          <div className="form-grid">
            {text('parentName', 'Main contact name')}
            {select('parentRelation', 'Relation', RELATIONS)}
            {text('parentPhone', 'Main contact phone *', { inputMode: 'tel', placeholder: '10-digit mobile' })}
            {text('email', 'Email', { type: 'email' })}
            {text('guardian2Name', 'Second guardian name')}
            {select('guardian2Relation', 'Relation', RELATIONS)}
            {text('guardian2Phone', 'Second guardian phone', { inputMode: 'tel' })}
            <label className="full">Address<textarea rows={2} value={form.address} onChange={(e) => set({ address: e.target.value })} /></label>
          </div>
        </fieldset>

        <fieldset>
          <legend>Safety</legend>
          <div className="form-grid">
            {text('emergencyName', 'Emergency contact (not a parent)')}
            {text('emergencyRelation', 'Relation', { placeholder: 'e.g. Aunt, Neighbour' })}
            {text('emergencyPhone', 'Emergency phone', { inputMode: 'tel' })}
            <label className="full">Who else may collect the child
              <textarea rows={2} value={form.pickupPeople} onChange={(e) => set({ pickupPeople: e.target.value })}
                placeholder="One per line: name, relation, phone" />
              <span className="hint">Staff hand the child only to parents and the people listed here.</span>
            </label>
          </div>
        </fieldset>

        <fieldset>
          <legend>Health</legend>
          <div className="form-grid">
            {text('allergies', 'Allergies', { placeholder: 'e.g. Peanuts; none' })}
            {select('immunisationStatus', 'Vaccinations', IMMUNISATION)}
            {text('immunisationNotes', 'Vaccination notes')}
            <label className="full">Other medical notes<textarea rows={2} value={form.medicalInfo} onChange={(e) => set({ medicalInfo: e.target.value })} /></label>
          </div>
        </fieldset>

        <fieldset>
          <legend>Background and transport</legend>
          <div className="form-grid">
            {text('previousSchool', 'Previous school or day care')}
            {select('transportMode', 'Comes to school by', TRANSPORT)}
            {form.transportMode === 'SCHOOL_VAN' && text('transportRoute', 'Van route / stop')}
          </div>
        </fieldset>
        <p className="hint" style={{ margin: 0 }}>Photo, birth certificate and other documents are added from the child’s profile → Documents after admission.</p>
      </div>}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
