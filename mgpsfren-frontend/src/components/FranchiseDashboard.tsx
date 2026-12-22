import { useEffect, useState } from 'react';
import { Building2, GraduationCap, Wallet, Inbox, BarChart3, Plus } from 'lucide-react';
import { fetchEnquiries, fetchFranchiseReport, type FranchiseReport } from '../api';
import type { Enquiry, SchoolSummary } from '../types';
import { ErrorState } from './ui/States';
import { enquiryCounts, enquiryStatus } from '../metrics';
import {
  BarList, ChartCard, Kpi, Legend, Meter, MeterList, SegmentedBar, SERIES, attendanceStatus, inr, pct, type Segment
} from './ui/charts';

/** Short branch name: "Mother's Goose Play School - Varanasi" → "Varanasi". */
function branchName(row: { schoolName: string; city?: string | null }) {
  const tail = row.schoolName.split(/\s[-–]\s/).pop()?.trim();
  return tail && tail !== row.schoolName ? tail : row.city || row.schoolName;
}

// Enquiry stages are ordered, so they share one hue stepping darker; closed (lost) is neutral.
const STAGES: { status: string; name: string; color: string; darkInk?: boolean }[] = [
  { status: 'NEW', name: 'New', color: '#a6ccf6', darkInk: true },
  { status: 'CONTACTED', name: 'Contacted', color: '#6aaaf0', darkInk: true },
  { status: 'VISIT_SCHEDULED', name: 'Visit booked', color: '#3483e0' },
  { status: 'VISITED', name: 'Visited', color: '#1d63bd' },
  { status: 'ADMITTED', name: 'Admitted', color: '#0f4a96' },
  { status: 'CLOSED', name: 'Closed', color: '#c2c7d0', darkInk: true }
];

