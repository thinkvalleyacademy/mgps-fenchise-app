import { useEffect, useMemo, useState } from 'react';
import { calendarApi, fetchCollectionsReport, fetchVisibleClasses, type CollectionsReport } from '../api';
import { useRouteTab } from '../routes';
import { jsPDF } from 'jspdf';
import autoTable from 'jspdf-autotable';
import { printAccentRgb, printTableHeadStyles } from '../theme';
import {
  fetchAcademicYears,
  fetchAttendanceReport,
  fetchFeeReport,
  fetchFranchiseReport,
  fetchPeopleReport,
  type PeopleReport,
  branchAccessApi,
  type AttendanceReport,
  type FeeReport,
  type FranchiseReport
} from '../api';
import type { SchoolSummary } from '../types';
import { AlertCircle, ArrowDown, ArrowUp, Building2, CalendarCheck, Download, FileSpreadsheet, IndianRupee, Printer, Receipt, Target, TrendingUp, UserPlus, Users, UserX, Wallet } from 'lucide-react';
import { BarList, ChartCard, ColumnChart, Kpi, Legend, Meter, MeterList, SERIES, StatusIcon, STATUS_LABEL, attendanceStatus, byClassName, inr, inrShort, pct } from './ui/charts';

type Tab = 'franchise' | 'fees' | 'collections' | 'attendance' | 'people';
/** `money` marks columns shown as ₹ on screen (exports keep plain numbers); `num` right-aligns. */
type Table = { id: string; title: string; head: string[]; rows: (string | number)[][]; money?: number[]; num?: number[] };
type Sort = { col: number; desc: boolean };
/** Matches ReportDtos.AttendanceReport.STREAK_DAYS on the server. */
const STREAK_DAYS = 3;
/** Long tables show this many rows until opened; print and exports always carry every row. */
const ROW_LIMIT = 15;

/** Numbers sort as numbers, blanks last, the rest by name. */
function sortRows(rows: (string | number)[][], sort?: Sort): (string | number)[][] {
  if (!sort) return rows;
  const value = (c: string | number) => (c === '' || c == null ? null : typeof c === 'number' ? c : /^-?\d+(\.\d+)?$/.test(c) ? Number(c) : c);
  return [...rows].sort((ra, rb) => {
    const a = value(ra[sort.col]);
    const b = value(rb[sort.col]);
    if (a === null || b === null) return a === null ? (b === null ? 0 : 1) : -1;
    const d = typeof a === 'number' && typeof b === 'number' ? a - b : String(a).localeCompare(String(b), 'en-IN', { numeric: true });
    return sort.desc ? -d : d;
  });
}

function readTarget(key: string, fallback: number): number {
  const v = Number(localStorage.getItem(key));
  return Number.isFinite(v) && v > 0 && v <= 100 ? v : fallback;
}

function isoDate(d: Date): string {
  const offset = d.getTimezoneOffset() * 60000;
  return new Date(d.getTime() - offset).toISOString().slice(0, 10);
}

function money(value: number | null | undefined): string {
  return `₹${Number(value ?? 0).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;
}

function monthName(ym: string) {
  return new Date(`${ym}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'short', year: 'numeric' });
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

