import { useEffect, useState } from 'react';
import { Inbox, UserCheck, Timer, AlarmClock } from 'lucide-react';
import { enquiryApi, type EnquiryReport as Report } from '../../api';
import { Kpi } from '../ui/charts';
import { ErrorState, SkeletonRows } from '../ui/States';
import { SOURCE, STAGE, STAGE_ORDER, addDays, hoursLabel, isoToday, shortBranch } from './shared';

const RANGES: [string, number][] = [['30 days', 29], ['90 days', 89], ['Year', 364]];
const pct = (v?: number | null) => (v == null ? '—' : `${v}%`);

/** Conversion by branch and by source, with how quickly families hear back (#56, #42). */
export default function EnquiryReport({ headOffice }: { headOffice: boolean }) {
  const today = isoToday();
  const [from, setFrom] = useState(addDays(today, -89));
  const [to, setTo] = useState(today);
  const [r, setR] = useState<Report | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setR(null); setError(null);
    enquiryApi.report(from, to).then(setR).catch((e) => setError(e.message || 'Could not load the report'));
  }, [from, to, attempt]);

  const t = r?.total;
  return (
    <div className="layout" style={{ gap: 16 }}>
      <div className="enq-range">
        <div className="chips" role="group" aria-label="Period">
          {RANGES.map(([l, n]) => {
            const f = addDays(today, -n);
            return <button key={l} type="button" className={`chip ${from === f && to === today ? 'on' : ''}`} onClick={() => { setFrom(f); setTo(today); }}>{l}</button>;
          })}
        </div>
        <label className="enq-date">From <input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></label>
        <label className="enq-date">To <input type="date" value={to} min={from} max={today} onChange={(e) => e.target.value && setTo(e.target.value)} /></label>
      </div>

      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : (
        <>
          <div className="kpi-row">
            <Kpi label="Enquiries" icon={<Inbox size={17} />} loading={!t} value={t ? t.total : '—'} sub={t ? `${t.open} still open` : undefined} />
            <Kpi label="Admitted" icon={<UserCheck size={17} />} loading={!t} value={t ? t.admitted : '—'} sub={t ? `${pct(t.conversionPct)} of enquiries` : undefined} />
            <Kpi label="First call back" icon={<Timer size={17} />} loading={!t} value={t ? hoursLabel(t.medianResponseHours) : '—'} sub="Typical time (median)" />
            <Kpi label="Not called back in a day" icon={<AlarmClock size={17} />} loading={!t} value={t ? t.firstResponseOverdue : '—'} sub={t ? `${t.followUpsDue} follow-ups due now` : undefined} />
          </div>

          <section className="card">
            <h3 style={{ marginTop: 0 }}>{headOffice ? 'By branch' : 'By stage'}</h3>
            {!r ? <SkeletonRows rows={4} label="Loading" /> : (
              <div className="table-wrap">
                <table className="module-table enq-report">
                  <thead>
                    <tr>
                      <th>Branch</th><th className="num">Enquiries</th>
                      {STAGE_ORDER.map((s) => <th key={s} className="num">{STAGE[s].label}</th>)}
                      <th className="num">Joined</th><th className="num">Late call back</th><th className="num">First call</th>
                    </tr>
                  </thead>
                  <tbody>
                    {r.branches.map((b) => (
                      <tr key={b.schoolId ?? 'none'}>
                        <td className="nowrap"><strong>{shortBranch(b.branchName)}</strong></td>
                        <td className="num">{b.total}</td>
                        {STAGE_ORDER.map((s) => <td key={s} className="num">{b.byStage[s] || <span className="muted">0</span>}</td>)}
                        <td className="num"><strong>{pct(b.conversionPct)}</strong></td>
                        <td className="num">{b.firstResponseOverdue ? <span className="error-inline">{b.firstResponseOverdue}</span> : 0}</td>
                        <td className="num">{hoursLabel(b.medianResponseHours)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section className="card">
            <h3 style={{ marginTop: 0 }}>By source</h3>
            {!r ? <SkeletonRows rows={3} label="Loading" /> : r.sources.length === 0 ? <p className="muted">No enquiries in this period.</p> : (
              <div className="table-wrap">
                <table className="module-table">
                  <thead><tr><th>Source</th><th className="num">Enquiries</th><th className="num">Admitted</th><th className="num">Joined</th></tr></thead>
                  <tbody>
                    {r.sources.map((s) => (
                      <tr key={s.source}><td>{SOURCE[s.source] ?? s.source}</td><td className="num">{s.total}</td><td className="num">{s.admitted}</td><td className="num">{pct(s.conversionPct)}</td></tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </div>
  );
}
