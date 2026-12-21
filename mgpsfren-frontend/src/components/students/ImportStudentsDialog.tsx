import { useRef, useState } from 'react';
import { Download, Upload, CheckCircle2, AlertTriangle } from 'lucide-react';
import { importStudents, previewStudentImport, type ImportPreview, type ImportRow } from '../../api';
import Dialog from '../ui/Dialog';

/** Spreadsheet columns, in template order, and the field each fills. */
export const IMPORT_COLUMNS: { header: string; field: keyof ImportRow & string; example: string; required?: boolean }[] = [
  { header: 'First name', field: 'firstName', example: 'Aarav', required: true },
  { header: 'Last name', field: 'lastName', example: 'Sharma' },
  { header: 'Date of birth (DD/MM/YYYY)', field: 'dateOfBirth', example: '14/08/2022' },
  { header: 'Gender (Male/Female/Other)', field: 'gender', example: 'Male' },
  { header: 'Class', field: 'className', example: 'Nursery', required: true },
  { header: 'Section', field: 'sectionName', example: 'A' },
  { header: 'Parent name', field: 'parentName', example: 'Rohit Sharma' },
  { header: 'Parent phone', field: 'parentPhone', example: '9876543210', required: true },
  { header: 'Email', field: 'email', example: '' },
  { header: 'Address', field: 'address', example: 'Civil Lines, Robertsganj' },
  { header: 'Medical notes', field: 'medicalInfo', example: '' },
  { header: 'Relation (Mother/Father/…)', field: 'parentRelation', example: 'Father' },
  { header: 'Second guardian name', field: 'guardian2Name', example: 'Neha Sharma' },
  { header: 'Second guardian phone', field: 'guardian2Phone', example: '9876500000' },
  { header: 'Second guardian relation', field: 'guardian2Relation', example: 'Mother' },
  { header: 'Emergency contact name', field: 'emergencyName', example: '' },
  { header: 'Emergency phone', field: 'emergencyPhone', example: '' },
  { header: 'Blood group', field: 'bloodGroup', example: 'B+' },
  { header: 'Allergies', field: 'allergies', example: 'None' },
  { header: 'Previous school', field: 'previousSchool', example: '' },
  { header: 'Transport (Parent/School van/Walk)', field: 'transportMode', example: 'Parent' }
];

/** RFC 4180-style CSV: quoted fields, doubled quotes, commas and newlines inside quotes. */
export function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = '';
  let quoted = false;
  const src = text.replace(/^\uFEFF/, '');
  for (let i = 0; i < src.length; i++) {
    const ch = src[i];
    if (quoted) {
      if (ch === '"' && src[i + 1] === '"') { cell += '"'; i++; }
      else if (ch === '"') quoted = false;
      else cell += ch;
    } else if (ch === '"') quoted = true;
    else if (ch === ',') { row.push(cell); cell = ''; }
    else if (ch === '\n' || ch === '\r') {
      if (ch === '\r' && src[i + 1] === '\n') i++;
      row.push(cell); cell = '';
      if (row.some((c) => c.trim() !== '')) rows.push(row);
      row = [];
    } else cell += ch;
  }
  row.push(cell);
  if (row.some((c) => c.trim() !== '')) rows.push(row);
  return rows;
}

const norm = (h: string) => h.toLowerCase().replace(/\(.*?\)/g, '').replace(/[^a-z]/g, '');
const ALIASES: Record<string, string> = {
  firstname: 'firstName', name: 'firstName', lastname: 'lastName', surname: 'lastName', dob: 'dateOfBirth', dateofbirth: 'dateOfBirth',
  birthdate: 'dateOfBirth', gender: 'gender', sex: 'gender', class: 'className', classname: 'className', grade: 'className',
  section: 'sectionName', parentname: 'parentName', fathername: 'parentName', mothername: 'parentName', guardianname: 'parentName',
  parentphone: 'parentPhone', phone: 'parentPhone', mobile: 'parentPhone', parentmobile: 'parentPhone', email: 'email',
  parentemail: 'email', address: 'address', medicalnotes: 'medicalInfo', medical: 'medicalInfo', allergies: 'allergies',
  bloodgroup: 'bloodGroup', previousschool: 'previousSchool', transport: 'transportMode', emergencyphone: 'emergencyPhone',
  emergencycontact: 'emergencyName', relation: 'parentRelation'
};

/** Turns spreadsheet rows into import rows, matching headers loosely ("DOB", "Mobile", "Class"). */
export function toImportRows(table: string[][]): { rows: ImportRow[]; unknown: string[] } {
  const [header, ...body] = table;
  const known: Record<string, string> = {};
  IMPORT_COLUMNS.forEach((c) => { known[norm(c.header)] = c.field; });
  const fields = header.map((h) => known[norm(h)] ?? ALIASES[norm(h)] ?? null);
  const unknown = header.filter((_, i) => !fields[i] && header[i].trim());
  const rows = body.map((cells) => {
    const r: ImportRow = {};
    fields.forEach((f, i) => { if (f && cells[i] != null && cells[i].trim() !== '' && !r[f]) r[f] = cells[i].trim(); });
    return r;
  });
  return { rows, unknown };
}