export default function ReportsModule({ role, schoolId, schools, schoolName, myBranches = false }: {
  role: string;
  /** Runs more than one branch (#63): adds the "My branches" comparison. */
  myBranches?: boolean;
  schoolId?: string | null;
  schools: SchoolSummary[];
  schoolName?: string;
}) {
  const isSuperAdmin = role === 'SUPER_ADMIN';
  const tabs = useMemo<Tab[]>(() => {
    if (isSuperAdmin) return ['franchise', 'fees', 'collections', 'attendance', 'people'];
    if (role === 'ACCOUNTANT') return ['fees', 'collections'];
    return myBranches ? ['fees', 'collections', 'attendance', 'people', 'franchise'] : ['fees', 'collections', 'attendance', 'people'];
  }, [isSuperAdmin, role, myBranches]);
  const branchesLabel = isSuperAdmin ? 'All branches' : 'My branches';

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
  const [collections, setCollections] = useState<CollectionsReport | null>(null);
  const [people, setPeople] = useState<PeopleReport | null>(null);
  const [classes, setClasses] = useState<{ id: string; name: string }[]>([]);
  const [classId, setClassId] = useState('');
  const [terms, setTerms] = useState<{ title: string; startDate: string; endDate: string }[]>([]);
  const [sorts, setSorts] = useState<Record<string, Sort>>({});
  const [expanded, setExpanded] = useState<Record<string, boolean>>({});
  const [collectTarget, setCollectTarget] = useState(() => readTarget('mgps-target-collect', 90));
  const [attendTarget, setAttendTarget] = useState(() => readTarget('mgps-target-attend', 90));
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

  // Classes for the class filter, and terms from the school calendar for the period presets.
  useEffect(() => {
    setClassId('');
    if (!targetSchool) { setClasses([]); setTerms([]); return; }
    fetchVisibleClasses(targetSchool)
      .then((list) => setClasses(list.map((c: any) => ({ id: c.classId ?? c.id, name: c.name ?? c.className })).filter((c) => c.id)
        .sort((a, b) => byClassName({ className: a.name }, { className: b.name }))))
      .catch(() => setClasses([]));
    // The calendar answers at most about a year at a time: enough for this term and the one before.
    const now = Date.now();
    calendarApi.range(targetSchool, isoDate(new Date(now - 300 * 86400000)), isoDate(new Date(now + 60 * 86400000)))
      .then((v) => setTerms(v.events.filter((e) => e.kind === 'TERM').map((e) => ({ title: e.title, startDate: e.startDate, endDate: e.endDate }))))
      .catch(() => setTerms([]));
  }, [targetSchool]);

  useEffect(() => { localStorage.setItem('mgps-target-collect', String(collectTarget)); }, [collectTarget]);
  useEffect(() => { localStorage.setItem('mgps-target-attend', String(attendTarget)); }, [attendTarget]);

  const currentSchoolName = isSuperAdmin
    ? schools.find((s) => s.schoolId === targetSchool)?.name ?? 'School'
    : schoolName ?? 'School';

  async function run() {
    setError(null);
    setLoading(true);
    try {
      if (tab === 'franchise') {
        setFranchise(isSuperAdmin ? await fetchFranchiseReport(from, to) : await branchAccessApi.report(from, to));
      } else if (!targetSchool) {
        setError('Pick a school first.');
      } else if (tab === 'fees') {
        setFeeReport(await fetchFeeReport(targetSchool, yearId || undefined, classId || undefined));
      } else if (tab === 'collections') {
        setCollections(await fetchCollectionsReport(targetSchool, from, to, classId || undefined));
      } else if (tab === 'people') {
        setPeople(await fetchPeopleReport(targetSchool, from, to));
      } else {
        setAttendanceReport(await fetchAttendanceReport(targetSchool, from, to, threshold, classId || undefined));
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not generate the report');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void run();
    // from/to only change on the dated tabs, whose controls show them.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, targetSchool, yearId, classId, from, to]);

  function peopleTables(r: PeopleReport): Table[] {
    const LEAVE: Record<string, string> = { SICK: 'Sick', CASUAL: 'Casual', EARNED: 'Earned', UNPAID: 'Unpaid', OTHER: 'Other' };
    return [
      { id: 'ppl-class', title: 'Children by class', head: ['Class', 'Children', 'Boys', 'Girls', 'Joined in period', 'Left in period'],
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.children, c.boys, c.girls, c.joined, c.left]), num: [1, 2, 3, 4, 5] },
      { id: 'ppl-month', title: 'Month by month', head: ['Month', 'Enquiries', 'Admitted', 'Left'],
        rows: r.months.map((m) => [monthName(m.month), m.enquiries, m.admitted, m.left]), num: [1, 2, 3] },
      { id: 'ppl-source', title: 'Where enquiries came from', head: ['Source', 'Enquiries', 'Admitted', 'Conversion'],
        rows: r.sources.map((x) => [x.source, x.enquiries, x.admitted, x.enquiries ? `${Math.round((x.admitted / x.enquiries) * 100)}%` : '']), num: [1, 2] },
      ...(Object.keys(r.lostReasons).length ? [{ id: 'ppl-lost', title: 'Why families did not join', head: ['Reason', 'Enquiries'],
        rows: Object.entries(r.lostReasons).sort((a, b) => b[1] - a[1]), num: [1] }] : []),
      ...(r.staffRows.length ? [{ id: 'ppl-staff', title: 'Staff attendance and leave', head: ['Staff', 'Role', 'Present', 'Half day', 'Absent', 'On leave', 'Leave approved (days)'],
        rows: r.staffRows.map((x) => [x.name, x.designation ?? '', x.present, x.halfDay, x.absent, x.onLeave, x.leaveDaysApproved]), num: [2, 3, 4, 5, 6] }] : []),
      ...(Object.keys(r.leaveDaysByType).length ? [{ id: 'ppl-leave', title: 'Staff leave by type (days)', head: ['Type', 'Days'],
        rows: Object.entries(r.leaveDaysByType).map(([k, v]) => [LEAVE[k] ?? k, v]), num: [1] }] : [])
    ];
  }

  function feeTables(r: FeeReport): Table[] {
    return [
      {
        id: 'fee-class',
        title: 'Class-wise collection',
        head: ['Class', 'Children', 'Due till date', 'Collected', 'Discount', 'Late fees', 'Still due'],
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.students, plainMoney(c.expected), plainMoney(c.collected), plainMoney(c.discounted), plainMoney(c.fines), plainMoney(c.outstanding)]),
        money: [2, 3, 4, 5, 6], num: [1]
      },
      ...(r.individualsHidden ? [] : [{
        id: 'fee-dues',
        title: `Students with dues (${r.dues.length})`,
        head: ['Child', 'Adm. no', 'Class', 'Parent', 'Phone', 'Due', 'Paid', 'Late fee', 'Still due', 'Oldest due'],
        rows: r.dues.map((d) => [d.studentName, d.admissionNumber ?? '', d.className, d.parentName ?? '', d.parentPhone ?? '', plainMoney(d.totalDue), plainMoney(d.paid), plainMoney(d.fine), plainMoney(d.outstanding), d.oldestDueDate ?? '']),
        money: [5, 6, 7, 8]
      }])
    ];
  }

  function attendanceTables(r: AttendanceReport): Table[] {
    return [
      {
        id: 'att-class',
        title: 'Class-wise attendance',
        head: ['Class', 'Students', 'Days marked', 'Present', 'Absent', 'Leave', 'Attendance %'],
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.students, c.daysMarked, c.present, c.absent, c.leave, c.attendancePercent]),
        num: [1, 2, 3, 4, 5, 6]
      },
      ...(r.individualsHidden ? [] : [{
        id: 'att-streak',
        title: `Absent ${STREAK_DAYS}+ school days in a row (${(r.absentStreaks ?? []).length})`,
        head: ['Child', 'Adm. no', 'Class', 'Parent phone', 'Longest run', 'Absent now', 'Absent', 'Attendance %'],
        rows: (r.absentStreaks ?? []).map((s) => [s.studentName, s.admissionNumber ?? '', s.className, s.parentPhone ?? '', s.longestAbsentStreak ?? 0, s.currentAbsentStreak ? `${s.currentAbsentStreak} days` : '', s.absent, s.attendancePercent]),
        num: [4, 6, 7]
      }, {
        id: 'att-low',
        title: `Below ${r.threshold}% (${r.lowAttendance.length})`,
        head: ['Child', 'Adm. no', 'Class', 'Parent phone', 'Present', 'Absent', 'Leave', 'Longest run', 'Attendance %'],
        rows: r.lowAttendance.map((s) => [s.studentName, s.admissionNumber ?? '', s.className, s.parentPhone ?? '', s.present, s.absent, s.leave, s.longestAbsentStreak ?? 0, s.attendancePercent]),
        num: [4, 5, 6, 7, 8]
      }])
    ];
  }

  function collectionTables(r: CollectionsReport): Table[] {
    return [
      {
        id: 'col-day', title: 'Received by day', head: ['Date', 'Payments', 'Amount'],
        rows: r.days.map((d) => [d.date, d.payments, plainMoney(d.amount)]), money: [2], num: [1]
      },
      {
        id: 'col-mode', title: 'By payment mode', head: ['Mode', 'Payments', 'Amount'],
        rows: r.modes.map((m) => [m.mode, m.payments, plainMoney(m.amount)]), money: [2], num: [1]
      },
      {
        id: 'col-class', title: 'By class', head: ['Class', 'Children paid', 'Payments', 'Amount'],
        rows: [...r.classes].sort(byClassName).map((c) => [c.className, c.children, c.payments, plainMoney(c.amount)]), money: [3], num: [1, 2]
      },
      ...(r.individualsHidden ? [] : [{
        id: 'col-receipts', title: `Receipts (${r.rows.length})`,
        head: ['Date', 'Receipt', 'Student', 'Adm. no', 'Class', 'Fee', 'Mode', 'Txn / ref', 'Amount'],
        rows: r.rows.map((p) => [p.paidAt.slice(0, 10), p.receiptNumber ?? '', p.studentName, p.admissionNumber ?? '', p.className ?? '', p.feeName ?? '', p.mode, p.transactionId ?? '', plainMoney(p.amount)]),
        money: [8]
      }])
    ];
  }

  function franchiseTables(r: FranchiseReport): Table[] {
    return [{
      id: 'fr-schools',
      title: 'Branches',
      head: ['Branch', 'Status', 'Children', 'Received in period', 'Fees collected', 'Fees outstanding', 'Collected %', 'Attendance %', 'On target', 'Note'],
      rows: r.rows.map((s) => {
        const share = collectedShare(s.feeCollected, s.feeOutstanding);
        return [s.city || s.schoolName.replace(/^.*?[–-]\s*/, ''), s.status ?? '', s.activeStudents, plainMoney(s.collectedInRange ?? 0), plainMoney(s.feeCollected), plainMoney(s.feeOutstanding),
          share, s.attendancePercent30d ?? '', s.error ? '' : onTarget(share, s.attendancePercent30d), s.error ?? ''];
      }),
      money: [3, 4, 5], num: [2, 6, 7]
    }];
  }

  function collectedShare(collected: number, outstanding: number): number {
    return pct(Number(collected), Number(collected) + Number(outstanding));
  }

  function onTarget(share: number, attendance?: number | null): string {
    const misses = [share < collectTarget ? 'fees' : '', attendance != null && attendance < attendTarget ? 'attendance' : ''].filter(Boolean);
    return misses.length ? `Below on ${misses.join(' and ')}` : 'Yes';
  }

  function exportCurrent(kind: 'csv' | 'pdf') {
    const slug = currentSchoolName.toLowerCase().replace(/[^a-z0-9]+/g, '-');
    const tables = shownTables;
    const cls = className ? ` · ${className}` : '';
    const clsSlug = className ? `-${className.toLowerCase().replace(/[^a-z0-9]+/g, '-')}` : '';
    if (tab === 'fees' && feeReport) {
      const name = `fees-${slug}${clsSlug}-${feeReport.academicYearName ?? 'year'}`;
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: fee collection and dues`, `Academic year ${feeReport.academicYearName ?? '-'}${cls} · generated ${today}`, tables);
    } else if (tab === 'collections' && collections) {
      const name = `collections-${slug}${clsSlug}-${collections.from}-to-${collections.to}`;
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: fees received`, `${collections.from} to ${collections.to}${cls} · ${money(collections.total)} in ${collections.payments} payments`, tables);
    } else if (tab === 'attendance' && attendanceReport) {
      const name = `attendance-${slug}${clsSlug}-${attendanceReport.from}-to-${attendanceReport.to}`;
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: attendance`, `${attendanceReport.from} to ${attendanceReport.to}${cls} · overall ${attendanceReport.overallPercent}%`, tables);
    } else if (tab === 'people' && people) {
      const name = `people-${slug}-${people.from}-to-${people.to}`;
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, `${currentSchoolName}: admissions, children and staff`, `${people.from} to ${people.to} · ${people.children} children · ${people.enquiries} enquiries · ${people.staff} staff`, tables);
    } else if (tab === 'franchise' && franchise) {
      const name = `franchise-${franchise.from ?? from}-to-${franchise.to ?? to}`;
      kind === 'csv' ? exportCsv(name, tables)
        : exportPdf(name, branchesLabel, `${franchise.from ?? from} to ${franchise.to ?? to} · ${franchise.schools} branches · ${franchise.activeStudents} children · targets: fees ${collectTarget}%, attendance ${attendTarget}%`, tables);
    }
  }

  const hasData = (tab === 'fees' && feeReport) || (tab === 'collections' && collections) || (tab === 'attendance' && attendanceReport) || (tab === 'people' && people) || (tab === 'franchise' && franchise);
  const tables: Table[] = tab === 'fees' && feeReport ? feeTables(feeReport)
    : tab === 'collections' && collections ? collectionTables(collections)
    : tab === 'attendance' && attendanceReport ? attendanceTables(attendanceReport)
    : tab === 'people' && people ? peopleTables(people)
    : tab === 'franchise' && franchise ? franchiseTables(franchise) : [];
  // Exports and print follow the order shown on screen.
  const shownTables = tables.map((t) => ({ ...t, rows: sortRows(t.rows, sorts[t.id]) }));
  const className = classes.find((c) => c.id === classId)?.name ?? '';

  function toggleSort(id: string, col: number) {
    setSorts((prev) => {
      const cur = prev[id];
      // First click: numbers high to low, text A to Z. Third click goes back to the report's own order.
      const numeric = tables.find((t) => t.id === id)?.money?.includes(col) || tables.find((t) => t.id === id)?.num?.includes(col);
      const next = !cur || cur.col !== col ? { col, desc: !!numeric } : cur.desc === !!numeric ? { col, desc: !cur.desc } : undefined;
      const copy = { ...prev };
      if (next) copy[id] = next; else delete copy[id];
      return copy;
    });
  }

  const tabMeta: Record<Tab, { label: string; desc: string; icon: JSX.Element }> = {
    franchise: { label: branchesLabel, desc: 'Children, fees and attendance per branch', icon: <Building2 size={20} aria-hidden /> },
    fees: { label: 'Fees and dues', desc: 'Collection by class and who still owes', icon: <IndianRupee size={20} aria-hidden /> },
    collections: { label: 'Fees received', desc: 'Payments in any period, by day, mode and class', icon: <Receipt size={20} aria-hidden /> },
    attendance: { label: 'Attendance', desc: 'By class and by day, and children below the line', icon: <CalendarCheck size={20} aria-hidden /> },
    people: { label: 'Admissions and staff', desc: 'Enquiries to admissions, class strength, staff presence and leave', icon: <UserPlus size={20} aria-hidden /> }
  };

  const monthStart = today.slice(0, 8) + '01';
  const lastMonth = (() => {
    const d = new Date(`${monthStart}T00:00:00`);
    const end = new Date(d.getTime() - 86400000);
    return { from: isoDate(new Date(end.getFullYear(), end.getMonth(), 1)), to: isoDate(end) };
  })();
  const last30 = isoDate(new Date(Date.now() - 29 * 86400000));
  const term = terms.find((t) => t.startDate <= today && t.endDate >= today)
    ?? [...terms].filter((t) => t.endDate < today).sort((a, b) => b.endDate.localeCompare(a.endDate))[0];
  const session = years.find((y) => y.isActive) ?? years.find((y) => y.startDate <= today && y.endDate >= today);
  const periods = [
    { id: 'month', label: 'This month', from: monthStart, to: today },
    { id: 'last', label: 'Last month', from: lastMonth.from, to: lastMonth.to },
    { id: '30', label: 'Last 30 days', from: last30, to: today },
    ...(term ? [{ id: 'term', label: term.endDate < today ? term.title : `This term (${term.title})`, from: term.startDate, to: term.endDate < today ? term.endDate : today }] : []),
    ...(session?.startDate && session.startDate <= today ? [{ id: 'session', label: 'Session so far', from: session.startDate, to: today }] : [])
  ];

  function pickPeriod(p: { from: string; to: string }) {
    setFrom(p.from);
    setTo(p.to);
  }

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
          {tab !== 'franchise' && tab !== 'people' && classes.length > 0 && (
            <label className="field">Class
              <select value={classId} onChange={(e) => setClassId(e.target.value)}>
                <option value="">All classes</option>
                {classes.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </label>
          )}
          {tab !== 'fees' && (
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
              {tab === 'attendance' && (
                <label className="field" style={{ maxWidth: 130 }}>Flag below
                  <span className="money-input"><input type="number" min={0} max={100} value={threshold} onChange={(e) => setThreshold(Number(e.target.value))} onBlur={() => void run()} /><span>%</span></span>
                </label>
              )}
              {tab === 'franchise' && (
                <>
                  <label className="field" style={{ maxWidth: 140 }}>Fees target
                    <span className="money-input"><input type="number" min={1} max={100} value={collectTarget} onChange={(e) => setCollectTarget(Math.min(100, Math.max(1, Number(e.target.value) || 1)))} /><span>%</span></span>
                  </label>
                  <label className="field" style={{ maxWidth: 160 }}>Attendance target
                    <span className="money-input"><input type="number" min={1} max={100} value={attendTarget} onChange={(e) => setAttendTarget(Math.min(100, Math.max(1, Number(e.target.value) || 1)))} /><span>%</span></span>
                  </label>
                </>
              )}
            </>
          )}
        </div>
        <div className="report-export">
          <button type="button" className="secondary" disabled={!hasData || loading} onClick={() => window.print()}><Printer size={16} aria-hidden /> Print</button>
          <button type="button" className="secondary" disabled={!hasData || loading} onClick={() => exportCurrent('csv')}><FileSpreadsheet size={16} aria-hidden /> Excel (CSV)</button>
          <button type="button" className="primary" disabled={!hasData || loading} onClick={() => exportCurrent('pdf')}><Download size={16} aria-hidden /> PDF</button>
        </div>
      </section>

      <div className="print-only report-print-head">
        <strong>{tab === 'franchise' ? branchesLabel : currentSchoolName} · {tabMeta[tab].label}</strong>
        <span>{tab === 'fees' ? `Session ${feeReport?.academicYearName ?? ''}` : `${from} to ${to}`}{className ? ` · ${className}` : ''} · printed {today}</span>
      </div>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      {loading && <div className="card muted">Preparing the report…</div>}

      {!loading && tab === 'fees' && feeReport && (
        <>
          <div className="kpi-row">
            <Kpi label={`Due so far · ${feeReport.academicYearName ?? ''}`} icon={<IndianRupee size={18} />} value={inr(feeReport.expected)} sub={currentSchoolName} />
            <Kpi label="Collected" icon={<Wallet size={18} />} value={inr(feeReport.collected)} sub={`${pct(feeReport.collected, feeReport.expected)}% of due`}>
              <Meter value={pct(feeReport.collected, feeReport.expected)} label="Collected share" />
            </Kpi>
            <Kpi label="Still due" icon={<AlertCircle size={18} />} value={<span className="amount-due">{inr(feeReport.outstanding)}</span>} sub={`${feeReport.studentsWithDues} children have fees due`} />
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
            <Kpi label={`Absent ${STREAK_DAYS}+ days running`} icon={<Users size={18} />} value={att.absentStreakCount ?? (att.absentStreaks ?? []).length}
              sub={(att.absentStreaks ?? []).some((s) => s.currentAbsentStreak) ? `${(att.absentStreaks ?? []).filter((s) => s.currentAbsentStreak).length} still absent — call home` : 'longest runs in the period'} />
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

      {!loading && tab === 'people' && people && (
        <>
          <div className="kpi-row">
            <Kpi label="Children" icon={<Users size={18} />} value={people.children} sub={`${people.boys} boys · ${people.girls} girls`} />
            <Kpi label="Joined / left" icon={<UserPlus size={18} />} value={`${people.joined} / ${people.left}`} sub={`${shortDay(people.from)} – ${shortDay(people.to)}`} />
            <Kpi label="Enquiries" icon={<Target size={18} />} value={people.enquiries}
              sub={people.enquiries ? `${people.enquiriesAdmitted} admitted · ${people.conversionPercent}% conversion` : 'None in this period'} />
            <Kpi label="Staff present" icon={<CalendarCheck size={18} />} value={people.staffDaysMarked ? `${people.staffPresencePercent}%` : '—'}
              sub={`${people.staffActive} active staff${people.pendingLeave ? ` · ${people.pendingLeave} leave to decide` : ''}`} />
          </div>
          <div className="dash-grid">
            <ChartCard className="span-8" title="Enquiries and admissions by month" subtitle="Enquiries received, children admitted and children who left"
              table={{ columns: ['Month', 'Enquiries', 'Admitted', 'Left'], numeric: [false, true, true, true], rows: people.months.map((m) => [monthName(m.month), m.enquiries, m.admitted, m.left]) }}>
              <BarList empty="Nothing in this period."
                items={people.months.map((m) => ({ key: m.month, name: monthName(m.month), parts: [m.admitted, m.left], label: `${m.enquiries} enq.`,
                  tip: `${monthName(m.month)}\n${m.enquiries} enquiries · ${m.admitted} admitted · ${m.left} left` }))} />
              <Legend items={[{ name: 'Admitted', color: SERIES[0] }, { name: 'Left', color: SERIES[1] }]} />
            </ChartCard>
            <ChartCard className="span-4" title="Enquiry pipeline" subtitle="Where this period's enquiries stand now">
              <BarList empty="No enquiries in this period."
                items={people.stages.map((st) => ({ key: st.stage, name: st.label, parts: [st.count], tip: `${st.label}: ${st.count}` }))} />
            </ChartCard>
          </div>
          {people.staffRows.length === 0 && people.staff > 0 && <p className="muted" style={{ margin: 0 }}>Staff names are shown to the school’s own office only.</p>}
        </>
      )}

      {!loading && tab === 'collections' && collections && (
        <>
          <div className="kpi-row">
            <Kpi label="Received" icon={<Wallet size={18} />} value={inr(collections.total)} sub={`${shortDay(collections.from)} – ${shortDay(collections.to)}`} />
            <Kpi label="Payments" icon={<Receipt size={18} />} value={collections.payments} sub={`${collections.children} children`} />
            <Kpi label="Average payment" icon={<IndianRupee size={18} />} value={collections.payments ? inr(Number(collections.total) / collections.payments) : '—'} />
            <Kpi label="Busiest day" icon={<CalendarCheck size={18} />}
              value={collections.days.length ? shortDay([...collections.days].sort((a, b) => Number(b.amount) - Number(a.amount))[0].date) : '—'}
              sub={collections.days.length ? inr([...collections.days].sort((a, b) => Number(b.amount) - Number(a.amount))[0].amount) : 'no payments in this period'} />
          </div>
          <div className="dash-grid">
            <ChartCard className="span-8" title="Received by day" subtitle="Total fees received each day">
              <ColumnChart empty="No payments in this period." unit="" color={SERIES[0]}
                max={Math.max(1, ...collections.days.map((d) => Number(d.amount)))}
                items={collections.days.map((d) => ({ key: d.date, label: shortDay(d.date), value: Number(d.amount),
                  tip: `${shortDay(d.date)}\n${inr(d.amount)}\n${d.payments} payment${d.payments === 1 ? '' : 's'}` }))} />
            </ChartCard>
            <ChartCard className="span-4" title="By payment mode" subtitle="Share of the amount received">
              <BarList format={inrShort} empty="No payments in this period."
                items={collections.modes.map((m) => ({ key: m.mode, name: m.mode, parts: [Number(m.amount)], label: `${pct(m.amount, collections.total)}%`,
                  tip: `${m.mode}\n${inr(m.amount)} · ${m.payments} payments` }))} />
            </ChartCard>
          </div>
        </>
      )}

      {!loading && tab === 'franchise' && franchise && (
        <>
          <div className="kpi-row">
            <Kpi label="Branches on target" icon={<Target size={18} />}
              value={`${franchise.rows.filter((r) => !r.error && onTarget(collectedShare(r.feeCollected, r.feeOutstanding), r.attendancePercent30d) === 'Yes').length} of ${franchise.schools}`}
              sub={`fees ${collectTarget}% · attendance ${attendTarget}%`} />
            <Kpi label="Received in period" icon={<Receipt size={18} />} value={inr(franchise.collectedInRange ?? 0)}
              sub={`${shortDay(franchise.from ?? from)} – ${shortDay(franchise.to ?? to)}`} />
            <Kpi label="Fees collected this session" icon={<Wallet size={18} />} value={inr(franchise.feeCollected)}
              sub={`${collectedShare(franchise.feeCollected, franchise.feeOutstanding)}% of due · target ${collectTarget}%`}>
              <Meter value={collectedShare(franchise.feeCollected, franchise.feeOutstanding)} label="Collected share" />
            </Kpi>
            <Kpi label="Fees outstanding" icon={<AlertCircle size={18} />} value={<span className="amount-due">{inr(franchise.feeOutstanding)}</span>}
              sub={`${franchise.activeStudents.toLocaleString('en-IN')} children · ${franchise.schools} branches`} />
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

      {!loading && shownTables.map((t) => (
        <section key={t.title} className="chart-card">
          <div className="chart-card-head"><div><h3>{t.title}</h3><p>{t.rows.length} row{t.rows.length === 1 ? '' : 's'} · click a heading to sort · exported in this order</p></div></div>
          {t.rows.length === 0 ? (
            <div className="empty-state"><strong>Nothing to show</strong>No records for this selection.</div>
          ) : (
            <div className="table-wrap">
              <table className="module-table">
                <thead><tr>{t.head.map((h, j) => {
                  const sort = sorts[t.id];
                  const on = sort?.col === j;
                  return (
                    <th key={h} className={t.money?.includes(j) || t.num?.includes(j) ? 'num' : ''} aria-sort={on ? (sort.desc ? 'descending' : 'ascending') : 'none'}>
                      <button type="button" className={`th-sort ${on ? 'on' : ''}`} onClick={() => toggleSort(t.id, j)} title={`Sort by ${h}`}>
                        {h}{on && (sort.desc ? <ArrowDown size={12} aria-hidden /> : <ArrowUp size={12} aria-hidden />)}
                      </button>
                    </th>
                  );
                })}</tr></thead>
                <tbody>
                  {t.rows.map((r, i) => (
                    <tr key={i} className={i >= ROW_LIMIT && !expanded[t.id] ? 'row-more' : undefined}>
                      {r.map((cell, j) => {
                        const isMoney = t.money?.includes(j);
                        const isNum = isMoney || t.num?.includes(j);
                        return <td key={j} className={isNum ? 'num nowrap' : j === 0 ? 'strong-cell' : ''}>{isMoney ? inr(Number(cell)) : cell === '' ? '—' : cell}</td>;
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
              {t.rows.length > ROW_LIMIT && (
                <button type="button" className="link-button table-more" onClick={() => setExpanded((e) => ({ ...e, [t.id]: !e[t.id] }))}>
                  {expanded[t.id] ? `Show the first ${ROW_LIMIT}` : `Show all ${t.rows.length} rows`}
                </button>
              )}
            </div>
          )}
        </section>
      ))}
    </div>
  );
}
