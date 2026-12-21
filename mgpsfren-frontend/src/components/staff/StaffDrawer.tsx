import { useEffect, useRef, useState } from 'react';
import { FileText, Trash2, Upload } from 'lucide-react';
import {
  deleteStaffDocument, fetchClasses, fetchStaffDocuments, fetchUsers, fetchStaffRecord, fetchSubjects, onboardStaff, openStaffDocument,
  saveStaffRecord, updateStaff, uploadStaffDocument, type StaffDocumentView, type StaffRecord
} from '../../api';
import { ROLE_HELP } from '../../roles';
import Dialog from '../ui/Dialog';
import { SkeletonRows } from '../ui/States';

const DESIGNATIONS = [['TEACHER', 'Teacher'], ['PRINCIPAL', 'Principal'], ['ACCOUNTANT', 'Accountant'], ['STAFF', 'Support staff']];
const ID_TYPES = [['AADHAAR', 'Aadhaar'], ['PAN', 'PAN'], ['VOTER_ID', 'Voter ID'], ['PASSPORT', 'Passport'], ['DRIVING_LICENCE', 'Driving licence']];
const DOC_TYPES = ['ID proof', 'Address proof', 'Qualification certificate', 'Experience letter', 'Photo', 'Police verification', 'Other'];
const BLOOD = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const today = () => new Date().toISOString().slice(0, 10);

type Tab = 'details' | 'teaching' | 'documents';
type Core = {
  firstName: string; lastName: string; email: string; phone: string; designation: string; joiningDate: string;
  dateOfBirth: string; address: string; qualification: string; experienceYears: string; payrollEmployeeId: string;
};
type Extra = { gender: string; bloodGroup: string; emergencyName: string; emergencyPhone: string; emergencyRelation: string; idType: string; idNumber: string };
const EMPTY_CORE: Core = { firstName: '', lastName: '', email: '', phone: '', designation: 'TEACHER', joiningDate: today(), dateOfBirth: '', address: '', qualification: '', experienceYears: '', payrollEmployeeId: '' };
const EMPTY_EXTRA: Extra = { gender: '', bloodGroup: '', emergencyName: '', emergencyPhone: '', emergencyRelation: '', idType: '', idNumber: '' };

const tenDigits = (v: string) => !v || v.includes('•') || v.replace(/\D/g, '').replace(/^91(?=\d{10}$)/, '').length === 10;

/**
 * One drawer for a staff member: their details (with emergency contact and ID), the classes
 * and subjects they teach, and their documents. New staff start on details; the other tabs
 * open once they are saved.
 */
