import MaskedPhone from '../ui/MaskedPhone';
import { useEffect, useMemo, useState } from 'react';
import { Search, Download, HandCoins } from 'lucide-react';
import { fetchFeeReport, type FeeReport } from '../../api';
import { ChartCard, MeterList, inr, pct, byClassName } from '../ui/charts';
import { ErrorState, SkeletonRows } from '../ui/States';

function toCsv(rows: (string | number)[][]) {
  return rows.map((r) => r.map((c) => `"${String(c ?? '').replace(/"/g, '""')}"`).join(',')).join('\n');
}

/** Who still owes, class by class, with one click to collect. */
export default function FeeDues({ schoolId, yearId, onCollect }: { schoolId: string; yearId: string; onCollect: (studentId: string) => void }) {
  const [report, setReport] = useState<FeeReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [classId, setClassId] = useState('');
  const [search, setSearch] = useState('');

  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    setReport(null);
    setError(null);
    fetchFeeReport(schoolId, yearId).then(setReport).catch((e) => setError(e instanceof Error ? e.message : 'Could not load dues'));
  }, [schoolId, yearId, attempt]);
  const loading = !report && !error;

  const rows = useMemo(() => {
    const q = search.trim().toLowerCase();
    return (report?.dues ?? [])
      .filter((d) => !classId || d.classId === classId)
      .filter((d) => !q || d.studentName.toLowerCase().includes(q) || (d.admissionNumber ?? '').toLowerCase().includes(q) || (d.parentPhone ?? '').includes(q));
  }, [report, classId, search]);

  const total = rows.reduce((a, d) => a + d.outstanding, 0);

  function downloadCsv() {
    const csv = toCsv([
      ['Student', 'Admission no.', 'Class', 'Parent', 'Phone', 'Due so far', 'Paid', 'Discount', 'Late fee', 'Balance', 'Due since'],
      ...rows.map((d) => [d.studentName, d.admissionNumber ?? '', d.className, d.parentName ?? '', d.parentPhone ?? '', d.totalDue, d.paid, d.discount, d.fine, d.outstanding, d.oldestDueDate ?? ''])
    ]);
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
    const a = document.createElement('a');
    a.href = url; a.download = `fee-dues-${report?.academicYearName ?? 'session'}.csv`;
    a.click(); URL.revokeObjectURL(url);
  }

  const classes = [...(report?.classes ?? [])].sort(byClassName);

  return (
    <div className="dash-grid dues-grid">
      <ChartCard className="span-4" title="Collected by class" subtitle="Click a class to filter the list">
        {error && <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />}
        <MeterList loading={loading} empty={error ? 'Not available.' : 'No fees assigned yet.'}
          items={classes.map((c) => ({
            key: c.classId, name: c.className, value: pct(c.collected, c.expected), figure: `${pct(c.collected, c.expected)}%`,
            tip: `${c.className}\nCollected ${inr(c.collected)} of ${inr(c.expected)}\nStill due ${inr(c.outstanding)}`
          }))} />
        <div className="chips">
          <button type="button" className={`chip ${!classId ? 'on' : ''}`} onClick={() => setClassId('')}>All classes</button>
          {classes.map((c) => (
            <button key={c.classId} type="button" className={`chip ${classId === c.classId ? 'on' : ''}`} onClick={() => setClassId(c.classId)}>{c.className}</button>
          ))}
        </div>
      </ChartCard>

      <ChartCard className="span-8" title={loading ? 'Loading dues…' : error ? 'Dues' : `${rows.length} student${rows.length === 1 ? '' : 's'} owe ${inr(total)}`}
        subtitle={classId ? (report?.classes.find((c) => c.classId === classId)?.className ?? '') : 'All classes, largest dues first'}
        actions={<button type="button" className="link-button" onClick={downloadCsv} disabled={rows.length === 0}><Download size={14} aria-hidden style={{ verticalAlign: -2 }} /> Download CSV</button>}>
        <div className="search-input" style={{ maxWidth: 360 }}>
          <Search size={16} aria-hidden />
          <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search name, admission no., phone" aria-label="Search dues" />
        </div>
        {loading ? <SkeletonRows rows={6} height={22} /> : rows.length === 0 ? (
          report?.individualsHidden
            ? <div className="empty-state"><strong>{report.studentsWithDues} children have dues</strong>Each child’s dues are shown to the school’s own office only. See the class totals.</div>
            : error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />
            : <div className="empty-state"><strong>No dues</strong>{search ? 'No one matches that search.' : 'Everyone here is paid up.'}</div>
        ) : (
          <div className="table-wrap">
            <table className="module-table">
              <thead>
                <tr><th>Student</th><th>Parent</th><th className="num">Paid</th><th className="num">Balance</th><th>Due since</th><th style={{ width: 1 }}></th></tr>
              </thead>
              <tbody>
                {rows.map((d) => (
                  <tr key={d.studentId}>
                    <td><strong>{d.studentName}</strong><div className="muted nowrap" style={{ fontSize: '0.78rem' }}>{d.className} · {d.admissionNumber}</div></td>
                    <td>{d.parentName || '—'}{d.parentPhone && <div style={{ fontSize: '0.8rem' }}><MaskedPhone studentId={d.studentId} phone={d.parentPhone} /></div>}</td>
                    <td className="num nowrap">{inr(d.paid)}<div className="muted" style={{ fontSize: '0.76rem' }}>of {inr(d.totalDue + d.fine)}</div></td>
                    <td className="num"><span className="amount-due">{inr(d.outstanding)}</span></td>
                    <td className="nowrap">{d.oldestDueDate ? new Date(d.oldestDueDate).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '—'}</td>
                    <td className="nowrap"><button type="button" className="primary small" onClick={() => onCollect(d.studentId)}><HandCoins size={15} aria-hidden />Collect</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </ChartCard>
    </div>
  );
}
