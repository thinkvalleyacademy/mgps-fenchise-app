import MaskedPhone from '../ui/MaskedPhone';
import { useEffect, useState } from 'react';
import { CalendarCheck, CalendarDays, UserX, TrendingUp } from 'lucide-react';
import { fetchAttendanceReport, type AttendanceReport } from '../../api';
import {
  ChartCard, ColumnChart, Kpi, Meter, MeterList, StatusIcon, STATUS_LABEL, attendanceStatus, byClassName
} from '../ui/charts';
import { todayIso } from './AttendanceRegister';
import { ErrorState, SkeletonRows } from '../ui/States';

const RANGES = [
  { days: 7, label: 'Last 7 days' },
  { days: 30, label: 'Last 30 days' },
  { days: 90, label: 'Last 3 months' }
];
const THRESHOLD = 75;

function daysAgo(n: number): string {
  const d = new Date();
  d.setDate(d.getDate() - n);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
const shortDate = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
const weekday = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });

/** How attendance is going: the daily trend, each class, and the children who need a call home. */
export default function AttendanceOverview({ schoolId, onOpenRegister }: { schoolId: string; onOpenRegister?: () => void }) {
  const [range, setRange] = useState(() => Number(sessionStorage.getItem('mgps-att-range')) || 30);
  const [report, setReport] = useState<AttendanceReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => { sessionStorage.setItem('mgps-att-range', String(range)); }, [range]);

  useEffect(() => {
    setReport(null);
    setError(null);
    fetchAttendanceReport(schoolId, daysAgo(range - 1), todayIso(), THRESHOLD)
      .then(setReport)
      .catch((e) => setError(e.message || 'Could not load attendance.'));
  }, [schoolId, range, attempt]);
  const retry = () => setAttempt((n) => n + 1);

  const days = report?.days ?? [];
  const latest = days[days.length - 1];
  const classes = [...(report?.classes ?? [])].filter((c) => c.students > 0).sort(byClassName);
  const overall = report?.overallPercent;
  const st = days.length ? attendanceStatus(overall) : undefined;
  const loading = !report && !error;

  return (
    <div className="layout" style={{ gap: 16 }}>
      <div className="chips" role="group" aria-label="Period">
        {RANGES.map((r) => (
          <button key={r.days} type="button" className={`chip ${range === r.days ? 'on' : ''}`} onClick={() => setRange(r.days)}>{r.label}</button>
        ))}
      </div>

      {error && <ErrorState message={error} onRetry={retry} />}

      <div className="kpi-row">
        <Kpi label="Attendance" icon={<TrendingUp size={18} />} loading={loading} value={days.length ? `${overall}%` : '—'}
          sub={st ? <span className="status-inline"><StatusIcon status={st} size={14} /> {STATUS_LABEL[st]}</span> : 'No register taken yet'}>
          {days.length > 0 && <Meter value={overall ?? 0} status={st} label="Attendance" />}
        </Kpi>
        <Kpi label="Latest day" icon={<CalendarCheck size={18} />} value={latest ? `${latest.attendancePercent}%` : '—'}
          sub={latest ? `${weekday(latest.date)} · ${latest.present} present, ${latest.absent} absent` : 'Nothing marked in this period'} />
        <Kpi label="School days marked" icon={<CalendarDays size={18} />} loading={loading} value={days.length}
          sub={`${RANGES.find((r) => r.days === range)?.label.toLowerCase()}`} />
        <Kpi label={`Below ${THRESHOLD}%`} icon={<UserX size={18} />} loading={loading} value={report?.lowAttendanceCount ?? report?.lowAttendance.length ?? 0}
          sub={(report?.lowAttendanceCount ?? report?.lowAttendance.length) ? 'children need a call home' : 'Everyone is above the line'} />
      </div>

      <div className="dash-grid">
        <ChartCard className="span-8" title="Attendance by day" subtitle={`Share of marked children who were present · dashed line is ${THRESHOLD}%`}
          table={{
            columns: ['Day', 'Present', 'Absent', 'Leave', 'Attendance'],
            numeric: [false, true, true, true, true],
            rows: days.map((d) => [weekday(d.date), d.present, d.absent, d.leave, `${d.attendancePercent}%`])
          }}>
          <ColumnChart loading={loading} empty={error ? 'Not available.' : 'No register taken in this period.'}
            reference={{ value: THRESHOLD, label: `${THRESHOLD}%` }}
            items={days.map((d) => ({
              key: d.date, label: shortDate(d.date), value: d.attendancePercent,
              tip: `${weekday(d.date)}\n${d.attendancePercent}% present\n${d.present} present · ${d.absent} absent · ${d.leave} leave`
            }))} />
        </ChartCard>

        <ChartCard className="span-4" title="By class" subtitle="90%+ good · below 75% low"
          table={{
            columns: ['Class', 'Children', 'Days', 'Attendance'], numeric: [false, true, true, true],
            rows: classes.map((c) => [c.className, c.students, c.daysMarked, c.daysMarked ? `${c.attendancePercent}%` : '—'])
          }}>
          <MeterList loading={loading} empty={error ? 'Not available.' : 'No classes yet.'}
            items={classes.map((c) => {
              const s = c.daysMarked ? attendanceStatus(c.attendancePercent) : undefined;
              return {
                key: c.classId, name: c.className, value: c.daysMarked ? c.attendancePercent : null, status: s,
                tip: c.daysMarked ? `${c.className}\n${c.attendancePercent}% over ${c.daysMarked} days\n${c.present} present · ${c.absent} absent · ${c.leave} leave` : undefined
              };
            })} />
        </ChartCard>

        <ChartCard className="span-12" title={`Children below ${THRESHOLD}%`} subtitle="Lowest first · tap a number to call the parent"
          actions={onOpenRegister && <button type="button" className="link-button" onClick={onOpenRegister}>Open register</button>}>
          {!report ? (loading ? <SkeletonRows rows={5} height={22} /> : <p className="muted" style={{ margin: 0 }}>Not available.</p>)
            : report.individualsHidden ? (
              <div className="empty-state"><strong>{report.lowAttendanceCount ?? 0} children below {THRESHOLD}%</strong>Names and parents’ numbers are shown to the school’s own office only.</div>
            ) : report.lowAttendance.length === 0 ? (
              <div className="empty-state"><strong>No one is below {THRESHOLD}%.</strong>Every child with a mark in this period is attending well.</div>
            ) : (
              <div className="table-wrap">
                <table className="module-table">
                  <thead><tr><th>Child</th><th>Parent phone</th><th className="num">Present</th><th className="num">Absent</th><th className="num">Leave</th><th>Attendance</th></tr></thead>
                  <tbody>
                    {report.lowAttendance.map((s) => (
                      <tr key={s.studentId}>
                        <td><strong>{s.studentName}</strong><div className="muted nowrap" style={{ fontSize: '0.78rem' }}>{[s.className, s.admissionNumber].filter(Boolean).join(' · ')}</div></td>
                        <td>{s.parentPhone ? <MaskedPhone studentId={s.studentId} phone={s.parentPhone} /> : <span className="muted">—</span>}</td>
                        <td className="num">{s.present}</td>
                        <td className="num">{s.absent}</td>
                        <td className="num">{s.leave}</td>
                        <td style={{ minWidth: 160 }}>
                          <div className="inline-meter">
                            <Meter value={s.attendancePercent} status={attendanceStatus(s.attendancePercent)} label={`${s.studentName} attendance`} />
                            <span className="nowrap"><StatusIcon status={attendanceStatus(s.attendancePercent)} size={14} /> {s.attendancePercent}%</span>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
        </ChartCard>
      </div>
    </div>
  );
}
