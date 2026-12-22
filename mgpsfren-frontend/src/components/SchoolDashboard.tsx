import MaskedPhone from './ui/MaskedPhone';
import { ErrorState, SkeletonRows } from './ui/States';
import { useEffect, useState } from 'react';
import { navigate, pathFor } from '../routes';
import { GraduationCap, BriefcaseBusiness, CalendarCheck, Wallet, UserPlus, HandCoins, Megaphone, BarChart3 } from 'lucide-react';
import { fetchAttendanceReport, fetchFeeReport, type AttendanceReport, type FeeReport } from '../api';
import type { TenantSchoolOverview } from '../types';
import { ATTENDANCE_WINDOW_DAYS, LOW_ATTENDANCE_PERCENT, lastDays } from '../metrics';
import {
  BarList, ChartCard, Kpi, Legend, Meter, MeterList, StatusIcon, SERIES, STATUS_LABEL, attendanceStatus, inr, inrShort, pct, byClassName } from './ui/charts';


type Loaded<T> = { data?: T; error?: string };

/** School admin / principal home: headline numbers, fee collection and attendance at a glance. */
export default function SchoolDashboard({ schoolId, counts, onOpen, banner, children }: {
  schoolId: string;
  counts?: TenantSchoolOverview['dashboard'];
  onOpen: (module: string) => void;
  banner?: React.ReactNode;
  children?: React.ReactNode;
}) {
  const [fees, setFees] = useState<Loaded<FeeReport>>({});
  const [attendance, setAttendance] = useState<Loaded<AttendanceReport>>({});

  const [attempt, setAttempt] = useState(0);
  const retry = () => { setFees({}); setAttendance({}); setAttempt((n) => n + 1); };

  useEffect(() => {
    let cancelled = false;
    fetchFeeReport(schoolId)
      .then((data) => !cancelled && setFees({ data }))
      .catch((e) => !cancelled && setFees({ error: e instanceof Error ? e.message : 'Could not load fees' }));
    const win = lastDays(ATTENDANCE_WINDOW_DAYS);
    fetchAttendanceReport(schoolId, win.from, win.to, LOW_ATTENDANCE_PERCENT)
      .then((data) => !cancelled && setAttendance({ data }))
      .catch((e) => !cancelled && setAttendance({ error: e instanceof Error ? e.message : 'Could not load attendance' }));
    return () => { cancelled = true; };
  }, [schoolId, attempt]);

  const f = fees.data;
  const a = attendance.data;
  const feesLoading = !f && !fees.error;
  const attLoading = !a && !attendance.error;
  const collectedPct = f ? pct(f.collected, f.expected) : 0;
  const attPct = a?.overallPercent ?? null;
  const attStatus = attendanceStatus(attPct);
  const classesByFee = [...(f?.classes ?? [])].sort(byClassName);
  const topDues = [...(f?.dues ?? [])].filter((d) => d.outstanding > 0).sort((x, y) => y.outstanding - x.outstanding).slice(0, 6);
  const lowAttendance = [...(a?.lowAttendance ?? [])].sort((x, y) => x.attendancePercent - y.attendancePercent).slice(0, 6);
  const markedClasses = (a?.classes ?? []).filter((c) => c.daysMarked > 0);

  return (
    <div className="layout">
      {banner}
      <div className="quick-actions">
        <button type="button" className="primary small" onClick={() => navigate(pathFor('Fees', 'collect'))}><HandCoins size={16} aria-hidden />Collect fee</button>
        <button type="button" className="secondary small" onClick={() => navigate(pathFor('Student Management', 'new'))}><UserPlus size={16} aria-hidden />New admission</button>
        <button type="button" className="secondary small" onClick={() => navigate(pathFor('Communication', 'board', 'new'))}><Megaphone size={16} aria-hidden />Post a notice</button>
        <button type="button" className="secondary small" onClick={() => onOpen('Reports')}><BarChart3 size={16} aria-hidden />Reports</button>
      </div>

      <div className="kpi-row">
        <Kpi label="Students" icon={<GraduationCap size={17} />} loading={!counts} value={counts ? counts.students.toLocaleString('en-IN') : ''}
          sub={counts ? `${counts.classes} classes` : undefined} />
        <Kpi label="Staff" icon={<BriefcaseBusiness size={17} />} loading={!counts} value={counts ? counts.staff.toLocaleString('en-IN') : ''}
          sub={counts ? `${counts.users} portal logins` : undefined} />
        <Kpi label="Attendance · last 30 days" icon={<CalendarCheck size={17} />} loading={attLoading}
          value={attPct == null ? (attendance.error ? '—' : 'Not marked') : `${attPct}%`}
          sub={attStatus ? <span style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}><StatusIcon status={attStatus} size={14} />{STATUS_LABEL[attStatus]}</span> : attendance.error}>
          {attPct != null && <Meter value={attPct} status={attStatus} label="Attendance, last 30 days" />}
        </Kpi>
        <Kpi label={`Fees collected${f?.academicYearName ? ` · ${f.academicYearName}` : ''}`} icon={<Wallet size={17} />} loading={feesLoading}
          value={f ? inr(f.collected) : '—'}
          sub={f ? `${collectedPct}% of ${inr(f.expected)}` : fees.error}>
          {f && <Meter value={f.collected} max={f.expected || 1} label="Share of fees collected" />}
        </Kpi>
      </div>

      <div className="dash-grid">
        <ChartCard
          className="span-7"
          title="Fee collection by class"
          subtitle={f ? `${inr(f.outstanding)} still due from ${f.studentsWithDues} child${f.studentsWithDues === 1 ? "" : "ren"}` : fees.error ? 'Not available' : 'Loading…'}
          legend={<Legend items={[{ name: 'Collected', color: SERIES[0] }, { name: 'Still due', color: SERIES[1] }]} />}
          actions={<button type="button" className="link-button" onClick={() => onOpen('Fees')}>Open fees</button>}
          table={f ? {
            columns: ['Class', 'Children', 'Expected', 'Collected', 'Still due', 'Collected %'],
            numeric: [false, true, true, true, true, true],
            rows: classesByFee.map((c) => [c.className, c.students, inr(c.expected), inr(c.collected), inr(c.outstanding), `${pct(c.collected, c.expected)}%`])
          } : undefined}
        >
          {fees.error ? <ErrorState message={fees.error} onRetry={retry} /> : <BarList loading={feesLoading}
            empty="No fee plans assigned yet."
            items={classesByFee.map((c) => ({
              key: c.classId, name: c.className, parts: [c.collected, c.outstanding],
              label: `${pct(c.collected, c.expected)}%`,
              tip: `${c.className}\nCollected ${inr(c.collected)}\nStill due ${inr(c.outstanding)}\nExpected ${inr(c.expected)}`
            }))}
          />}
        </ChartCard>

        <ChartCard
          className="span-5"
          title="Attendance by class"
          subtitle="Last 30 days · 90%+ good, below 75% low"
          actions={<button type="button" className="link-button" onClick={() => onOpen('Attendance')}>Open attendance</button>}
          table={a ? {
            columns: ['Class', 'Children', 'Days marked', 'Present', 'Absent', 'Attendance'],
            numeric: [false, true, true, true, true, true],
            rows: a.classes.map((c) => [c.className, c.students, c.daysMarked, c.present, c.absent, c.daysMarked ? `${c.attendancePercent}%` : '—'])
          } : undefined}
        >
          {attendance.error ? <ErrorState message={attendance.error} onRetry={retry} /> : <MeterList loading={attLoading}
            empty="No attendance marked in the last 30 days."
            items={[...(a?.classes ?? [])].sort(byClassName).map((c) => {
              const marked = c.daysMarked > 0;
              return {
                key: c.classId, name: c.className, value: marked ? c.attendancePercent : null,
                status: marked ? attendanceStatus(c.attendancePercent) : undefined,
                tip: marked ? `${c.className}: ${c.attendancePercent}%\n${c.present} present · ${c.absent} absent · ${c.leave} leave\n${c.daysMarked} days marked` : undefined
              };
            })}
          />}
          {a && markedClasses.length > 0 && (
            <p className="muted" style={{ margin: 0, fontSize: '0.8rem' }}>
              School average {a.overallPercent}% across {markedClasses.length} class{markedClasses.length === 1 ? '' : 'es'}.
            </p>
          )}
        </ChartCard>

        <ChartCard className="span-6" title="Highest fee dues" subtitle="Children with the most still due"
          actions={<button type="button" className="link-button" onClick={() => onOpen('Reports')}>All dues</button>}>
          {feesLoading ? <SkeletonRows rows={5} /> : fees.error ? <ErrorState message={fees.error} onRetry={retry} /> : topDues.length === 0 ? <p className="muted" style={{ margin: 0 }}>{f?.individualsHidden ? 'Children’s individual dues are shown to the school’s own office only.' : 'No outstanding fees.'}</p> : (
            <div className="list-rows">
              {topDues.map((d) => (
                <div key={d.studentId}>
                  <div style={{ minWidth: 0 }}>
                    <div>{d.studentName}</div>
                    <div className="sub">{d.className}{d.parentPhone && <> · <MaskedPhone studentId={d.studentId} phone={d.parentPhone} /></>}</div>
                  </div>
                  <span className="row-end">
                    <span className="amount" title={`Paid ${inr(d.paid)} of ${inr(d.totalDue)}`}>{inr(d.outstanding)}</span>
                    <button type="button" className="secondary small" onClick={() => navigate(pathFor('Fees', 'collect'))} aria-label={`Collect fee from ${d.studentName}`}>Collect</button>
                  </span>
                </div>
              ))}
            </div>
          )}
        </ChartCard>

        <ChartCard className="span-6" title="Children below 75% attendance" subtitle="Last 30 days — worth a call to the parents"
          actions={<button type="button" className="link-button" onClick={() => onOpen('Reports')}>Full report</button>}>
          {attLoading ? <SkeletonRows rows={5} /> : attendance.error ? <ErrorState message={attendance.error} onRetry={retry} /> : lowAttendance.length === 0 ? <p className="muted" style={{ margin: 0 }}>{a?.individualsHidden ? `${a.lowAttendanceCount ?? 0} children are below 75%. Names are shown to the school’s own office only.` : 'Every child is at 75% or above.'}</p> : (
            <div className="list-rows">
              {lowAttendance.map((s) => (
                <div key={s.studentId}>
                  <div style={{ minWidth: 0 }}>
                    <div>{s.studentName}</div>
                    <div className="sub">{s.className}{s.parentPhone && <> · <MaskedPhone studentId={s.studentId} phone={s.parentPhone} /></>}</div>
                  </div>
                  <span className="row-end">
                  <span className="amount" style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}>
                    <StatusIcon status={attendanceStatus(s.attendancePercent)} size={14} />{s.attendancePercent}%
                  </span>
                  <button type="button" className="secondary small" onClick={() => navigate(pathFor('Student Management', s.studentId))} aria-label={`Open ${s.studentName}’s record`}>Open</button>
                  </span>
                </div>
              ))}
            </div>
          )}
        </ChartCard>
      </div>

      {f && (f.discounted > 0 || f.fines > 0) && (
        <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
          This session: {inr(f.discounted)} in discounts and {inr(f.fines)} in late fees.
        </p>
      )}

      {children}
    </div>
  );
}
