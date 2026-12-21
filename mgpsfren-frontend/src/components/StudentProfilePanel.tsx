import MaskedPhone from './ui/MaskedPhone';
import { useEffect, useState } from 'react';
import {
  fetchAcademicYears,
  fetchClasses,
  fetchStudent,
  studentDocumentUrl,
  type Sibling,
  type StudentDetails,
  fetchSections,
  fetchStudentAttendanceTotals,
  fetchStudentDocuments,
  fetchTransferCertificate,
  openStudentDocument,
  promoteStudent,
  resolveLogoUrl,
  transferStudent,
  uploadStudentDocument,
  type StudentAttendanceTotals,
  type StudentDocument
} from '../api';

type Tab = 'overview' | 'promote' | 'transfer' | 'documents';

const DOC_TYPES = ['Birth Certificate', 'Aadhaar Card', 'Photo', 'Previous School TC', 'Medical Certificate', 'Address Proof', 'Other'];
const MAX_DOC_BYTES = 5 * 1024 * 1024;

function todayIso(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

function escapeHtml(value: unknown): string {
  return String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]!));
}

/**
 * Everything about one student beyond the basic form: attendance totals,
 * promotion to the next class, transfer / leaving with a printable TC, and documents.
 */
const IMMUNISATION_LABEL: Record<string, string> = { UP_TO_DATE: 'Up to date', PARTIAL: 'Partly done', NOT_KNOWN: 'Not known' };
const TRANSPORT_LABEL: Record<string, string> = { PARENT: 'Parent drops and collects', SCHOOL_VAN: 'School van', WALK: 'Walks', OTHER: 'Other' };
const GENDER_LABEL: Record<string, string> = { FEMALE: 'Girl', MALE: 'Boy', OTHER: 'Other' };

function ageText(dob?: string) {
  if (!dob) return '';
  const a = new Date(`${dob}T00:00:00`), b = new Date();
  let m = (b.getFullYear() - a.getFullYear()) * 12 + (b.getMonth() - a.getMonth());
  if (b.getDate() < a.getDate()) m -= 1;
  return ` (${Math.floor(m / 12)}y ${m % 12}m)`;
}

