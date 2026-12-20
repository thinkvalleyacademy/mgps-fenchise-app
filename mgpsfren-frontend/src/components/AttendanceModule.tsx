import { useEffect, useState } from 'react';
import AttendanceRegister from './attendance/AttendanceRegister';
import AttendanceOverview from './attendance/AttendanceOverview';

type Tab = 'register' | 'overview';

/**
 * Attendance: the daily class register (teachers mark, others review) and, for
 * school leaders, an overview of how attendance is going.
 */
export default function AttendanceModule({ schoolId, canMark = true, canSeeOverview = false }: {
  schoolId: string; canMark?: boolean; canSeeOverview?: boolean;
}) {
  const [tab, setTab] = useState<Tab>(() => {
    const saved = sessionStorage.getItem('mgps-att-tab') as Tab | null;
    if (saved && (saved === 'register' || canSeeOverview)) return saved;
    return canMark || !canSeeOverview ? 'register' : 'overview';
  });
  useEffect(() => { sessionStorage.setItem('mgps-att-tab', tab); }, [tab]);

  const tabs: { id: Tab; label: string }[] = canSeeOverview
    ? (canMark
      ? [{ id: 'register', label: 'Take register' }, { id: 'overview', label: 'Overview' }]
      : [{ id: 'overview', label: 'Overview' }, { id: 'register', label: 'Class register' }])
    : [];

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
        : <AttendanceRegister schoolId={schoolId} canMark={canMark} />}
    </div>
  );
}
