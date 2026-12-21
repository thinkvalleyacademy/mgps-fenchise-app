import { useEffect, useState } from 'react';
import { fetchVisibleClasses } from '../../api';
import { useRouteTab } from '../../routes';
import { ErrorState, SkeletonRows } from '../ui/States';
import DiarySheet from './DiarySheet';
import { ClassUpdates, HomeworkPanel } from './ClassPanels';
import GatePanel from './GatePanel';

type Tab = 'diary' | 'updates' | 'homework' | 'gate';
const LABEL: Record<Tab, string> = { diary: 'Diary', updates: 'Class photos', homework: 'Homework', gate: 'Pickup' };
const CLASS_KEY = 'mgps-daily-class';

/**
 * The play-school day for teachers and the office: each child's diary, class photo updates,
 * homework, and the pickup check at the gate. Gate staff see only the pickup tab.
 */
export default function DailyDiaryModule({ schoolId, canWrite, gateOnly }: { schoolId: string; canWrite: boolean; gateOnly: boolean }) {
  const tabs: Tab[] = gateOnly ? ['gate'] : ['diary', 'updates', 'homework', 'gate'];
  const [tab, setTab] = useRouteTab<Tab>(tabs, tabs[0]);
  const [classes, setClasses] = useState<{ classId: string; name: string }[] | null>(null);
  const [classId, setClassId] = useState('');
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (gateOnly) { setClasses([]); return; }
    setError('');
    fetchVisibleClasses(schoolId).then((list) => {
      const mapped = list.map((c: any) => ({ classId: c.classId, name: c.name }));
      setClasses(mapped);
      const remembered = sessionStorage.getItem(CLASS_KEY);
      setClassId(mapped.find((c) => c.classId === remembered)?.classId ?? mapped[0]?.classId ?? '');
    }).catch((e) => { setClasses([]); setError(e.message || 'Could not load classes'); });
  }, [schoolId, gateOnly, attempt]);

  function chooseClass(id: string) {
    setClassId(id);
    sessionStorage.setItem(CLASS_KEY, id);
  }

  const needsClass = tab !== 'gate';
  return (
    <section className="module-panel layout daily-module" style={{ gap: 14 }}>
      <div className="daily-head">
        {tabs.length > 1 && (
          <div className="tabs" role="tablist">
            {tabs.map((t) => (
              <button key={t} type="button" role="tab" aria-selected={tab === t} className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>{LABEL[t]}</button>
            ))}
          </div>
        )}
        {needsClass && classes && classes.length > 1 && (
          <label className="daily-class">Class
            <select value={classId} onChange={(e) => chooseClass(e.target.value)}>
              {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
            </select>
          </label>
        )}
        {needsClass && classes && classes.length === 1 && <span className="badge">{classes[0].name}</span>}
      </div>

      {needsClass && classes === null ? <SkeletonRows rows={4} label="Loading classes" />
        : needsClass && error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />
        : needsClass && !classId ? <div className="empty-state"><strong>No class to show</strong>{canWrite ? 'You are not assigned to a class yet. Ask the admin to assign you in User Management.' : 'Add classes in Class Management first.'}</div>
        : tab === 'diary' ? <DiarySheet key={classId} classId={classId} />
        : tab === 'updates' ? <ClassUpdates key={classId} classId={classId} canWrite={canWrite} />
        : tab === 'homework' ? <HomeworkPanel key={classId} classId={classId} canWrite={canWrite} />
        : <GatePanel schoolId={schoolId} classId={classId || undefined} />}
    </section>
  );
}