/** Super admin home: live numbers from every branch database. */
export default function FranchiseDashboard({ schools, onOpen, canOpen = () => true, canAddBranch = true }: {
  schools: SchoolSummary[];
  onOpen: (module: string) => void;
  /** Whether this login has the module; shortcuts to modules it lacks are hidden. */
  canOpen?: (module: string) => boolean;
  canAddBranch?: boolean;
}) {
  const [report, setReport] = useState<FranchiseReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [enquiries, setEnquiries] = useState<Enquiry[] | null>(null);
  const [enquiriesFailed, setEnquiriesFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const showEnquiries = canOpen('Enquiries');

  useEffect(() => {
    setError(null);
    setEnquiriesFailed(false);
    fetchFranchiseReport()
      .then(setReport)
      .catch((err) => setError(err instanceof Error ? err.message : 'Could not load franchise numbers'));
    if (showEnquiries) fetchEnquiries().then(setEnquiries).catch(() => setEnquiriesFailed(true));
  }, [attempt, showEnquiries]);
  const loading = !report && !error;
  const enquiriesLoading = !enquiries && !enquiriesFailed;

  const active = schools.filter((s) => s.status === 'ACTIVE').length;
  const rows = (report?.rows ?? []).filter((r) => !r.error);
  const failing = report?.rows.filter((r) => r.error) ?? [];
  const expected = report ? report.feeCollected + report.feeOutstanding : 0;
  const collectedPct = pct(report?.feeCollected ?? 0, expected);
  const byFees = [...rows].sort((a, b) => (b.feeCollected + b.feeOutstanding) - (a.feeCollected + a.feeOutstanding));
  const byStudents = [...rows].sort((a, b) => b.activeStudents - a.activeStudents);
  const byAttendance = [...rows].sort((a, b) => (a.attendancePercent30d ?? 101) - (b.attendancePercent30d ?? 101));

  const stageCounts = STAGES.map((s) => ({ ...s, value: (enquiries ?? []).filter((e) => enquiryStatus(e) === s.status).length }));
  const open = enquiryCounts(enquiries ?? []).open;
  const newThisWeek = (enquiries ?? []).filter((e) => Date.now() - new Date(e.createdAt).getTime() < 7 * 86400000).length;
  const latest = [...(enquiries ?? [])].sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 5);

  return (
    <div className="layout">
      <div className="quick-actions">
        {canAddBranch && <button type="button" className="primary small" onClick={() => onOpen('School Management')}><Plus size={16} aria-hidden />Add branch</button>}
        {showEnquiries && <button type="button" className="secondary small" onClick={() => onOpen('Enquiries')}><Inbox size={16} aria-hidden />Enquiries</button>}
        {canOpen('Reports') && <button type="button" className="secondary small" onClick={() => onOpen('Reports')}><BarChart3 size={16} aria-hidden />Reports</button>}
      </div>

      {error && <ErrorState message={error} onRetry={() => { setReport(null); setAttempt((n) => n + 1); }} />}
      {failing.length > 0 && (
        <p className="error">Couldn't read data for: {failing.map((r) => r.schoolName).join(', ')}. Try again in a minute; if it keeps happening, contact support.</p>
      )}

      <div className="kpi-row">
        <Kpi label="Branches" icon={<Building2 size={17} />} value={schools.length}
          sub={`${active} active${schools.length - active ? ` · ${schools.length - active} not active` : ''}`} />
        <Kpi label="Children enrolled" icon={<GraduationCap size={17} />} loading={loading} value={report ? report.activeStudents.toLocaleString('en-IN') : '—'}
          sub={report && rows.length ? `About ${Math.round(report.activeStudents / rows.length)} per branch` : undefined} />
        <Kpi label="Fees collected · this year" icon={<Wallet size={17} />} loading={loading} value={report ? inr(report.feeCollected) : '—'}
          sub={report ? `${collectedPct}% collected · ${inr(report.feeOutstanding)} due` : undefined}>
          {report && <Meter value={report.feeCollected} max={expected || 1} label="Share of fees collected" />}
        </Kpi>
        {showEnquiries && <Kpi label="Open enquiries" icon={<Inbox size={17} />} loading={enquiriesLoading} value={enquiries ? open : '—'}
          sub={enquiries ? `${newThisWeek} new in the last 7 days` : undefined} />}
      </div>

      <div className="dash-grid">
        <ChartCard
          className="span-7"
          title="Fee collection by branch"
          subtitle="Collected and still due, this academic year"
          legend={<Legend items={[{ name: 'Collected', color: SERIES[0] }, { name: 'Still due', color: SERIES[1] }]} />}
          table={{
            columns: ['Branch', 'Collected', 'Still due', 'Collected %'],
            numeric: [false, true, true, true],
            rows: byFees.map((r) => [branchName(r), inr(r.feeCollected), inr(r.feeOutstanding), `${pct(r.feeCollected, r.feeCollected + r.feeOutstanding)}%`])
          }}
        >
          <BarList
            loading={loading} empty={error ? 'Not available.' : 'No fee data yet.'}
            items={byFees.map((r) => ({
              key: r.schoolId, name: branchName(r), parts: [r.feeCollected, r.feeOutstanding],
              label: `${pct(r.feeCollected, r.feeCollected + r.feeOutstanding)}%`,
              tip: `${r.schoolName}\nCollected ${inr(r.feeCollected)}\nStill due ${inr(r.feeOutstanding)}`
            }))}
          />
        </ChartCard>

        <ChartCard
          className="span-5"
          title="Attendance by branch"
          subtitle="Last 30 days · 90%+ good, below 75% low"
          table={{
            columns: ['Branch', 'Attendance (30 days)'],
            numeric: [false, true],
            rows: byAttendance.map((r) => [branchName(r), r.attendancePercent30d != null ? `${r.attendancePercent30d}%` : 'Not marked'])
          }}
        >
          <MeterList
            loading={loading} empty={error ? 'Not available.' : 'No attendance marked yet.'}
            items={byAttendance.map((r) => ({
              key: r.schoolId, name: branchName(r), value: r.attendancePercent30d ?? null,
              status: attendanceStatus(r.attendancePercent30d),
              tip: r.attendancePercent30d != null ? `${r.schoolName}: ${r.attendancePercent30d}%` : undefined
            }))}
          />
        </ChartCard>

        <ChartCard
          className={showEnquiries ? 'span-5' : 'span-12'}
          title="Children by branch"
          subtitle="Active enrolments"
          table={{ columns: ['Branch', 'Children'], numeric: [false, true], rows: byStudents.map((r) => [branchName(r), r.activeStudents]) }}
        >
          <BarList
            loading={loading} empty={error ? 'Not available.' : 'No children enrolled yet.'}
            items={byStudents.map((r) => ({ key: r.schoolId, name: branchName(r), parts: [r.activeStudents], tip: `${r.schoolName}: ${r.activeStudents} children` }))}
          />
        </ChartCard>

        {showEnquiries && <ChartCard
          className="span-7"
          title="Admission enquiries"
          subtitle={enquiries ? `${enquiries.length} from the website so far` : enquiriesFailed ? 'Could not load enquiries' : 'Loading…'}
          legend={<Legend items={STAGES.map((s) => ({ name: s.name, color: s.color }))} />}
          actions={<button type="button" className="link-button" onClick={() => onOpen('Enquiries')}>Open enquiries</button>}
          table={{ columns: ['Stage', 'Enquiries'], numeric: [false, true], rows: stageCounts.map((s) => [s.name, s.value]) }}
        >
          <SegmentedBar segments={stageCounts.map((s): Segment => ({ key: s.status, name: s.name, value: s.value, color: s.color, darkInk: s.darkInk }))} />
          {latest.length > 0 && (
            <div className="list-rows">
              {latest.map((e) => (
                <div key={e.id}>
                  <div style={{ minWidth: 0 }}>
                    {/* Head office overview: no names or numbers here; they are in Enquiries for follow-up. */}
                    <div>Enquiry{e.studentClass ? ` for ${e.studentClass}` : ''}</div>
                    <div className="sub">{(e.status ?? 'NEW').replace('_', ' ').toLowerCase()}</div>
                  </div>
                  <span className="sub">{new Date(e.createdAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}</span>
                </div>
              ))}
            </div>
          )}
        </ChartCard>}
      </div>

      {report && report.rows.length > 0 && (
        <ChartCard title="All branches" subtitle={`Updated ${new Date(report.generatedAt).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' })}`}>
          <div className="table-wrap">
            <table className="module-table">
              <thead>
                <tr><th>Branch</th><th>Status</th><th>Plan</th><th className="num">Children</th><th className="num">Collected</th><th className="num">Still due</th><th className="num">Attendance (30d)</th></tr>
              </thead>
              <tbody>
                {report.rows.map((r) => (
                  <tr key={r.schoolId}>
                    <td><strong>{branchName(r)}</strong><div className="muted" style={{ fontSize: '0.8rem' }}>{r.schoolName}</div></td>
                    <td><span className={`status-pill ${(r.status ?? '').toLowerCase()}`}>{r.status ? r.status[0] + r.status.slice(1).toLowerCase() : '—'}</span></td>
                    <td>{r.planName ?? '—'}</td>
                    <td className="num">{r.error ? '—' : r.activeStudents}</td>
                    <td className="num">{r.error ? '—' : inr(r.feeCollected)}</td>
                    <td className="num">{r.error ? '—' : inr(r.feeOutstanding)}</td>
                    <td className="num">{r.error ? <span className="error-text">unavailable</span> : r.attendancePercent30d != null ? `${r.attendancePercent30d}%` : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </ChartCard>
      )}
    </div>
  );
}
