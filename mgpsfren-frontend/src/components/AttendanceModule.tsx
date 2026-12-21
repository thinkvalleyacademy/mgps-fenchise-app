import { useEffect, useState } from 'react';
import { useRouteTab } from '../routes';
import AttendanceRegister from './attendance/AttendanceRegister';
import AttendanceOverview from './attendance/AttendanceOverview';
import { ClassMonthView } from './attendance/AttendanceHistory';

type Tab = 'register' | 'month' | 'overview';

/**
 * Attendance: the daily class register (teachers mark, others review) and, for
 * school leaders, an overview of how attendance is going.
 */
export default function AttendanceModule({ schoolId, canMark = true, canSeeOverview = false }: {
  schoolId: string; canMark?: boolean; canSeeOverview?: boolean;
}) {
  const [tab, setTab] = useRouteTab<Tab>(canSeeOverview ? ['register', 'month', 'overview'] : ['register', 'month'],
    canMark || !canSeeOverview ? 'register' : 'overview', 'mgps-att-tab');

  const tabs: { id: Tab; label: string }[] = canSeeOverview
    ? (canMark
      ? [{ id: 'register', label: 'Take register' }, { id: 'month', label: 'Month' }, { id: 'overview', label: 'Overview' }]
      : [{ id: 'overview', label: 'Overview' }, { id: 'register', label: 'Class register' }, { id: 'month', label: 'Month' }])
    : [{ id: 'register', label: 'Take register' }, { id: 'month', label: 'Month' }];

  return (
    <div className="layout">
      {tabs.length > 0 && (
        <div className="tabs" role="tablist" style={{ alignSelf: 'flex-start', justifySelf: 'start' }}>
          {tabs.map((t) => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id} className={tab === t.id ? 'active' : ''} onClick={() => setTab(t.id)}>
              {t.label}
            </button>
          ))}
        </div>
      )}
      {tab === 'overview' && canSeeOverview
        ? <AttendanceOverview schoolId={schoolId} onOpenRegister={() => setTab('register')} />
        : tab === 'month' ? <ClassMonthView schoolId={schoolId} />
        : <AttendanceRegister schoolId={schoolId} canMark={canMark} />}
    </div>
  );
}
