import { useEffect, useState } from 'react';
import { useRouteTab } from '../routes';
import { leaveApi } from '../api';
import AttendanceRegister from './attendance/AttendanceRegister';
import AttendanceOverview from './attendance/AttendanceOverview';
import { ClassMonthView } from './attendance/AttendanceHistory';
import { StaffLeaveList } from './attendance/LeaveRequests';

type Tab = 'register' | 'month' | 'leave' | 'overview';

/**
 * Attendance: the daily class register (teachers mark, others review), leave
 * asked for by parents, and, for school leaders, an overview of how attendance is going.
 */
export default function AttendanceModule({ schoolId, canMark = true, canSeeOverview = false }: {
  schoolId: string; canMark?: boolean; canSeeOverview?: boolean;
}) {
  // Class teachers and school leads decide leave; office staff only read the register.
  const canDecideLeave = canMark || canSeeOverview;
  const allowed: Tab[] = ['register', 'month', ...(canDecideLeave ? ['leave' as Tab] : []), ...(canSeeOverview ? ['overview' as Tab] : [])];
  const [tab, setTab] = useRouteTab<Tab>(allowed, canMark || !canSeeOverview ? 'register' : 'overview', 'mgps-att-tab');
  const [pending, setPending] = useState(0);
  const [bump, setBump] = useState(0);

  useEffect(() => {
    if (!canDecideLeave) return;
    leaveApi.count(schoolId).then((c) => setPending(c.pending)).catch(() => setPending(0));
  }, [schoolId, canDecideLeave, bump, tab]);

  const leaveTab = canDecideLeave ? [{ id: 'leave' as Tab, label: 'Leave' }] : [];
  const tabs: { id: Tab; label: string }[] = canSeeOverview
    ? (canMark
      ? [{ id: 'register', label: 'Take register' }, { id: 'month', label: 'Month' }, ...leaveTab, { id: 'overview', label: 'Overview' }]
      : [{ id: 'overview', label: 'Overview' }, { id: 'register', label: 'Class register' }, { id: 'month', label: 'Month' }, ...leaveTab])
    : [{ id: 'register', label: 'Take register' }, { id: 'month', label: 'Month' }, ...leaveTab];

  return (
    <div className="layout">
      {tabs.length > 0 && (
        <div className="tabs" role="tablist" style={{ alignSelf: 'flex-start', justifySelf: 'start' }}>
          {tabs.map((t) => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id} className={tab === t.id ? 'active' : ''} onClick={() => setTab(t.id)}>
              {t.label}
              {t.id === 'leave' && pending > 0 && <span className="count-badge" style={{ marginLeft: 6 }} aria-label={`${pending} waiting`}>{pending}</span>}
            </button>
          ))}
        </div>
      )}
      {tab === 'overview' && canSeeOverview
        ? <AttendanceOverview schoolId={schoolId} onOpenRegister={() => setTab('register')} />
        : tab === 'month' ? <ClassMonthView schoolId={schoolId} />
        : tab === 'leave' && canDecideLeave ? <StaffLeaveList schoolId={schoolId} onChanged={() => setBump((n) => n + 1)} />
        : <AttendanceRegister schoolId={schoolId} canMark={canMark} canDecideLeave={canDecideLeave} onLeaveChanged={() => setBump((n) => n + 1)} />}
    </div>
  );
}
