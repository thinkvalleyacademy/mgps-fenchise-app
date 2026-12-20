import { useEffect, useState } from 'react';
import { fetchAcademicYears } from '../api';
import FeeOverview from './fees/FeeOverview';
import FeeCollection from './fees/FeeCollection';
import FeeDues from './fees/FeeDues';
import FeePlans from './fees/FeePlans';

type Tab = 'overview' | 'collect' | 'dues' | 'plans';

const TABS: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'collect', label: 'Collect fees' },
  { id: 'dues', label: 'Dues' },
  { id: 'plans', label: 'Fee plans' }
];

/** Fees: overview, collecting from a student, who still owes, and the fee plan for the session. */
export default function FeeManagementModule({ schoolId }: { schoolId: string }) {
  const [tab, setTab] = useState<Tab>(() => (sessionStorage.getItem('mgps-fee-tab') as Tab) || 'overview');
  const [years, setYears] = useState<any[]>([]);
  const [yearId, setYearId] = useState('');
  const [focusStudentId, setFocusStudentId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => { sessionStorage.setItem('mgps-fee-tab', tab); }, [tab]);

  useEffect(() => {
    fetchAcademicYears(schoolId)
      .then((ys) => {
        setYears(ys);
        const active = ys.find((y: any) => y.isActive) || ys[0];
        if (active) setYearId(active.yearId);
      })
      .catch(() => setError('Could not load academic sessions.'));
  }, [schoolId]);

  const year = years.find((y) => y.yearId === yearId);

  /** Jump to Collect fees with a student already open (from Overview or Dues). */
  function collectFor(studentId: string) {
    setFocusStudentId(studentId);
    setTab('collect');
  }

  return (
    <div className="layout">
      <div className="module-header" style={{ marginBottom: 0, alignItems: 'center' }}>
        <div className="tabs" role="tablist">
          {TABS.map((t) => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id} className={tab === t.id ? 'active' : ''} onClick={() => setTab(t.id)}>
              {t.label}
            </button>
          ))}
        </div>
        <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontWeight: 500 }}>
          <span className="muted" style={{ fontSize: '0.84rem' }}>Session</span>
          <select value={yearId} onChange={(e) => setYearId(e.target.value)} style={{ width: 'auto' }}>
            {years.map((y) => <option key={y.yearId} value={y.yearId}>{y.name}{y.isActive ? ' (current)' : ''}</option>)}
          </select>
        </label>
      </div>

      {error && <p className="error">{error}</p>}
      {!yearId && !error && <div className="empty-state"><strong>No academic session yet</strong>Create one under School setup → Academic Session to start using fees.</div>}

      {yearId && tab === 'overview' && <FeeOverview schoolId={schoolId} yearId={yearId} yearName={year?.name} onCollect={collectFor} onOpenTab={setTab} />}
      {yearId && tab === 'collect' && <FeeCollection schoolId={schoolId} yearId={yearId} focusStudentId={focusStudentId} onFocused={() => setFocusStudentId(null)} />}
      {yearId && tab === 'dues' && <FeeDues schoolId={schoolId} yearId={yearId} onCollect={collectFor} />}
      {yearId && tab === 'plans' && <FeePlans schoolId={schoolId} yearId={yearId} yearName={year?.name} />}
    </div>
  );
}