export default function StudentProfilePanel({ schoolId, student, school, onClose, onChanged, onEdit, onOpenStudent }: {
  schoolId: string;
  student: any;
  school?: { schoolName?: string; logoUrl?: string; city?: string; state?: string; themeColor?: string | null } | null;
  onClose: () => void;
  onChanged: () => void;
  onEdit?: () => void;
  onOpenStudent?: (studentId: string) => void;
}) {
  const [full, setFull] = useState<{ details?: StudentDetails | null; siblings?: Sibling[] | null } | null>(null);
  const [photo, setPhoto] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>('overview');
  const [totals, setTotals] = useState<StudentAttendanceTotals | null>(null);
  const [docs, setDocs] = useState<StudentDocument[]>([]);
  const [years, setYears] = useState<any[]>([]);
  const [classes, setClasses] = useState<any[]>([]);
  const [sections, setSections] = useState<any[]>([]);
  const [promo, setPromo] = useState({ academicYearId: '', classId: '', sectionId: '' });
  const [transfer, setTransfer] = useState({ status: 'TRANSFERRED', transferDate: todayIso() });
  const [doc, setDoc] = useState({ documentType: DOC_TYPES[0], documentNumber: '', remarks: '' });
  const [docFile, setDocFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const studentId = student.studentId;
  const name = `${student.firstName ?? ''} ${student.lastName ?? ''}`.trim();
  // Show the latest uploaded "Photo" document as the child's picture.
  useEffect(() => {
    const p = [...docs].reverse().find((d) => (d.documentType ?? '').toLowerCase() === 'photo' && /\.(png|jpe?g|webp)$/i.test(d.fileName ?? ''));
    if (!p) { setPhoto(null); return; }
    let url: string | null = null;
    studentDocumentUrl(studentId, p.documentId).then((u) => { url = u; setPhoto(u); }).catch(() => setPhoto(null));
    return () => { if (url) URL.revokeObjectURL(url); };
  }, [docs, studentId]);
  const isLeaver = ['TRANSFERRED', 'DROPPED_OUT', 'GRADUATED'].includes(student.status);

  useEffect(() => {
    fetchStudentAttendanceTotals(studentId).then(setTotals).catch(() => setTotals(null));
    setFull(null);
    fetchStudent(studentId).then(setFull).catch(() => setFull({}));
    fetchStudentDocuments(studentId).then(setDocs).catch(() => setDocs([]));
    fetchAcademicYears(schoolId).then((list) => {
      setYears(list);
      const active = list.find((y: any) => y.isActive) ?? list[0];
      if (active) setPromo((p) => ({ ...p, academicYearId: active.yearId ?? active.id }));
    }).catch(() => setYears([]));
  }, [studentId, schoolId]);

  useEffect(() => {
    if (!promo.academicYearId) return;
    fetchClasses(schoolId, promo.academicYearId).then(setClasses).catch(() => setClasses([]));
  }, [schoolId, promo.academicYearId]);

  useEffect(() => {
    if (!promo.classId) { setSections([]); return; }
    fetchSections(promo.classId).then(setSections).catch(() => setSections([]));
  }, [promo.classId]);

  async function run(action: () => Promise<unknown>, success: string) {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      await action();
      setMessage(success);
      onChanged();
    } catch (err: any) {
      setError(err.message || 'Something went wrong');
    } finally {
      setBusy(false);
    }
  }

  async function printTc() {
    setError(null);
    try {
      const tc = await fetchTransferCertificate(studentId);
      const className = student.className ?? '';
      const accent = school?.themeColor || '#1f6f5c';
      const logo = resolveLogoUrl(school?.logoUrl);
      const absLogo = logo && !logo.startsWith('data:') ? new URL(logo, window.location.origin).href : logo;
      const row = (label: string, value: unknown) => `<tr><th>${escapeHtml(label)}</th><td>${escapeHtml(value || '—')}</td></tr>`;
      const html = `<!DOCTYPE html><html><head><meta charset="utf-8"><title>Transfer Certificate - ${escapeHtml(tc.studentName)}</title>
<style>
 body{font-family:Georgia,serif;margin:40px;color:#222}
 .tc{border:3px double ${escapeHtml(accent)};padding:32px 40px;max-width:760px;margin:auto}
 header{display:flex;align-items:center;gap:18px;border-bottom:2px solid ${escapeHtml(accent)};padding-bottom:14px}
 header img{width:72px;height:72px;object-fit:contain}
 h1{margin:0;font-size:24px;color:${escapeHtml(accent)}} h2{text-align:center;letter-spacing:3px;margin:22px 0 6px}
 .no{text-align:center;color:#555;margin-bottom:18px} table{width:100%;border-collapse:collapse}
 th,td{padding:9px 6px;border-bottom:1px dotted #bbb;text-align:left;vertical-align:top} th{width:42%;font-weight:normal;color:#444}
 .sign{display:flex;justify-content:space-between;margin-top:70px} .sign div{border-top:1px solid #333;padding-top:6px;width:200px;text-align:center}
 @media print{body{margin:0}.noprint{display:none}}
</style></head><body><div class="tc">
<header>${absLogo ? `<img src="${escapeHtml(absLogo)}" alt="">` : ''}<div><h1>${escapeHtml(school?.schoolName ?? 'School')}</h1>
<div>${escapeHtml([school?.city, school?.state].filter(Boolean).join(', '))}</div></div></header>
<h2>TRANSFER CERTIFICATE</h2><div class="no">Certificate No. ${escapeHtml(tc.certificateNumber)}</div>
<table>
${row('Name of the student', tc.studentName)}
${row('Admission number', tc.admissionNumber)}
${row('Date of birth', tc.dateOfBirth)}
${row("Parent / guardian's name", tc.parentName)}
${row('Class last studied', className)}
${row('Status', (tc.status ?? '').replace('_', ' '))}
${row('Date of leaving', tc.transferDate)}
${row('Date of issue', tc.issueDate)}
${row('Conduct', 'Good')}
</table>
<div class="sign"><div>Class Teacher</div><div>Principal</div></div>
</div><p class="noprint" style="text-align:center;margin-top:20px"><button onclick="window.print()">Print</button></p></body></html>`;
      const win = window.open('', '_blank');
      if (!win) { setError('Allow pop-ups to print the certificate.'); return; }
      win.document.write(html);
      win.document.close();
    } catch (err: any) {
      setError(err.message || 'Could not generate the certificate');
    }
  }

  async function uploadDoc(e: React.FormEvent) {
    e.preventDefault();
    if (!docFile) { setError('Choose a file to upload.'); return; }
    if (docFile.size > MAX_DOC_BYTES) { setError('File is larger than 5 MB.'); return; }
    const dataUrl = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result));
      reader.onerror = () => reject(new Error('Could not read the file'));
      reader.readAsDataURL(docFile);
    });
    await run(async () => {
      await uploadStudentDocument(studentId, { ...doc, fileName: docFile.name, fileUrl: dataUrl });
      setDocs(await fetchStudentDocuments(studentId));
      setDocFile(null);
      setDoc({ documentType: DOC_TYPES[0], documentNumber: '', remarks: '' });
    }, 'Document uploaded.');
  }

  return (
    <div className="links-overlay" role="dialog" aria-modal="true" aria-label={`Student ${name}`}>
      <div className="card links-dialog student-panel">
        <div className="module-header">
          <div>
            <div className="student-head">
              {photo ? <img src={photo} alt="" className="student-photo" /> : <span className="avatar lg" aria-hidden>{(student.firstName?.[0] ?? '') + (student.lastName?.[0] ?? '')}</span>}
              <div>
                <p className="section-label">Student · {student.admissionNumber}</p>
                <h2>{name}</h2>
              </div>
            </div>
            <p className="hint">{student.className || 'No class'}{student.sectionName ? ` - ${student.sectionName}` : ''} · {student.status ?? 'ACTIVE'}</p>
          </div>
          <div className="actions" style={{ margin: 0 }}>
            {onEdit && <button type="button" className="secondary small" onClick={onEdit}>Edit record</button>}
            <button type="button" className="secondary small" onClick={onClose}>Close</button>
          </div>
        </div>

        <div className="cur-tabs" role="tablist" style={{ marginBottom: 16 }}>
          {([['overview', 'Overview'], ['promote', 'Promote'], ['transfer', 'Transfer / TC'], ['documents', `Documents (${docs.length})`]] as [Tab, string][]).map(([id, label]) => (
            <button key={id} type="button" role="tab" aria-selected={tab === id} className={`cur-tab ${tab === id ? 'active' : ''}`}
              onClick={() => { setTab(id); setMessage(null); setError(null); }}>{label}</button>
          ))}
        </div>

        {error && <p className="error-text">{error}</p>}
        {message && <p className="hint">{message}</p>}

        {tab === 'overview' && (
          <div>
            <div className="stats-grid attendance-stats" style={{ marginBottom: 16 }}>
              <div className="stat"><span>Attendance</span><strong className="stat-value">{totals ? `${Math.round(totals.attendancePercentage)}%` : '—'}</strong></div>
              <div className="stat"><span>Present</span><strong className="stat-value">{totals?.presentDays ?? 0}</strong></div>
              <div className="stat"><span>Absent</span><strong className="stat-value">{totals?.absentDays ?? 0}</strong></div>
              <div className="stat"><span>Leave</span><strong className="stat-value">{totals?.leaveDays ?? 0}</strong></div>
            </div>
            <StudentRecord student={student} details={full?.details ?? null} loading={!full} />
            {(full?.siblings?.length ?? 0) > 0 && (
              <div className="sibling-list">
                <p className="section-label" style={{ margin: '16px 0 6px' }}>Brothers and sisters here</p>
                {full!.siblings!.map((s) => (
                  <button key={s.studentId} type="button" className="chip" onClick={() => onOpenStudent?.(s.studentId)}>
                    {s.name}{s.className ? ` · ${s.className}` : ''}
                  </button>
                ))}
              </div>
            )}
          </div>
        )}

        {tab === 'promote' && (
          isLeaver ? <p className="hint">This student has left the school and can't be promoted.</p> : (
            <form onSubmit={(e) => { e.preventDefault(); run(() => promoteStudent(studentId, { ...promo, sectionId: promo.sectionId || null }), 'Student promoted.'); }}>
              <p className="hint">Move the student to a class in the same or the next academic year.</p>
              <div className="form-grid">
                <label>Academic year
                  <select value={promo.academicYearId} onChange={(e) => setPromo({ academicYearId: e.target.value, classId: '', sectionId: '' })} required>
                    {years.map((y) => <option key={y.yearId ?? y.id} value={y.yearId ?? y.id}>{y.name}{y.isActive ? ' (current)' : ''}</option>)}
                  </select>
                </label>
                <label>New class
                  <select value={promo.classId} onChange={(e) => setPromo({ ...promo, classId: e.target.value, sectionId: '' })} required>
                    <option value="">Select…</option>
                    {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
                  </select>
                </label>
                <label>Section
                  <select value={promo.sectionId} onChange={(e) => setPromo({ ...promo, sectionId: e.target.value })}>
                    <option value="">—</option>
                    {sections.map((s) => <option key={s.sectionId ?? s.id} value={s.sectionId ?? s.id}>{s.name}</option>)}
                  </select>
                </label>
              </div>
              <div className="actions" style={{ marginTop: 12 }}><button type="submit" className="primary" disabled={busy}>Promote</button></div>
            </form>
          )
        )}

        {tab === 'transfer' && (
          <div>
            {!isLeaver && (
              <form onSubmit={(e) => {
                e.preventDefault();
                if (!window.confirm(`Mark ${name} as ${transfer.status.replace('_', ' ').toLowerCase()}? They will no longer appear in class registers.`)) return;
                run(() => transferStudent(studentId, transfer), 'Status updated. You can now print the transfer certificate.');
              }}>
                <div className="form-grid">
                  <label>Reason for leaving
                    <select value={transfer.status} onChange={(e) => setTransfer({ ...transfer, status: e.target.value })}>
                      <option value="TRANSFERRED">Transferred to another school</option>
                      <option value="GRADUATED">Completed (moved to primary school)</option>
                      <option value="DROPPED_OUT">Discontinued</option>
                    </select>
                  </label>
                  <label>Date of leaving <input type="date" value={transfer.transferDate} onChange={(e) => setTransfer({ ...transfer, transferDate: e.target.value })} required /></label>
                </div>
                <div className="actions" style={{ marginTop: 12 }}><button type="submit" className="primary" disabled={busy}>Record leaving</button></div>
              </form>
            )}
            <div className="actions" style={{ marginTop: 16 }}>
              <button type="button" className="secondary" onClick={printTc}>Print transfer certificate</button>
            </div>
          </div>
        )}

        {tab === 'documents' && (
          <div>
            <form onSubmit={uploadDoc} className="card-form-wrap" style={{ marginBottom: 16 }}>
              <div className="form-grid">
                <label>Document
                  <select value={doc.documentType} onChange={(e) => setDoc({ ...doc, documentType: e.target.value })}>
                    {DOC_TYPES.map((t) => <option key={t}>{t}</option>)}
                  </select>
                </label>
                <label>Number (optional) <input value={doc.documentNumber} onChange={(e) => setDoc({ ...doc, documentNumber: e.target.value })} /></label>
                <label>File (PDF / image, max 5 MB)
                  <input type="file" accept="application/pdf,image/png,image/jpeg,image/webp" onChange={(e) => setDocFile(e.target.files?.[0] ?? null)} />
                </label>
              </div>
              <div className="actions" style={{ marginTop: 12 }}><button type="submit" className="primary" disabled={busy}>{busy ? 'Uploading…' : 'Upload'}</button></div>
            </form>
            {docs.length === 0 ? <p className="hint">No documents yet.</p> : (
              <table className="module-table">
                <thead><tr><th>Document</th><th>File</th><th>Uploaded</th><th></th></tr></thead>
                <tbody>
                  {docs.map((d) => (
                    <tr key={d.documentId}>
                      <td>{d.documentType}{d.documentNumber && <div className="hint">{d.documentNumber}</div>}</td>
                      <td>{d.fileName ?? '-'}</td>
                      <td>{d.uploadedAt ? new Date(d.uploadedAt).toLocaleDateString() : '-'}</td>
                      <td>
                        {d.fileUrl?.startsWith('/files/') && (
                          <button type="button" className="secondary small"
                            onClick={() => openStudentDocument(studentId, d.documentId).catch((err) => setError(err.message))}>View</button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

/** The child's full record, grouped the way the admission form is. */
function StudentRecord({ student, details, loading }: { student: any; details: StudentDetails | null; loading: boolean }) {
  const d = details ?? {};
  const rows: [string, React.ReactNode][][] = [
    [
      ['Date of birth', student.dateOfBirth ? `${student.dateOfBirth}${ageText(student.dateOfBirth)}` : null],
      ['Gender', GENDER_LABEL[student.gender] ?? null],
      ['Blood group', d.bloodGroup]
    ],
    [
      [`Main contact${d.parentRelation ? ` (${d.parentRelation})` : ''}`, student.parentName || student.parentPhone
        ? <>{student.parentName ?? ''} {student.parentPhone && <>· <MaskedPhone studentId={student.studentId} phone={student.parentPhone} /></>}</> : null],
      [`Second guardian${d.guardian2Relation ? ` (${d.guardian2Relation})` : ''}`, d.guardian2Name || d.guardian2Phone ? `${d.guardian2Name ?? ''}${d.guardian2Phone ? ` · ${d.guardian2Phone}` : ''}` : null],
      ['Email', student.email],
      ['Address', student.address]
    ],
    [
      [`Emergency contact${d.emergencyRelation ? ` (${d.emergencyRelation})` : ''}`, d.emergencyName || d.emergencyPhone ? `${d.emergencyName ?? ''}${d.emergencyPhone ? ` · ${d.emergencyPhone}` : ''}` : null],
      ['May also collect', d.pickupPeople ? <span style={{ whiteSpace: 'pre-line' }}>{d.pickupPeople}</span> : null]
    ],
    [
      ['Allergies', d.allergies],
      ['Vaccinations', d.immunisationStatus ? `${IMMUNISATION_LABEL[d.immunisationStatus] ?? d.immunisationStatus}${d.immunisationNotes ? ` · ${d.immunisationNotes}` : ''}` : null],
      ['Medical notes', student.medicalInfo]
    ],
    [
      ['Previous school', d.previousSchool],
      ['Transport', d.transportMode ? `${TRANSPORT_LABEL[d.transportMode] ?? d.transportMode}${d.transportRoute ? ` · ${d.transportRoute}` : ''}` : null],
      ['Admitted on', student.admissionDate]
    ]
  ];
  return (
    <table className="module-table record-table">
      <tbody>
        {rows.map((group, gi) => group.map(([label, value], i) => (
          <tr key={`${gi}-${i}`} className={i === 0 && gi > 0 ? 'group-start' : undefined}>
            <th>{label}</th>
            <td>{value ?? <span className="muted">{loading ? '…' : 'Not recorded'}</span>}</td>
          </tr>
        )))}
      </tbody>
    </table>
  );
}
