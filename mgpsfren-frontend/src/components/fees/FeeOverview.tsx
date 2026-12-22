import { useEffect, useState } from 'react';
import { Wallet, AlertCircle, BadgePercent, Receipt, Eye, Download, HandCoins } from 'lucide-react';
import { fetchFeeReport, fetchRecentPayments, type FeeReport } from '../../api';
import { BarList, ChartCard, Kpi, Legend, Meter, SERIES, inr, pct, byClassName } from '../ui/charts';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import { downloadPaymentReceipt, modeLabel, periodLabel } from './receipts';

const fmtDate = (d: string) => new Date(d).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
const fmtDateTime = (d: string) => {
  const t = new Date(d);
  // Payments entered with only a date come back as midnight: show just the date.
  return t.getHours() === 0 && t.getMinutes() === 0 ? fmtDate(d)
    : t.toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' });
};

export default function FeeOverview({ schoolId, yearId, yearName, onCollect, onOpenTab }: {
  schoolId: string; yearId: string; yearName?: string;
  onCollect: (studentId: string) => void;
  onOpenTab: (tab: 'collect' | 'dues' | 'plans') => void;
}) {
  const [report, setReport] = useState<FeeReport | null>(null);
  const [payments, setPayments] = useState<any[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [viewing, setViewing] = useState<any | null>(null);
  const [paymentsError, setPaymentsError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setReport(null);
    setError(null);
    setPayments(null);
    setPaymentsError(null);
    fetchFeeReport(schoolId, yearId).then(setReport).catch((e) => setError(e instanceof Error ? e.message : 'Could not load fees'));
    fetchRecentPayments(schoolId).then(setPayments).catch((e) => setPaymentsError(e instanceof Error ? e.message : 'Could not load payments'));
  }, [schoolId, yearId, attempt]);
  const retry = () => setAttempt((n) => n + 1);
  const loading = !report && !error;

  const classes = [...(report?.classes ?? [])].sort(byClassName);
  const collectedPct = report ? pct(report.collected, report.expected) : 0;
  const topDues = (report?.dues ?? []).slice(0, 5);

  return (
    <>
      {error && <ErrorState message={error} onRetry={retry} />}
      <div className="quick-actions">
        <button type="button" className="primary small" onClick={() => onOpenTab('collect')}><HandCoins size={16} aria-hidden />Collect a fee</button>
        <button type="button" className="secondary small" onClick={() => onOpenTab('dues')}><AlertCircle size={16} aria-hidden />See who owes</button>
      </div>

      <div className="kpi-row">
        <Kpi loading={loading} label={`Expected · ${yearName ?? 'this session'}`} icon={<Receipt size={17} />} value={report ? inr(report.expected) : '—'}
          sub="Fees due so far this session" />
        <Kpi loading={loading} label="Collected" icon={<Wallet size={17} />} value={report ? inr(report.collected) : '—'}
          sub={report ? `${collectedPct}% of expected` : undefined}>
          {report && <Meter value={report.collected} max={report.expected || 1} label="Share collected" />}
        </Kpi>
        <Kpi loading={loading} label="Still due" icon={<AlertCircle size={17} />} value={report ? <span className={report.outstanding > 0 ? 'amount-due' : ''}>{inr(report.outstanding)}</span> : '—'}
          sub={report ? `${report.studentsWithDues} child${report.studentsWithDues === 1 ? ' has' : 'ren have'} fees due` : undefined} />
        <Kpi loading={loading} label="Discounts given" icon={<BadgePercent size={17} />} value={report ? inr(report.discounted) : '—'}
          sub={report && report.fines > 0 ? `${inr(report.fines)} late fees added` : 'Waivers and scholarships'} />
      </div>

      <div className="dash-grid">
        <ChartCard className="span-7" title="Collection by class" subtitle="Collected and still due, per class"
          legend={<Legend items={[{ name: 'Collected', color: SERIES[0] }, { name: 'Still due', color: SERIES[1] }]} />}
          table={{
            columns: ['Class', 'Children', 'Expected', 'Collected', 'Still due', 'Collected %'],
            numeric: [false, true, true, true, true, true],
            rows: classes.map((c) => [c.className, c.students, inr(c.expected), inr(c.collected), inr(c.outstanding), `${pct(c.collected, c.expected)}%`])
          }}>
          <BarList loading={loading} empty={error ? 'Not available.' : 'No fees assigned yet. Set up fee plans first.'}
            items={classes.map((c) => ({
              key: c.classId, name: c.className, parts: [c.collected, c.outstanding], label: `${pct(c.collected, c.expected)}%`,
              tip: `${c.className}\nCollected ${inr(c.collected)}\nStill due ${inr(c.outstanding)}\nExpected ${inr(c.expected)}`
            }))} />
        </ChartCard>

        <ChartCard className="span-5" title="Highest dues" subtitle="Click a name to collect"
          actions={<button type="button" className="link-button" onClick={() => onOpenTab('dues')}>All dues</button>}>
          {loading ? <SkeletonRows rows={5} /> : topDues.length === 0 ? <p className="muted" style={{ margin: 0 }}>{error ? 'Not available.' : report?.individualsHidden ? 'Children’s individual dues are shown to the school’s own office only.' : 'Nobody owes fees right now.'}</p> : (
            <div className="list-rows">
              {topDues.map((d) => (
                <div key={d.studentId}>
                  <button type="button" className="cur-link" style={{ display: 'block' }} onClick={() => onCollect(d.studentId)}>
                    <div style={{ fontWeight: 600 }}>{d.studentName}</div>
                    <div className="sub">{d.className}{d.oldestDueDate ? ` · due since ${fmtDate(d.oldestDueDate)}` : ''}</div>
                  </button>
                  <span className="amount-due">{inr(d.outstanding)}</span>
                </div>
              ))}
            </div>
          )}
        </ChartCard>
      </div>

      <ChartCard title="Recent collections" subtitle="The last 10 payments received">
        {paymentsError ? <ErrorState message={paymentsError} onRetry={retry} /> : payments === null ? <SkeletonRows rows={5} height={22} /> : payments.length === 0 ? (
          <div className="empty-state"><strong>No payments yet</strong>Payments appear here as soon as you collect a fee.</div>
        ) : (
          <div className="table-wrap">
            <table className="module-table">
              <thead>
                <tr><th>Date</th><th>Student</th><th>Fee</th><th className="num">Amount</th><th>Mode</th><th style={{ width: 1 }}></th></tr>
              </thead>
              <tbody>
                {payments.map((p, i) => (
                  <tr key={p.id || p.receiptNumber || i}>
                    <td className="nowrap">{fmtDate(p.paymentDate)}</td>
                    <td><strong>{p.studentName || '—'}</strong><div className="muted" style={{ fontSize: '0.78rem' }}>{p.admissionNumber}</div></td>
                    <td>{p.feeCategoryName}{periodLabel(p.monthFrom, p.monthTo) && <div className="muted" style={{ fontSize: '0.78rem' }}>{periodLabel(p.monthFrom, p.monthTo)}</div>}</td>
                    <td className="num"><strong>{inr(p.amountPaid)}</strong></td>
                    <td><span className="status-pill inactive">{modeLabel(p.paymentMode)}</span></td>
                    <td className="nowrap">
                      <button type="button" className="secondary small" onClick={() => setViewing(p)}><Eye size={15} aria-hidden />View</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </ChartCard>

      {viewing && (
        <Dialog variant="drawer" title={`Payment ${inr(viewing.amountPaid)}`} subtitle={`Receipt ${viewing.receiptNumber}`} onClose={() => setViewing(null)}
          footer={<>
            <button type="button" className="secondary" onClick={() => setViewing(null)}>Close</button>
            <button type="button" className="primary" onClick={() => downloadPaymentReceipt(viewing)}><Download size={16} aria-hidden />Download receipt</button>
          </>}>
          <dl className="kv">
            <dt>Student</dt><dd>{viewing.studentName || '—'}</dd>
            <dt>Admission no.</dt><dd>{viewing.admissionNumber || '—'}</dd>
            <dt>Fee</dt><dd>{viewing.feeCategoryName || '—'}</dd>
            {periodLabel(viewing.monthFrom, viewing.monthTo) && <><dt>Period</dt><dd>{periodLabel(viewing.monthFrom, viewing.monthTo)} of the session</dd></>}
            <dt>Amount</dt><dd>{inr(viewing.amountPaid)}</dd>
            <dt>Paid on</dt><dd>{fmtDateTime(viewing.paymentDate)}</dd>
            <dt>Payment mode</dt><dd>{modeLabel(viewing.paymentMode)}</dd>
            <dt>Transaction ref.</dt><dd>{viewing.transactionId || '—'}</dd>
            <dt>Receipt no.</dt><dd><code>{viewing.receiptNumber}</code></dd>
            <dt>Remarks</dt><dd>{viewing.remarks || '—'}</dd>
          </dl>
        </Dialog>
      )}
    </>
  );
}