export default function StaffDrawer({ schoolId, member, onClose, onSaved }: {
  schoolId: string; member?: any; onClose: () => void; onSaved: (message: string, staffId: string) => void;
}) {
  const [staffId, setStaffId] = useState<string | undefined>(member?.staffId);
  const [tab, setTab] = useState<Tab>('details');
  const [core, setCore] = useState<Core>(() => member ? {
    firstName: member.firstName ?? '', lastName: member.lastName ?? '', email: member.email ?? '', phone: member.phone ?? '',
    designation: member.designation ?? 'TEACHER', joiningDate: member.joiningDate ?? today(), dateOfBirth: member.dateOfBirth ?? '',
    address: member.address ?? '', qualification: member.qualification ?? '', experienceYears: member.experienceYears != null ? String(member.experienceYears) : '',
    payrollEmployeeId: member.payrollEmployeeId ?? ''
  } : EMPTY_CORE);
  const [extra, setExtra] = useState<Extra>(EMPTY_EXTRA);
  const [record, setRecord] = useState<StaffRecord | null>(null);
  const [loaded, setLoaded] = useState(!member);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    if (!staffId) return;
    fetchStaffRecord(staffId).then((r) => {
      setRecord(r);
      const d = r.details ?? {};
      setExtra({
        gender: d.gender ?? '', bloodGroup: d.bloodGroup ?? '', emergencyName: d.emergencyName ?? '', emergencyPhone: d.emergencyPhone ?? '',
        emergencyRelation: d.emergencyRelation ?? '', idType: d.idType ?? '', idNumber: d.idNumber ?? ''
      });
      setLoaded(true);
    }).catch((e) => { setError(e.message || 'Could not load the record.'); setLoaded(true); });
  }, [staffId]);

  function problems(): string | null {
    if (!core.firstName.trim()) return 'Enter the first name.';
    if (!core.email.trim()) return 'Enter an email. It links the staff record to their login.';
    if (!tenDigits(core.phone)) return 'The phone should have 10 digits.';
    if (!tenDigits(extra.emergencyPhone)) return 'The emergency phone should have 10 digits.';
    if (extra.idType === 'AADHAAR' && extra.idNumber && !extra.idNumber.includes('•') && !/^\d{12}$/.test(extra.idNumber.replace(/\s/g, ''))) return 'An Aadhaar number has 12 digits.';
    if (extra.idType === 'PAN' && extra.idNumber && !extra.idNumber.includes('•') && !/^[A-Z]{5}\d{4}[A-Z]$/i.test(extra.idNumber.replace(/\s/g, ''))) return 'A PAN looks like ABCDE1234F.';
    if (core.experienceYears && !/^\d{1,2}$/.test(core.experienceYears)) return 'Experience is a number of years.';
    return null;
  }

  async function saveDetails() {
    const p = problems();
    if (p) { setError(p); return; }
    setSaving(true); setError(null); setMessage(null);
    const body = {
      ...core, firstName: core.firstName.trim(), lastName: core.lastName.trim(), email: core.email.trim(),
      experienceYears: core.experienceYears ? Number(core.experienceYears) : undefined, dateOfBirth: core.dateOfBirth || undefined
    };
    try {
      let id = staffId;
      if (id) await updateStaff(id, body);
      else { const created = await onboardStaff({ ...body, schoolId }); id = created.staffId; setStaffId(id); }
      const r = await saveStaffRecord(id!, { details: extra });
      setRecord(r);
      onSaved(member ? `Saved ${core.firstName}’s record.` : `Added ${core.firstName} to staff.`, id!);
      setMessage(member ? 'Saved.' : 'Added. You can now give classes and subjects, and upload documents.');
    } catch (e: any) { setError(e.message || 'Could not save.'); }
    finally { setSaving(false); }
  }

  const c = (k: keyof Core, label: string, props: React.InputHTMLAttributes<HTMLInputElement> = {}) => (
    <label>{label}<input value={core[k]} onChange={(e) => setCore({ ...core, [k]: e.target.value })} {...props} /></label>
  );
  const x = (k: keyof Extra, label: string, props: React.InputHTMLAttributes<HTMLInputElement> = {}) => (
    <label>{label}<input value={extra[k]} onChange={(e) => setExtra({ ...extra, [k]: e.target.value })} {...props} /></label>
  );

  return (
    <Dialog variant="drawer" size="lg" title={member ? `${member.firstName} ${member.lastName ?? ''}`.trim() : staffId ? core.firstName : 'Add staff'}
      subtitle={member ? `${member.employeeCode ?? ''}${member.designation ? ` · ${member.designation.toLowerCase()}` : ''}` : 'Fields marked * are needed.'}
      onClose={saving ? () => {} : onClose}
      footer={tab === 'details' ? <>
        <button type="button" className="secondary" onClick={onClose} disabled={saving}>Close</button>
        <button type="button" className="primary" onClick={saveDetails} disabled={saving || !loaded}>{saving ? 'Saving…' : staffId ? 'Save' : 'Add staff'}</button>
      </> : <button type="button" className="secondary" onClick={onClose}>Close</button>}>
      <div className="cur-tabs" role="tablist">
        {([['details', 'Details'], ['teaching', 'Classes & subjects'], ['documents', 'Documents']] as [Tab, string][]).map(([id, label]) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} className={`cur-tab ${tab === id ? 'active' : ''}`}
            disabled={id !== 'details' && !staffId} title={id !== 'details' && !staffId ? 'Save the details first' : undefined}
            onClick={() => { setTab(id); setError(null); setMessage(null); }}>{label}</button>
        ))}
      </div>

      {!loaded ? <SkeletonRows rows={8} label="Loading the record" /> : tab === 'details' ? (
        <div className="student-form">
          <fieldset>
            <legend>Person</legend>
            <div className="form-grid">
              {c('firstName', 'First name *', { autoFocus: !member })}
              {c('lastName', 'Last name')}
              {c('dateOfBirth', 'Date of birth', { type: 'date', max: today() })}
              <label>Gender
                <select value={extra.gender} onChange={(e) => setExtra({ ...extra, gender: e.target.value })}>
                  <option value="">Not set</option><option value="FEMALE">Female</option><option value="MALE">Male</option><option value="OTHER">Other</option>
                </select>
              </label>
              <label>Blood group
                <select value={extra.bloodGroup} onChange={(e) => setExtra({ ...extra, bloodGroup: e.target.value })}>
                  <option value="">Not known</option>{BLOOD.map((b) => <option key={b}>{b}</option>)}
                </select>
              </label>
              {c('email', 'Email *', { type: 'email' })}
              {c('phone', 'Phone', { inputMode: 'tel' })}
              <label className="full">Address<textarea rows={2} value={core.address} onChange={(e) => setCore({ ...core, address: e.target.value })} /></label>
            </div>
          </fieldset>
          <fieldset>
            <legend>Job</legend>
            <div className="form-grid">
              <label>Role at school
                <select value={core.designation} onChange={(e) => setCore({ ...core, designation: e.target.value })}>
                  {DESIGNATIONS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                </select>
                {ROLE_HELP[core.designation] && <span className="role-help">Their login as {DESIGNATIONS.find((d) => d[0] === core.designation)?.[1]}: {ROLE_HELP[core.designation].can}</span>}
              </label>
              {c('joiningDate', 'Joining date', { type: 'date' })}
              {c('qualification', 'Qualification', { placeholder: 'e.g. B.Ed, NTT' })}
              {c('experienceYears', 'Experience (years)', { inputMode: 'numeric' })}
              {c('payrollEmployeeId', 'Payroll ID')}
            </div>
          </fieldset>
          <fieldset>
            <legend>Emergency contact and ID</legend>
            <div className="form-grid">
              {x('emergencyName', 'Emergency contact')}
              {x('emergencyRelation', 'Relation')}
              {x('emergencyPhone', 'Emergency phone', { inputMode: 'tel' })}
              <label>ID type
                <select value={extra.idType} onChange={(e) => setExtra({ ...extra, idType: e.target.value })}>
                  <option value="">Not recorded</option>{ID_TYPES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                </select>
              </label>
              {extra.idType && x('idNumber', 'ID number', { placeholder: extra.idType === 'AADHAAR' ? '12 digits' : '' })}
            </div>
            <p className="hint" style={{ margin: '6px 0 0' }}>ID numbers are stored encrypted and shown with only the last four characters.</p>
          </fieldset>
        </div>
      ) : tab === 'teaching' && staffId ? (
        <TeachingTab schoolId={schoolId} staffId={staffId} record={record} email={core.email} onSaved={(r) => { setRecord(r); setMessage('Saved.'); }} onError={setError} />
      ) : staffId ? (
        <DocumentsTab staffId={staffId} onError={setError} onMessage={setMessage} />
      ) : null}

      {message && <p className="notice" role="status" style={{ margin: 0 }}>{message}</p>}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}

function TeachingTab({ schoolId, staffId, record, email, onSaved, onError }: {
  schoolId: string; staffId: string; record: StaffRecord | null; email: string; onSaved: (r: StaffRecord) => void; onError: (m: string) => void;
}) {
  const [classes, setClasses] = useState<any[]>([]);
  const [subjects, setSubjects] = useState<{ id: string; name: string; className: string }[]>([]);
  const [classIds, setClassIds] = useState<string[]>(record?.classes.map((c) => c.classId) ?? []);
  const [subjectIds, setSubjectIds] = useState<string[]>(record?.subjects.map((s) => s.subjectId) ?? []);
  const [saving, setSaving] = useState(false);
  const [logins, setLogins] = useState<any[]>([]);
  const [linkTo, setLinkTo] = useState('');

  useEffect(() => {
    fetchUsers(schoolId).then((list) => setLogins(list.filter((u: any) => !['PARENT', 'STUDENT'].includes(u.role)))).catch(() => setLogins([]));
  }, [schoolId]);

  async function link(unlink: boolean) {
    setSaving(true);
    try {
      onSaved(await saveStaffRecord(staffId, unlink ? { unlinkLogin: true } : { userId: linkTo }));
      setLinkTo('');
    } catch (e: any) { onError(e.message || 'Could not link the login.'); }
    finally { setSaving(false); }
  }

  useEffect(() => {
    fetchClasses(schoolId).then(async (list) => {
      setClasses(list);
      const all = await Promise.all(list.map((c: any) => fetchSubjects(c.classId).then((ss) => ss.map((s: any) => ({ id: s.id ?? s.subjectId, name: s.name, className: c.name }))).catch(() => [])));
      setSubjects(all.flat());
    }).catch(() => onError('Could not load classes.'));
  }, [schoolId]);
  useEffect(() => {
    setClassIds(record?.classes.map((c) => c.classId) ?? []);
    setSubjectIds(record?.subjects.map((s) => s.subjectId) ?? []);
  }, [record]);

  const toggle = (list: string[], id: string) => list.includes(id) ? list.filter((x) => x !== id) : [...list, id];

  async function save() {
    setSaving(true);
    try {
      onSaved(await saveStaffRecord(staffId, { subjectIds, ...(record?.canAssignClasses ? { classIds } : {}) }));
    } catch (e: any) { onError(e.message || 'Could not save.'); }
    finally { setSaving(false); }
  }

  return (
    <div className="student-form">
      <fieldset>
        <legend>Portal login</legend>
        {record?.login ? (
          <p style={{ margin: 0 }}>
            <strong>{record.login.name || record.login.email}</strong> <span className="muted">· {record.login.email} · {record.login.roles.map((r) => r.replace('_', ' ').toLowerCase()).join(', ')}</span>
            {record.login.linked
              ? <> <button type="button" className="link-button" onClick={() => link(true)} disabled={saving}>Unlink</button></>
              : <span className="hint" style={{ display: 'block' }}>Found by the same email.</span>}
          </p>
        ) : (
          <div className="form-grid">
            <label>Link to a login
              <select value={linkTo} onChange={(e) => setLinkTo(e.target.value)}>
                <option value="">Choose a staff login</option>
                {logins.map((u: any) => <option key={u.userId} value={u.userId}>{`${u.firstName ?? ''} ${u.lastName ?? ''}`.trim() || u.email} · {String(u.role).toLowerCase()}</option>)}
              </select>
            </label>
            <label>&nbsp;<button type="button" className="secondary" onClick={() => link(false)} disabled={!linkTo || saving}>Link</button></label>
            <p className="hint full" style={{ margin: 0 }}>No login uses {email || 'this email'}. Link the person’s login here, or create one in User Management.</p>
          </div>
        )}
      </fieldset>
      <fieldset>
        <legend>Classes they teach</legend>
        {record?.canAssignClasses ? (
          <div className="chips">
            {classes.map((c) => (
              <button key={c.classId} type="button" className={`chip ${classIds.includes(c.classId) ? 'on' : ''}`} aria-pressed={classIds.includes(c.classId)}
                onClick={() => setClassIds(toggle(classIds, c.classId))}>{c.name}</button>
            ))}
          </div>
        ) : (
          <p className="hint" style={{ margin: 0 }}>
            {record?.login
              ? `Their login (${record.login.email}) is not a teacher login, so no classes can be given.`
              : `No login uses ${email || 'this email'} yet. Create a Teacher login with this email in User Management, then come back to give classes.`}
          </p>
        )}
        {record?.canAssignClasses && <p className="hint" style={{ margin: '8px 0 0' }}>A teacher sees and marks only these classes: attendance, lessons, marks and notices.</p>}
      </fieldset>
      <fieldset>
        <legend>Subjects they teach</legend>
        {subjects.length === 0 ? <p className="hint" style={{ margin: 0 }}>No subjects set up yet. Add them in Subject Management.</p> : (
          <div className="subject-picks">
            {classes.map((c) => {
              const ss = subjects.filter((s) => s.className === c.name);
              if (!ss.length) return null;
              return (
                <div key={c.classId}>
                  <span className="hint">{c.name}</span>
                  <div className="chips">
                    {ss.map((s) => (
                      <button key={s.id} type="button" className={`chip ${subjectIds.includes(s.id) ? 'on' : ''}`} aria-pressed={subjectIds.includes(s.id)}
                        onClick={() => setSubjectIds(toggle(subjectIds, s.id))}>{s.name}</button>
                    ))}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </fieldset>
      <div><button type="button" className="primary" onClick={save} disabled={saving}>{saving ? 'Saving…' : 'Save classes and subjects'}</button></div>
    </div>
  );
}

function DocumentsTab({ staffId, onError, onMessage }: { staffId: string; onError: (m: string) => void; onMessage: (m: string) => void }) {
  const [docs, setDocs] = useState<StaffDocumentView[] | null>(null);
  const [type, setType] = useState(DOC_TYPES[0]);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);
  const load = () => fetchStaffDocuments(staffId).then(setDocs).catch(() => setDocs([]));
  useEffect(() => { load(); }, [staffId]);

  async function upload(file: File) {
    if (file.size > 5 * 1024 * 1024) { onError('Files up to 5 MB, please.'); return; }
    setBusy(true);
    try {
      const dataUrl = await new Promise<string>((res, rej) => { const r = new FileReader(); r.onload = () => res(String(r.result)); r.onerror = rej; r.readAsDataURL(file); });
      await uploadStaffDocument(staffId, { documentType: type, fileName: file.name, fileUrl: dataUrl });
      onMessage('Document uploaded.');
      load();
    } catch (e: any) { onError(e.message || 'Could not upload.'); }
    finally { setBusy(false); }
  }

  return (
    <div className="student-form">
      <div className="form-grid">
        <label>Document
          <select value={type} onChange={(e) => setType(e.target.value)}>{DOC_TYPES.map((t) => <option key={t}>{t}</option>)}</select>
        </label>
        <label>&nbsp;
          <input ref={fileRef} type="file" accept=".pdf,image/png,image/jpeg,image/webp" hidden onChange={(e) => { const f = e.target.files?.[0]; if (f) upload(f); e.target.value = ''; }} />
          <button type="button" className="secondary" onClick={() => fileRef.current?.click()} disabled={busy}><Upload size={15} aria-hidden /> {busy ? 'Uploading…' : 'Choose file'}</button>
        </label>
      </div>
      <p className="hint" style={{ margin: 0 }}>PDF or image, up to 5 MB. Files are private to the school office.</p>
      {docs === null ? <SkeletonRows rows={3} /> : docs.length === 0 ? <p className="muted" style={{ margin: 0 }}>No documents yet.</p> : (
        <ul className="doc-list">
          {docs.map((d) => (
            <li key={d.documentId}>
              <FileText size={16} aria-hidden />
              <button type="button" className="cur-link" onClick={() => openStaffDocument(staffId, d.documentId).catch((e) => onError(e.message))}>{d.documentType}</button>
              <span className="muted">{d.fileName} · {new Date(d.uploadedAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })}</span>
              <button type="button" className="icon-button" aria-label={`Delete ${d.documentType}`} title="Delete"
                onClick={() => { if (window.confirm(`Delete ${d.documentType}?`)) deleteStaffDocument(staffId, d.documentId).then(load).catch((e) => onError(e.message)); }}>
                <Trash2 size={15} />
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
