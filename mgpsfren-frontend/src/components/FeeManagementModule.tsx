import { useEffect, useState } from 'react';
import { useRouteTab } from '../routes';
import { fetchAcademicYears, ledgerApi } from '../api';
import FeeOverview from './fees/FeeOverview';
import FeeCollection from './fees/FeeCollection';
import FeeDues from './fees/FeeDues';
import FeePlans from './fees/FeePlans';
import FeeUpiQueue from './fees/FeeUpiQueue';
import FeeDayBook from './fees/FeeDayBook';
import FeeSettingsPanel from './fees/FeeSettingsPanel';

type Tab = 'overview' | 'collect' | 'upi' | 'dues' | 'daybook' | 'plans' | 'settings';

const TABS: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'collect', label: 'Collect fees' },
  { id: 'upi', label: 'UPI payments' },
  { id: 'dues', label: 'Dues' },
  { id: 'daybook', label: 'Day book' },
  { id: 'plans', label: 'Fee plans' },
  { id: 'settings', label: 'Payment settings' }
];

/** Fees: overview, collecting, parents' UPI payments to check, dues, the day book, fee plans and payment settings. */
export default function FeeManagementModule({ schoolId, schoolName }: { schoolId: string; schoolName?: string }) {
  const [tab, setTab] = useRouteTab<Tab>(['overview', 'collect', 'upi', 'dues', 'daybook', 'plans', 'settings'], 'overview', 'mgps-fee-tab');
  const [pending, setPending] = useState(0);
  const [pendingTick, setPendingTick] = useState(0);
  const [years, setYears] = useState<any[]>([]);
  const [yearId, setYearId] = useState('');
  const [focusStudentId, setFocusStudentId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);


  useEffect(() => {
    fetchAcademicYears(schoolId)
      .then((ys) => {
        setYears(ys);
        const active = ys.find((y: any) => y.isActive) || ys[0];
        if (active) setYearId(active.yearId);
      })
      .catch(() => setError('Could not load academic sessions.'));
  }, [schoolId]);

  useEffect(() => {
    ledgerApi.pendingCount(schoolId).then((r) => setPending(r.pending)).catch(() => setPending(0));
  }, [schoolId, pendingTick]);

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
              {t.label}{t.id === 'upi' && pending > 0 && <span className="tab-badge" aria-label={`${pending} to check`}>{pending}</span>}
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
      {yearId && tab === 'collect' && <FeeCollection schoolId={schoolId} schoolName={schoolName} yearId={yearId} focusStudentId={focusStudentId} onFocused={() => setFocusStudentId(null)} />}
      {yearId && tab === 'dues' && <FeeDues schoolId={schoolId} yearId={yearId} onCollect={collectFor} />}
      {tab === 'upi' && <FeeUpiQueue schoolId={schoolId} onChanged={() => setPendingTick((n) => n + 1)} />}
      {tab === 'daybook' && <FeeDayBook schoolId={schoolId} schoolName={schoolName} />}
      {yearId && tab === 'settings' && <FeeSettingsPanel schoolId={schoolId} yearId={yearId} yearName={year?.name} />}
      {yearId && tab === 'plans' && <FeePlans schoolId={schoolId} yearId={yearId} yearName={year?.name} />}
    </div>
  );
}
