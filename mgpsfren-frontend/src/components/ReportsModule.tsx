import { useEffect, useMemo, useState } from 'react';
import { jsPDF } from 'jspdf';
import autoTable from 'jspdf-autotable';
import { printAccentRgb, printTableHeadStyles } from '../theme';
import {
  fetchAcademicYears,
  fetchAttendanceReport,
  fetchFeeReport,
  fetchFranchiseReport,
  type AttendanceReport,
  type FeeReport,
  type FranchiseReport
} from '../api';
import type { SchoolSummary } from '../types';

type Tab = 'franchise' | 'fees' | 'attendance';
type Table = { title: string; head: string[]; rows: (string | number)[][] };

function isoDate(d: Date): string {
  const offset = d.getTimezoneOffset() * 60000;
  return new Date(d.getTime() - offset).toISOString().slice(0, 10);
}

function money(value: number | null | undefined): string {
  return `₹${Number(value ?? 0).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;
}

function plainMoney(value: number | null | undefined): string {
  return Number(value ?? 0).toFixed(2);
}

function csvCell(value: string | number): string {
  const text = String(value ?? '');
  return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

function download(filename: string, content: string, type: string) {
  const blob = new Blob([content], { type });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  URL.revokeObjectURL(url);
}

function exportCsv(filename: string, tables: Table[]) {
  const lines: string[] = [];
  tables.forEach((t, i) => {
    if (i > 0) lines.push('');
    lines.push(csvCell(t.title));
    lines.push(t.head.map(csvCell).join(','));
    t.rows.forEach((r) => lines.push(r.map(csvCell).join(',')));
  });
  // BOM so Excel opens the rupee sign and names correctly.
  download(`${filename}.csv`, '﻿' + lines.join('\n'), 'text/csv;charset=utf-8');
}

function exportPdf(filename: string, heading: string, subtitle: string, tables: Table[]) {
  const doc = new jsPDF({ orientation: 'landscape' });
  doc.setFontSize(16);
  doc.setTextColor(...printAccentRgb());
  doc.text(heading, 14, 16);
  doc.setTextColor(0, 0, 0);
  doc.setFontSize(10);
  doc.text(subtitle, 14, 23);
  let y = 30;
  tables.forEach((t) => {
    doc.setFontSize(12);
    doc.text(t.title, 14, y);
    autoTable(doc, { startY: y + 3, head: [t.head], body: t.rows.map((r) => r.map(String)), styles: { fontSize: 9 }, headStyles: printTableHeadStyles() });
    y = ((doc as any).lastAutoTable?.finalY ?? y) + 12;
  });
  doc.save(`${filename}.pdf`);
}

export default function ReportsModule({ role, schoolId, schools, schoolName }: {
  role: string;
  schoolId?: string | null;
  schools: SchoolSummary[];
  schoolName?: string;
}) {
  const isSuperAdmin = role === 'SUPER_ADMIN';
  const tabs = useMemo<Tab[]>(() => {
    if (isSuperAdmin) return ['franchise', 'fees', 'attendance'];
    if (role === 'ACCOUNTANT') return ['fees'];
    return ['fees', 'attendance'];
  }, [isSuperAdmin, role]);

  const [tab, setTab] = useState<Tab>(tabs[0]);
  const [targetSchool, setTargetSchool] = useState<string>(schoolId ?? '');
  const [years, setYears] = useState<any[]>([]);
  const [yearId, setYearId] = useState('');
  const today = isoDate(new Date());
  const [from, setFrom] = useState(today.slice(0, 8) + '01');
  const [to, setTo] = useState(today);
  const [threshold, setThreshold] = useState(75);
  const [feeReport, setFeeReport] = useState<FeeReport | null>(null);
  const [attendanceReport, setAttendanceReport] = useState<AttendanceReport | null>(null);
  const [franchise, setFranchise] = useState<FranchiseReport | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!targetSchool && isSuperAdmin && schools.length > 0) setTargetSchool(schools[0].schoolId);
  }, [schools, targetSchool, isSuperAdmin]);

  useEffect(() => {
    // Super admins have no school session, so they always get the school's active year.
    if (!targetSchool || isSuperAdmin) return;
    fetchAcademicYears(targetSchool).then(setYears).catch(() => setYears([]));
  }, [targetSchool, isSuperAdmin]);

  const currentSchoolName = isSuperAdmin
    ? schools.find((s) => s.schoolId === targetSchool)?.name ?? 'School'
    : schoolName ?? 'School';

  async function run() {
    setError(null);
    setLoading(true);
    try {
      if (tab === 'franchise') {
        setFranchise(await fetchFranchiseReport());
      } else if (!targetSchool) {
        setError('Pick a school first.');
      } else if (tab === 'fees') {
        setFeeReport(await fetchFeeReport(targetSchool, yearId || undefined));
      } else {
        setAttendanceReport(await fetchAttendanceReport(targetSchool, from, to, threshold));
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not generate the report');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void run();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, targetSchool, yearId]);

  function feeTables(r: FeeReport): Table[] {
    return [
      {
        title: 'Class-wise collection',
        head: ['Class', 'Students', 'Due till date', 'Collected', 'Discount', 'Fines', 'Outstanding'],
        rows: r.classes.map((c) => [c.className, c.students, plainMoney(c.expected), plainMoney(c.collected), plainMoney(c.discounted), plainMoney(c.fines), plainMoney(c.outstanding)])
      },
      {
        title: `Students with dues (${r.dues.length})`,
        head: ['Student', 'Adm. no', 'Class', 'Parent', 'Phone', 'Due', 'Paid', 'Fine', 'Outstanding', 'Oldest due'],
        rows: r.dues.map((d) => [d.studentName, d.admissionNumber ?? '', d.className, d.parentName ?? '', d.parentPhone ?? '', plainMoney(d.totalDue), plainMoney(d.paid), plainMoney(d.fine), plainMoney(d.outstanding), d.oldestDueDate ?? ''])
      }
    ];
  }

  function attendanceTables(r: AttendanceReport): Table[] {
    return [
      {
        title: 'Class-wise attendance',
        head: ['Class', 'Students', 'Days marked', 'Present', 'Absent', 'Leave', 'Attendance %'],
        rows: r.classes.map((c) => [c.className, c.students, c.daysMarked, c.present, c.absent, c.leave, c.attendancePercent])
      },
      {
        title: `Below ${r.threshold}% (${r.lowAttendance.length})`,
        head: ['Student', 'Adm. no', 'Class', 'Parent phone', 'Present', 'Absent', 'Leave', 'Attendance %'],
        rows: r.lowAttendance.map((s) => [s.studentName, s.admissionNumber ?? '', s.className, s.parentPhone ?? '', s.present, s.absent, s.leave, s.attendancePercent])
      }
    ];
  }

  function franchiseTables(r: FranchiseReport): Table[] {
    return [{
      title: 'Schools',
      head: ['School', 'City', 'Status', 'Plan', 'Students', 'Fees collected', 'Fees outstanding', 'Attendance (30 days) %', 'Note'],
      rows: r.rows.map((s) => [s.schoolName, s.city ?? '', s.status ?? '', s.planName ?? '', s.activeStudents, plainMoney(s.feeCollected), plainMoney(s.feeOutstanding), s.attendancePercent30d ?? '', s.error ?? ''])
    }];
  }

  function exportCurrent(kind: 'csv' | 'pdf') {
    const slug = currentSchoolName.toLowerCase().replace(/[^a-z0-9]+/g, '-');
    if (tab === 'fees' && feeReport) {
      const name = `fees-${slug}-${feeReport.academicYearName ?? 'year'}`;
      const tables = feeTables(feeReport);
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: fee collection and dues`, `Academic year ${feeReport.academicYearName ?? '-'} · generated ${today}`, tables);
    } else if (tab === 'attendance' && attendanceReport) {
      const name = `attendance-${slug}-${attendanceReport.from}-to-${attendanceReport.to}`;
      const tables = attendanceTables(attendanceReport);
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: attendance`, `${attendanceReport.from} to ${attendanceReport.to} · overall ${attendanceReport.overallPercent}%`, tables);
    } else if (tab === 'franchise' && franchise) {
      const name = `franchise-${today}`;
      const tables = franchiseTables(franchise);
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, 'Franchise overview', `Generated ${today} · ${franchise.schools} schools · ${franchise.activeStudents} students`, tables);
    }
  }

  const hasData = (tab === 'fees' && feeReport) || (tab === 'attendance' && attendanceReport) || (tab === 'franchise' && franchise);
  const tables: Table[] = tab === 'fees' && feeReport ? feeTables(feeReport)
    : tab === 'attendance' && attendanceReport ? attendanceTables(attendanceReport)
    : tab === 'franchise' && franchise ? franchiseTables(franchise) : [];

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Reports</p>
          <h2>{tab === 'franchise' ? 'Franchise overview' : currentSchoolName}</h2>
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          <button className="secondary small" disabled={!hasData} onClick={() => exportCurrent('csv')}>Export CSV</button>
          <button className="primary small" disabled={!hasData} onClick={() => exportCurrent('pdf')}>Download PDF</button>
        </div>
      </div>

      {tabs.length > 1 && (
        <div className="tabs" role="tablist" style={{ marginBottom: 16 }}>
          {tabs.map((t) => (
            <button key={t} type="button" className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>
              {t === 'franchise' ? 'All schools' : t === 'fees' ? 'Fees and dues' : 'Attendance'}
            </button>
          ))}
        </div>
      )}

      {tab !== 'franchise' && (
        <div className="form-grid" style={{ marginBottom: 16 }}>
          {isSuperAdmin && (
            <label>School
              <select value={targetSchool} onChange={(e) => setTargetSchool(e.target.value)}>
                {schools.map((s) => <option key={s.schoolId} value={s.schoolId}>{s.name}</option>)}
              </select>
            </label>
          )}
          {tab === 'fees' && !isSuperAdmin && (
            <label>Academic year
              <select value={yearId} onChange={(e) => setYearId(e.target.value)}>
                <option value="">Active year</option>
                {years.map((y) => <option key={y.yearId ?? y.id} value={y.yearId ?? y.id}>{y.name}</option>)}
              </select>
            </label>
          )}
          {tab === 'attendance' && (
            <>
              <label>From<input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
              <label>To<input type="date" value={to} min={from} max={today} onChange={(e) => setTo(e.target.value)} /></label>
              <label>Flag below (%)
                <input type="number" min={0} max={100} value={threshold} onChange={(e) => setThreshold(Number(e.target.value))} />
              </label>
              <label>&nbsp;<button className="primary small" onClick={() => void run()} disabled={loading}>Show</button></label>
            </>
          )}
        </div>
      )}

      {error && <p className="error-text">{error}</p>}
      {loading && <p className="muted">Generating report…</p>}

      {!loading && tab === 'fees' && feeReport && (
        <div className="stats-grid attendance-stats">
          <div className="stat"><span>Due till date</span><strong className="stat-value">{money(feeReport.expected)}</strong></div>
          <div className="stat"><span>Collected</span><strong className="stat-value">{money(feeReport.collected)}</strong></div>
          <div className="stat"><span>Fines</span><strong className="stat-value">{money(feeReport.fines)}</strong></div>
          <div className="stat"><span>Outstanding ({feeReport.studentsWithDues} students)</span><strong className="stat-value">{money(feeReport.outstanding)}</strong></div>
        </div>
      )}

      {!loading && tab === 'attendance' && attendanceReport && (
        <div className="stats-grid attendance-stats">
          <div className="stat"><span>Overall attendance</span><strong className="stat-value">{attendanceReport.overallPercent}%</strong></div>
          <div className="stat"><span>Classes</span><strong className="stat-value">{attendanceReport.classes.length}</strong></div>
          <div className="stat"><span>Below {attendanceReport.threshold}%</span><strong className="stat-value">{attendanceReport.lowAttendance.length}</strong></div>
        </div>
      )}

      {!loading && tab === 'franchise' && franchise && (
        <div className="stats-grid attendance-stats">
          <div className="stat"><span>Schools</span><strong className="stat-value">{franchise.schools}</strong></div>
          <div className="stat"><span>Students</span><strong className="stat-value">{franchise.activeStudents}</strong></div>
          <div className="stat"><span>Fees collected</span><strong className="stat-value">{money(franchise.feeCollected)}</strong></div>
          <div className="stat"><span>Fees outstanding</span><strong className="stat-value">{money(franchise.feeOutstanding)}</strong></div>
        </div>
      )}

      {!loading && tables.map((t) => (
        <div key={t.title} style={{ marginTop: 20 }}>
          <h3>{t.title}</h3>
          {t.rows.length === 0 ? (
            <div className="empty-state"><strong>Nothing to show</strong><p>No records for this selection.</p></div>
          ) : (
            <div className="table-wrap">
              <table className="module-table">
                <thead><tr>{t.head.map((h) => <th key={h}>{h}</th>)}</tr></thead>
                <tbody>
                  {t.rows.map((r, i) => (
                    <tr key={i}>{r.map((cell, j) => <td key={j}>{cell}</td>)}</tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ))}
    </section>
  );
}
