import { useCallback, useEffect, useMemo, useState } from 'react';
import { Download, ArrowRightLeft, ArrowUpCircle, LogOut } from 'lucide-react';
import type { BulkAction } from '../api';
import BulkStudentsDialog from './students/BulkStudentsDialog';
import { ErrorState, SkeletonRows } from './ui/States';
import { DirectoryToolbar, Pager, SearchBox, SortHeader, digits, usePaged, useSorted, type SortState } from './ui/Directory';
import MaskedPhone from './ui/MaskedPhone';

type SortKey = 'admissionNumber' | 'name' | 'className' | 'status' | 'admissionDate';
const LEFT = ['TRANSFERRED', 'DROPPED_OUT', 'GRADUATED'];
const STATUS_LABEL: Record<string, string> = {
  ADMITTED: 'Admitted', ACTIVE: 'Active', TRANSFERRED: 'Transferred', DROPPED_OUT: 'Dropped out', GRADUATED: 'Graduated'
};
const PAGE_SIZES = [25, 50, 100];

const nameOf = (s: any) => `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();

/**
 * Student directory: search by name, admission number or parent phone (last digits);
 * filter by class, section and status; sort any column; page through; select several
 * children to move class or download a CSV.
 */
export default function StudentDirectory({ schoolId, students, loading, error, classes, onRetry, onProfile, onEdit, onDelete, onChanged }: {
  schoolId: string;
  students: any[];
  loading: boolean;
  error?: string | null;
  classes: any[];
  onRetry: () => void;
  onProfile: (s: any) => void;
  onEdit: (s: any) => void;
  onDelete: (s: any) => void;
  onChanged: (message?: string) => void;
}) {
  const [search, setSearch] = useState('');
  const [classId, setClassId] = useState('');
  const [section, setSection] = useState('');
  const [status, setStatus] = useState<'current' | 'left' | 'all'>('current');
  const [sort, setSort] = useState<SortState<SortKey>>({ key: 'name', dir: 'asc' });
  const [pageSize, setPageSize] = useState(25);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [bulk, setBulk] = useState<BulkAction | null>(null);

  const sectionsInClass = useMemo(() => Array.from(new Set(
    students.filter((s) => s.classId === classId && s.sectionName).map((s) => s.sectionName as string))).sort(), [students, classId]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    const qDigits = digits(q);
    return students.filter((s) => {
      if (classId && s.classId !== classId) return false;
      if (section && s.sectionName !== section) return false;
      const left = LEFT.includes(s.status);
      if (status === 'current' && left) return false;
      if (status === 'left' && !left) return false;
      if (!q) return true;
      return nameOf(s).toLowerCase().includes(q)
        || (s.admissionNumber ?? '').toLowerCase().includes(q)
        || (s.parentName ?? '').toLowerCase().includes(q)
        // Phones arrive masked except the last 4 digits; match those.
        || (qDigits.length >= 3 && digits(s.parentPhone).endsWith(qDigits.slice(-4)));
    });
  }, [students, search, classId, section, status]);

  const valueOf = useCallback((s: any, key: SortKey) => key === 'name' ? nameOf(s)
    : key === 'className' ? `${s.className ?? ''} ${s.sectionName ?? ''}` : s[key], []);
  const sorted = useSorted(filtered, sort, valueOf);
  const { page, pages, setPage, slice, from, to } = usePaged(sorted, pageSize, `${search}|${classId}|${section}|${status}|${sort.key}${sort.dir}`);

  // Drop selections that are no longer in the list.
  useEffect(() => {
    setSelected((cur) => new Set([...cur].filter((id) => students.some((s) => s.studentId === id))));
  }, [students]);

  const pageIds = slice.map((s) => s.studentId);
  const allOnPage = pageIds.length > 0 && pageIds.every((id) => selected.has(id));
  const toggle = (id: string) => setSelected((cur) => { const n = new Set(cur); if (n.has(id)) n.delete(id); else n.add(id); return n; });
  const togglePage = () => setSelected((cur) => {
    const n = new Set(cur);
    if (allOnPage) pageIds.forEach((id) => n.delete(id)); else pageIds.forEach((id) => n.add(id));
    return n;
  });
  const chosen = students.filter((s) => selected.has(s.studentId));

  function downloadCsv(rows: any[]) {
    const cells = [['Admission no.', 'Name', 'Class', 'Section', 'Status', 'Parent', 'Admitted on'],
      ...rows.map((s) => [s.admissionNumber ?? '', nameOf(s), s.className ?? '', s.sectionName ?? '', STATUS_LABEL[s.status] ?? s.status ?? '', s.parentName ?? '', s.admissionDate ?? ''])];
    const csv = cells.map((r) => r.map((c) => `"${String(c).replace(/"/g, '""')}"`).join(',')).join('\n');
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
    const a = document.createElement('a');
    a.href = url; a.download = `students-${new Date().toISOString().slice(0, 10)}.csv`; a.click();
    URL.revokeObjectURL(url);
  }

  const filtersOn = Boolean(search || classId || section || status !== 'current');

  return (
    <div className="layout" style={{ gap: 12 }}>
      <DirectoryToolbar>
        <SearchBox value={search} onChange={setSearch} placeholder="Name, admission no., parent or phone (last 4 digits)" label="Search students" />
        <select value={classId} onChange={(e) => { setClassId(e.target.value); setSection(''); }} aria-label="Class">
          <option value="">All classes</option>
          {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
        </select>
        {classId && sectionsInClass.length > 1 && (
          <select value={section} onChange={(e) => setSection(e.target.value)} aria-label="Section">
            <option value="">All sections</option>
            {sectionsInClass.map((n) => <option key={n} value={n}>{n}</option>)}
          </select>
        )}
        <select value={status} onChange={(e) => setStatus(e.target.value as typeof status)} aria-label="Status">
          <option value="current">Current children</option>
          <option value="left">Left the school</option>
          <option value="all">Everyone</option>
        </select>
        {filtersOn && <button type="button" className="link-button" onClick={() => { setSearch(''); setClassId(''); setSection(''); setStatus('current'); }}>Clear</button>}
      </DirectoryToolbar>

      {selected.size > 0 && (
        <div className="bulk-bar" role="region" aria-label="Selected students">
          <strong>{selected.size} selected</strong>
          <button type="button" className="secondary small" onClick={() => setBulk('PROMOTE')}><ArrowUpCircle size={14} aria-hidden /> Move up a class</button>
          <button type="button" className="secondary small" onClick={() => setBulk('MOVE')}><ArrowRightLeft size={14} aria-hidden /> Move to class</button>
          <button type="button" className="secondary small" onClick={() => setBulk('MARK_LEFT')}><LogOut size={14} aria-hidden /> Mark as left</button>
          <button type="button" className="secondary small" onClick={() => downloadCsv(chosen)}><Download size={14} aria-hidden /> Download CSV</button>
          <button type="button" className="link-button" onClick={() => setSelected(new Set())}>Clear selection</button>
        </div>
      )}

      {error ? <ErrorState message={error} onRetry={onRetry} /> : loading ? <div className="card"><SkeletonRows rows={8} height={22} label="Loading students" /></div> : (
        <>
          <div className="table-wrap">
            <table className="module-table directory-table">
              <thead>
                <tr>
                  <th style={{ width: 1 }}><input type="checkbox" checked={allOnPage} onChange={togglePage} aria-label="Select all on this page" disabled={pageIds.length === 0} /></th>
                  <SortHeader label="Name" sortKey="name" sort={sort} onSort={setSort} />
                  <SortHeader label="Adm. no." sortKey="admissionNumber" sort={sort} onSort={setSort} />
                  <SortHeader label="Class" sortKey="className" sort={sort} onSort={setSort} />
                  <th>Parent</th>
                  <SortHeader label="Status" sortKey="status" sort={sort} onSort={setSort} />
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {slice.length === 0 ? (
                  <tr><td colSpan={7} className="muted">{students.length === 0 ? 'No students admitted yet. Use “New admission” to add the first child.' : 'No children match. Try a different search or clear the filters.'}</td></tr>
                ) : slice.map((s) => (
                  <tr key={s.studentId} className={selected.has(s.studentId) ? 'row-selected' : undefined}>
                    <td><input type="checkbox" checked={selected.has(s.studentId)} onChange={() => toggle(s.studentId)} aria-label={`Select ${nameOf(s)}`} /></td>
                    <td><button type="button" className="cur-link" onClick={() => onProfile(s)}><strong>{nameOf(s)}</strong></button></td>
                    <td className="nowrap">{s.admissionNumber}</td>
                    <td>{s.className || 'Unassigned'}{s.sectionName ? ` · ${s.sectionName}` : ''}</td>
                    <td>{s.parentName || '—'}{s.parentPhone && <div style={{ fontSize: '0.8rem' }}><MaskedPhone studentId={s.studentId} phone={s.parentPhone} /></div>}</td>
                    <td><span className={`status-pill ${LEFT.includes(s.status) ? 'inactive' : 'active'}`}>{STATUS_LABEL[s.status] ?? 'Active'}</span></td>
                    <td>
                      <button className="secondary small" type="button" onClick={() => onProfile(s)}>Profile</button>
                      <button className="secondary small" type="button" onClick={() => onEdit(s)}>Edit</button>
                      <button className="secondary small error-text" type="button" onClick={() => onDelete(s)}>Delete</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="pager-row">
            <Pager page={page} pages={pages} from={from} to={to} total={sorted.length} onPage={setPage} noun={sorted.length === 1 ? 'child' : 'children'} />
            <label className="pager-size">Show
              <select value={pageSize} onChange={(e) => setPageSize(Number(e.target.value))}>
                {PAGE_SIZES.map((n) => <option key={n} value={n}>{n}</option>)}
              </select>
            </label>
          </div>
        </>
      )}

      {bulk && (
        <BulkStudentsDialog schoolId={schoolId} action={bulk} students={chosen} onClose={() => setBulk(null)}
          onDone={(message) => { setBulk(null); setSelected(new Set()); onChanged(message); }} />
      )}
    </div>
  );
}