function downloadTemplate() {
  const cells = [IMPORT_COLUMNS.map((c) => c.header), IMPORT_COLUMNS.map((c) => c.example)];
  const csv = cells.map((r) => r.map((c) => `"${c.replace(/"/g, '""')}"`).join(',')).join('\r\n');
  const url = URL.createObjectURL(new Blob(['\uFEFF' + csv], { type: 'text/csv' }));
  const a = document.createElement('a');
  a.href = url; a.download = 'student-import-template.csv'; a.click();
  URL.revokeObjectURL(url);
}

/** Admit many children from a spreadsheet: template → upload → row-by-row check → import the good rows. */
export default function ImportStudentsDialog({ schoolId, onClose, onDone }: {
  schoolId: string; onClose: () => void; onDone: (message: string) => void;
}) {
  const fileRef = useRef<HTMLInputElement>(null);
  const [fileName, setFileName] = useState('');
  const [rows, setRows] = useState<ImportRow[] | null>(null);
  const [unknown, setUnknown] = useState<string[]>([]);
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [showAll, setShowAll] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function pick(file: File) {
    setError(null); setPreview(null); setRows(null);
    setFileName(file.name);
    if (!/\.csv$/i.test(file.name)) { setError('Save the spreadsheet as CSV (File → Save as → CSV) and choose that file.'); return; }
    if (file.size > 2 * 1024 * 1024) { setError('That file is too large. Import up to 1,000 children at a time.'); return; }
    const table = parseCsv(await file.text());
    if (table.length < 2) { setError('The file has no rows under the header.'); return; }
    const parsed = toImportRows(table);
    if (!parsed.rows.length) { setError('The file has no rows under the header.'); return; }
    setRows(parsed.rows);
    setUnknown(parsed.unknown);
    setBusy(true);
    try { setPreview(await previewStudentImport(schoolId, parsed.rows)); }
    catch (e: any) { setError(e.message || 'Could not check the file.'); }
    finally { setBusy(false); }
  }

  async function run() {
    if (!rows) return;
    setBusy(true); setError(null);
    try {
      const r = await importStudents(schoolId, rows);
      onDone(`Imported ${r.created} ${r.created === 1 ? 'child' : 'children'}${r.skipped ? ` · ${r.skipped} rows skipped` : ''}.`);
    } catch (e: any) { setError(e.message || 'Could not import.'); }
    finally { setBusy(false); }
  }

  const problems = preview?.rows.filter((r) => !r.ok) ?? [];
  const listed = showAll ? preview?.rows ?? [] : problems;

  return (
    <Dialog title="Import children from a spreadsheet" size="lg" onClose={busy ? () => {} : onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose} disabled={busy}>Cancel</button>
        <button type="button" className="primary" onClick={run} disabled={busy || !preview || preview.ready === 0}>
          {busy && preview ? 'Importing…' : preview ? `Import ${preview.ready} ${preview.ready === 1 ? 'child' : 'children'}` : 'Import'}
        </button>
      </>}>
      <ol className="import-steps">
        <li>
          <strong>Get the template</strong> and fill one row per child. Class names must match your classes (e.g. Nursery, LKG).
          <div><button type="button" className="secondary small" onClick={downloadTemplate}><Download size={14} aria-hidden /> Download template (CSV)</button></div>
        </li>
        <li>
          <strong>Choose the filled file.</strong> Nothing is saved until you press Import.
          <div>
            <input ref={fileRef} type="file" accept=".csv,text/csv" hidden onChange={(e) => { const f = e.target.files?.[0]; if (f) pick(f); e.target.value = ''; }} />
            <button type="button" className="secondary small" onClick={() => fileRef.current?.click()} disabled={busy}><Upload size={14} aria-hidden /> {fileName ? 'Choose another file' : 'Choose CSV file'}</button>
            {fileName && <span className="muted" style={{ marginLeft: 8 }}>{fileName}</span>}
          </div>
        </li>
      </ol>

      {busy && !preview && <p className="muted" style={{ margin: 0 }}>Checking {rows?.length ?? ''} rows…</p>}
      {unknown.length > 0 && <p className="muted" style={{ margin: 0, fontSize: '0.85rem' }}>Ignored columns: {unknown.join(', ')}.</p>}

      {preview && <>
        <div className="import-summary">
          <span className="status-pill active"><CheckCircle2 size={13} aria-hidden /> {preview.ready} ready</span>
          {preview.blocked > 0 && <span className="status-pill due"><AlertTriangle size={13} aria-hidden /> {preview.blocked} with problems (skipped)</span>}
          <button type="button" className="link-button" onClick={() => setShowAll((v) => !v)}>{showAll ? 'Show only problems' : 'Show every row'}</button>
        </div>
        {listed.length > 0 && (
          <div className="table-wrap" style={{ maxHeight: 340, overflow: 'auto' }}>
            <table className="module-table">
              <thead><tr><th>Row</th><th>Child</th><th>Check</th></tr></thead>
              <tbody>
                {listed.map((r) => (
                  <tr key={r.row}>
                    <td className="num">{r.row}</td>
                    <td><strong>{r.name}</strong></td>
                    <td>{r.ok ? <span className="ok-text"><CheckCircle2 size={14} aria-hidden /> Ready</span>
                      : <ul className="import-errors">{r.errors.map((e) => <li key={e}>{e}</li>)}</ul>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {problems.length === 0 && !showAll && <p className="muted" style={{ margin: 0 }}>Every row passed the checks.</p>}
      </>}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
