import { useEffect, useMemo, useState } from 'react';
import { useRouteTab } from '../routes';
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
import { AlertCircle, Building2, CalendarCheck, Download, FileSpreadsheet, IndianRupee, TrendingUp, Users, UserX, Wallet } from 'lucide-react';
import { BarList, ChartCard, ColumnChart, Kpi, Legend, Meter, MeterList, SERIES, StatusIcon, STATUS_LABEL, attendanceStatus, byClassName, inr, inrShort, pct } from './ui/charts';

type Tab = 'franchise' | 'fees' | 'attendance';
/** `money` marks columns shown as ₹ on screen (exports keep plain numbers); `num` right-aligns. */
type Table = { title: string; head: string[]; rows: (string | number)[][]; money?: number[]; num?: number[] };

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

  const [tab, setTab] = useRouteTab<Tab>(tabs, tabs[0]);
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
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.students, plainMoney(c.expected), plainMoney(c.collected), plainMoney(c.discounted), plainMoney(c.fines), plainMoney(c.outstanding)]),
        money: [2, 3, 4, 5, 6], num: [1]
      },
      ...(r.individualsHidden ? [] : [{
        title: `Students with dues (${r.dues.length})`,
        head: ['Student', 'Adm. no', 'Class', 'Parent', 'Phone', 'Due', 'Paid', 'Fine', 'Outstanding', 'Oldest due'],
        rows: r.dues.map((d) => [d.studentName, d.admissionNumber ?? '', d.className, d.parentName ?? '', d.parentPhone ?? '', plainMoney(d.totalDue), plainMoney(d.paid), plainMoney(d.fine), plainMoney(d.outstanding), d.oldestDueDate ?? '']),
        money: [5, 6, 7, 8]
      }])
    ];
  }

  function attendanceTables(r: AttendanceReport): Table[] {
    return [
      {
        title: 'Class-wise attendance',
        head: ['Class', 'Students', 'Days marked', 'Present', 'Absent', 'Leave', 'Attendance %'],
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.students, c.daysMarked, c.present, c.absent, c.leave, c.attendancePercent]),
        num: [1, 2, 3, 4, 5, 6]
      },
      ...(r.individualsHidden ? [] : [{
        title: `Below ${r.threshold}% (${r.lowAttendance.length})`,
        head: ['Student', 'Adm. no', 'Class', 'Parent phone', 'Present', 'Absent', 'Leave', 'Attendance %'],
        rows: r.lowAttendance.map((s) => [s.studentName, s.admissionNumber ?? '', s.className, s.parentPhone ?? '', s.present, s.absent, s.leave, s.attendancePercent]),
        num: [4, 5, 6, 7]
      }])
    ];
  }

  function franchiseTables(r: FranchiseReport): Table[] {
    return [{
      title: 'Schools',
      head: ['School', 'City', 'Status', 'Plan', 'Students', 'Fees collected', 'Fees outstanding', 'Attendance (30 days) %', 'Note'],
      rows: r.rows.map((s) => [s.schoolName, s.city ?? '', s.status ?? '', s.planName ?? '', s.activeStudents, plainMoney(s.feeCollected), plainMoney(s.feeOutstanding), s.attendancePercent30d ?? '', s.error ?? '']),
      money: [5, 6], num: [4, 7]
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

  const tabMeta: Record<Tab, { label: string; desc: string; icon: JSX.Element }> = {
    franchise: { label: 'All branches', desc: 'Children, fees and attendance per branch', icon: <Building2 size={20} aria-hidden /> },
    fees: { label: 'Fees and dues', desc: 'Collection by class and who still owes', icon: <IndianRupee size={20} aria-hidden /> },
    attendance: { label: 'Attendance', desc: 'By class and by day, and children below the line', icon: <CalendarCheck size={20} aria-hidden /> }
  };

  const monthStart = today.slice(0, 8) + '01';
  const lastMonth = (() => {
    const d = new Date(`${monthStart}T00:00:00`);
    const end = new Date(d.getTime() - 86400000);
    return { from: isoDate(new Date(end.getFullYear(), end.getMonth(), 1)), to: isoDate(end) };
  })();
  const last30 = isoDate(new Date(Date.now() - 29 * 86400000));
  const periods = [
    { id: 'month', label: 'This month', from: monthStart, to: today },
    { id: 'last', label: 'Last month', from: lastMonth.from, to: lastMonth.to },
    { id: '30', label: 'Last 30 days', from: last30, to: today }
  ];

  function pickPeriod(p: { from: string; to: string }) {
    setFrom(p.from);
    setTo(p.to);
  }

  // Re-run attendance when a quick period is picked.
  useEffect(() => {
    if (tab === 'attendance') void run();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [from, to]);

  const shortDay = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
  const att = attendanceReport;
  const attStatus = att && (att.days?.length ?? att.classes.some((c) => c.daysMarked > 0)) ? attendanceStatus(att.overallPercent) : undefined;

  return (
    <div className="layout" style={{ gap: 16 }}>
      {tabs.length > 1 && (
        <div className="report-picker" role="tablist">
          {tabs.map((t) => (
            <button key={t} type="button" role="tab" aria-selected={tab === t} className={`report-pick ${tab === t ? 'on' : ''}`} onClick={() => setTab(t)}>
              <span className="report-pick-icon">{tabMeta[t].icon}</span>
              <span><strong>{tabMeta[t].label}</strong><small>{tabMeta[t].desc}</small></span>
            </button>
          ))}
        </div>
      )}

      <section className="card report-toolbar">
        <div className="report-controls">
          {tab !== 'franchise' && isSuperAdmin && (
            <label className="field">School
              <select value={targetSchool} onChange={(e) => setTargetSchool(e.target.value)}>
                {schools.map((s) => <option key={s.schoolId} value={s.schoolId}>{s.name}</option>)}
              </select>
            </label>
          )}
          {tab === 'fees' && !isSuperAdmin && (
            <label className="field">Session
              <select value={yearId} onChange={(e) => setYearId(e.target.value)}>
                <option value="">Current session</option>
                {years.map((y) => <option key={y.yearId ?? y.id} value={y.yearId ?? y.id}>{y.name}</option>)}
              </select>
            </label>
          )}
          {tab === 'attendance' && (
            <>
              <div className="field">
                <span>Period</span>
                <div className="chips">
                  {periods.map((p) => (
                    <button key={p.id} type="button" className={`chip ${from === p.from && to === p.to ? 'on' : ''}`} onClick={() => pickPeriod(p)}>{p.label}</button>
                  ))}
                </div>
              </div>
              <label className="field">From<input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></label>
              <label className="field">To<input type="date" value={to} min={from} max={today} onChange={(e) => e.target.value && setTo(e.target.value)} /></label>
              <label className="field" style={{ maxWidth: 130 }}>Flag below
                <span className="money-input"><input type="number" min={0} max={100} value={threshold} onChange={(e) => setThreshold(Number(e.target.value))} onBlur={() => void run()} /><span>%</span></span>
              </label>
            </>
          )}
          {tab === 'franchise' && <p className="muted" style={{ margin: 0 }}>Every branch, live from each school’s records.</p>}
        </div>
        <div className="report-export">
          <button type="button" className="secondary" disabled={!hasData || loading} onClick={() => exportCurrent('csv')}><FileSpreadsheet size={16} aria-hidden /> Excel (CSV)</button>
          <button type="button" className="primary" disabled={!hasData || loading} onClick={() => exportCurrent('pdf')}><Download size={16} aria-hidden /> PDF</button>
        </div>
      </section>

      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      {loading && <div className="card muted">Preparing the report…</div>}

      {!loading && tab === 'fees' && feeReport && (
        <>
          <div className="kpi-row">
            <Kpi label={`Due so far · ${feeReport.academicYearName ?? ''}`} icon={<IndianRupee size={18} />} value={inr(feeReport.expected)} sub={currentSchoolName} />
            <Kpi label="Collected" icon={<Wallet size={18} />} value={inr(feeReport.collected)} sub={`${pct(feeReport.collected, feeReport.expected)}% of due`}>
              <Meter value={pct(feeReport.collected, feeReport.expected)} label="Collected share" />
            </Kpi>
            <Kpi label="Still due" icon={<AlertCircle size={18} />} value={<span className="amount-due">{inr(feeReport.outstanding)}</span>} sub={`${feeReport.studentsWithDues} children owe fees`} />
            <Kpi label="Discounts · late fines" icon={<TrendingUp size={18} />} value={inr(feeReport.discounted)} sub={`${inr(feeReport.fines)} in late fines`} />
          </div>
          <ChartCard title="Collection by class" subtitle="Collected and still due, per class"
            legend={<Legend items={[{ name: 'Collected', color: SERIES[0] }, { name: 'Still due', color: SERIES[1] }]} />}>
            <BarList format={inrShort} empty="No fees assigned yet."
              items={[...feeReport.classes].sort(byClassName).map((c) => ({
                key: c.classId, name: c.className, parts: [Number(c.collected), Number(c.outstanding)],
                label: `${pct(c.collected, c.expected)}%`,
                tip: `${c.className}\nCollected ${inr(c.collected)}\nStill due ${inr(c.outstanding)}`
              }))} />
          </ChartCard>
        </>
      )}

      {!loading && tab === 'attendance' && att && (
        <>
          <div className="kpi-row">
            <Kpi label="Attendance" icon={<TrendingUp size={18} />} value={attStatus ? `${att.overallPercent}%` : '—'}
              sub={attStatus ? <span className="status-inline"><StatusIcon status={attStatus} size={14} /> {STATUS_LABEL[attStatus]}</span> : 'No register taken in this period'}>
              {attStatus && <Meter value={att.overallPercent} status={attStatus} label="Attendance" />}
            </Kpi>
            <Kpi label="School days marked" icon={<CalendarCheck size={18} />} value={att.days?.length ?? '—'} sub={`${shortDay(att.from)} – ${shortDay(att.to)}`} />
            <Kpi label="Classes" icon={<Users size={18} />} value={att.classes.length} sub={currentSchoolName} />
            <Kpi label={`Below ${att.threshold}%`} icon={<UserX size={18} />} value={att.lowAttendanceCount ?? att.lowAttendance.length} sub="children to follow up" />
          </div>
          <div className="dash-grid">
            <ChartCard className="span-8" title="Attendance by day" subtitle={`Share of marked children present · dashed line is ${att.threshold}%`}>
              <ColumnChart empty="No register taken in this period." reference={{ value: att.threshold, label: `${att.threshold}%` }}
                items={(att.days ?? []).map((d) => ({ key: d.date, label: shortDay(d.date), value: d.attendancePercent,
                  tip: `${shortDay(d.date)}\n${d.attendancePercent}% present\n${d.present} present · ${d.absent} absent · ${d.leave} leave` }))} />
            </ChartCard>
            <ChartCard className="span-4" title="By class" subtitle="90%+ good · below 75% low">
              <MeterList empty="No classes yet."
                items={[...att.classes].sort(byClassName).map((c) => ({
                  key: c.classId, name: c.className, value: c.daysMarked ? c.attendancePercent : null,
                  status: c.daysMarked ? attendanceStatus(c.attendancePercent) : undefined
                }))} />
            </ChartCard>
          </div>
        </>
      )}

      {!loading && tab === 'franchise' && franchise && (
        <>
          <div className="kpi-row">
            <Kpi label="Branches" icon={<Building2 size={18} />} value={franchise.schools} />
            <Kpi label="Children" icon={<Users size={18} />} value={franchise.activeStudents.toLocaleString('en-IN')} />
            <Kpi label="Fees collected" icon={<Wallet size={18} />} value={inr(franchise.feeCollected)}
              sub={`${pct(franchise.feeCollected, Number(franchise.feeCollected) + Number(franchise.feeOutstanding))}% of due`}>
              <Meter value={pct(franchise.feeCollected, Number(franchise.feeCollected) + Number(franchise.feeOutstanding))} label="Collected share" />
            </Kpi>
            <Kpi label="Fees outstanding" icon={<AlertCircle size={18} />} value={<span className="amount-due">{inr(franchise.feeOutstanding)}</span>} />
          </div>
          <ChartCard title="Fees by branch" subtitle="Collected and still due"
            legend={<Legend items={[{ name: 'Collected', color: SERIES[0] }, { name: 'Still due', color: SERIES[1] }]} />}>
            <BarList format={inrShort}
              items={franchise.rows.map((r) => ({
                key: r.schoolId, name: r.schoolName.replace(/^.*?[–-]\s*/, ''), parts: [Number(r.feeCollected), Number(r.feeOutstanding)],
                tip: `${r.schoolName}\nCollected ${inr(r.feeCollected)}\nStill due ${inr(r.feeOutstanding)}`
              }))} />
          </ChartCard>
        </>
      )}

      {!loading && tables.map((t) => (
        <section key={t.title} className="chart-card">
          <div className="chart-card-head"><div><h3>{t.title}</h3><p>{t.rows.length} row{t.rows.length === 1 ? '' : 's'} · included in the export</p></div></div>
          {t.rows.length === 0 ? (
            <div className="empty-state"><strong>Nothing to show</strong>No records for this selection.</div>
          ) : (
            <div className="table-wrap">
              <table className="module-table">
                <thead><tr>{t.head.map((h, j) => <th key={h} className={t.money?.includes(j) || t.num?.includes(j) ? 'num' : ''}>{h}</th>)}</tr></thead>
                <tbody>
                  {t.rows.map((r, i) => (
                    <tr key={i}>
                      {r.map((cell, j) => {
                        const isMoney = t.money?.includes(j);
                        const isNum = isMoney || t.num?.includes(j);
                        return <td key={j} className={isNum ? 'num nowrap' : j === 0 ? 'strong-cell' : ''}>{isMoney ? inr(Number(cell)) : cell === '' ? '—' : cell}</td>;
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      ))}
    </div>
  );
}
