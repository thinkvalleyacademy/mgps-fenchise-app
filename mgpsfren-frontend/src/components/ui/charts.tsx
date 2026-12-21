import { useState, type ReactNode } from 'react';
import { AlertTriangle, CheckCircle2, XCircle } from 'lucide-react';
import { SkeletonRows } from './States';

/*
 * Small, dependency-free dashboard charts.
 * Rules (see the data-viz guidance this kit follows):
 *  - Text never wears a series colour; marks do. Status colours always come with an icon + label.
 *  - Every chart card can switch to a table view, so no value is only reachable by hovering.
 *  - Bars grow from one baseline, are at most ~18px thick and have a 2px gap between segments.
 */

export const SERIES = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', 'var(--series-4)', 'var(--series-5)', 'var(--series-6)'];

export const inr = (n: number | null | undefined) => `₹${Math.round(Number(n ?? 0)).toLocaleString('en-IN')}`;

/** ₹12.3L / ₹4.5K style for tight places; full amounts stay in tooltips and tables. */
export function inrShort(n: number | null | undefined): string {
  const v = Number(n ?? 0);
  if (Math.abs(v) >= 1e7) return `₹${(v / 1e7).toFixed(1).replace(/\.0$/, '')}Cr`;
  if (Math.abs(v) >= 1e5) return `₹${(v / 1e5).toFixed(1).replace(/\.0$/, '')}L`;
  if (Math.abs(v) >= 1e3) return `₹${(v / 1e3).toFixed(1).replace(/\.0$/, '')}K`;
  return `₹${Math.round(v)}`;
}

/** Sort key for school classes: pre-primary levels first, then numbered classes. */
const CLASS_LEVELS = ['pre', 'play', 'toddler', 'nursery', 'lkg', 'ukg', 'kg'];
export function classRank(name: string): number {
  const n = name.toLowerCase().replace(/[^a-z0-9]/g, '');
  const i = CLASS_LEVELS.findIndex((l) => n.startsWith(l));
  if (i >= 0) return i;
  const num = n.match(/\d+/);
  return num ? 100 + Number(num[0]) : 1000;
}
export const byClassName = <T extends { className: string }>(a: T, b: T) =>
  classRank(a.className) - classRank(b.className) || a.className.localeCompare(b.className);

export const pct = (part: number, whole: number) => (whole > 0 ? Math.round((part / whole) * 1000) / 10 : 0);

export type Status = 'good' | 'warning' | 'critical';

/** Attendance bands: 90%+ good, 75–90% needs attention, below 75% low. */
export function attendanceStatus(p: number | null | undefined): Status | undefined {
  if (p == null) return undefined;
  return p >= 90 ? 'good' : p >= 75 ? 'warning' : 'critical';
}

export const STATUS_LABEL: Record<Status, string> = { good: 'Good', warning: 'Needs attention', critical: 'Low' };

export function StatusIcon({ status, size = 15 }: { status?: Status; size?: number }) {
  if (!status) return null;
  const Icon = status === 'good' ? CheckCircle2 : status === 'warning' ? AlertTriangle : XCircle;
  return (
    <span className={`status-icon ${status}`} role="img" aria-label={STATUS_LABEL[status]} title={STATUS_LABEL[status]}>
      <Icon size={size} aria-hidden />
    </span>
  );
}

/* ------------------------------------------------------------------ KPI tile */
export function Kpi({ label, value, sub, icon, children, loading = false }: {
  label: string; value: ReactNode; sub?: ReactNode; icon?: ReactNode; children?: ReactNode;
  /** While loading, show placeholders instead of a misleading 0. */
  loading?: boolean;
}) {
  return (
    <div className="kpi" aria-busy={loading || undefined}>
      <div className="kpi-head"><span>{label}</span>{icon && <span className="kpi-icon" aria-hidden>{icon}</span>}</div>
      <div className="kpi-value">{loading ? <span className="skeleton skeleton-inline" style={{ width: '3.5em', height: '0.9em' }} aria-label="Loading" /> : value}</div>
      {loading ? <div className="kpi-sub"><span className="skeleton skeleton-inline" style={{ width: '8em', height: '0.8em' }} aria-hidden /></div> : sub && <div className="kpi-sub">{sub}</div>}
      {!loading && children}
    </div>
  );
}

/* ------------------------------------------------------------------ Meter */
export function Meter({ value, max = 100, status, size, label }: {
  value: number; max?: number; status?: Status; size?: 'lg'; label?: string;
}) {
  const w = max > 0 ? Math.max(0, Math.min(100, (value / max) * 100)) : 0;
  return (
    <div className={`meter ${status ?? ''} ${size ?? ''}`} role="meter" aria-valuemin={0} aria-valuemax={max} aria-valuenow={value} aria-label={label}>
      <span style={{ width: `${w}%` }} />
    </div>
  );
}

export type MeterItem = { key: string; name: string; value: number | null; max?: number; figure?: string; tip?: string; status?: Status };

/** Several ratios, one per named row (e.g. attendance % by class). */
export function MeterList({ items, empty = 'No data yet.', loading = false }: { items: MeterItem[]; empty?: string; loading?: boolean }) {
  if (loading) return <SkeletonRows rows={4} height={14} />;
  if (items.length === 0) return <p className="muted" style={{ margin: 0 }}>{empty}</p>;
  return (
    <div className="meter-list">
      {items.map((it) => (
        <div className="meter-row" key={it.key} data-tip={it.tip} tabIndex={it.tip ? 0 : undefined}>
          <span className="name" title={it.name}>{it.name}</span>
          {it.value == null ? <span className="muted" style={{ fontSize: '0.8rem' }}>Not marked</span>
            : <Meter value={it.value} max={it.max ?? 100} status={it.status} label={it.name} />}
          <span className="figure">{it.status && <StatusIcon status={it.status} size={14} />}{it.figure ?? (it.value == null ? '—' : `${it.value}%`)}</span>
        </div>
      ))}
    </div>
  );
}

/* ------------------------------------------------------------------ Bar list */
export type BarItem = { key: string; name: string; parts: number[]; label?: string; tip?: string };

/**
 * Horizontal bars on one baseline. One part = ranked bars; several parts = stacked
 * segments (2px gap) in series order. The value at the tip is one number (the total
 * unless `label` says otherwise).
 */
export function BarList({ items, colors = SERIES, format = (n: number) => n.toLocaleString('en-IN'), empty = 'No data yet.', loading = false }: {
  items: BarItem[]; colors?: string[]; format?: (n: number) => string; empty?: string; loading?: boolean;
}) {
  if (loading) return <SkeletonRows rows={4} height={14} />;
  if (items.length === 0) return <p className="muted" style={{ margin: 0 }}>{empty}</p>;
  const max = Math.max(1, ...items.map((i) => i.parts.reduce((a, b) => a + b, 0)));
  return (
    <div className="bar-list">
      {items.map((it) => {
        const total = it.parts.reduce((a, b) => a + b, 0);
        return (
          <div className="bar-row" key={it.key} data-tip={it.tip} tabIndex={it.tip ? 0 : undefined}>
            <span className="name" title={it.name}>{it.name}</span>
            <span className="bar-track">
              <span className="bar-fill" style={{ width: `calc(${(total / max) * 100}% - 70px)` }}>
                {it.parts.map((p, i) => p > 0 && (
                  <span key={i} style={{ flex: `${p} 0 0`, background: colors[i % colors.length] }} />
                ))}
              </span>
              <span className="bar-value">{it.label ?? format(total)}</span>
            </span>
          </div>
        );
      })}
    </div>
  );
}

/* ------------------------------------------------------------------ Column chart */
export type ColumnItem = { key: string; label: string; value: number; tip?: string };

/**
 * Vertical columns over time, one series, one axis (0–max). Optional dashed reference
 * line (e.g. an attendance threshold). Only every n-th x label is printed so they never collide.
 */
export function ColumnChart({ items, max = 100, unit = '%', reference, color = SERIES[0], height = 170, empty = 'No data yet.', loading = false }: {
  items: ColumnItem[]; max?: number; unit?: string; reference?: { value: number; label: string };
  color?: string; height?: number; empty?: string; loading?: boolean;
}) {
  if (loading) return <div className="skeleton" style={{ height }} aria-label="Loading" role="status" />;
  if (items.length === 0) return <p className="muted" style={{ margin: 0 }}>{empty}</p>;
  const every = Math.max(1, Math.ceil(items.length / 8));
  const ticks = [0, max / 2, max];
  return (
    <div className="col-chart" style={{ ['--h' as any]: `${height}px` }}>
      <div className="col-axis" aria-hidden>
        {ticks.slice().reverse().map((t) => <span key={t}>{Math.round(t)}{unit}</span>)}
      </div>
      <div className="col-plot">
        {ticks.map((t) => <i key={t} className="col-grid" style={{ bottom: `${(t / max) * 100}%` }} />)}
        {reference && (
          <i className="col-ref" style={{ bottom: `${(reference.value / max) * 100}%` }} title={reference.label} />
        )}
        <div className="col-bars" role="img" aria-label={items.map((i) => `${i.label}: ${i.value}${unit}`).join(', ')}>
          {items.map((it) => (
            <span key={it.key} className="col" data-tip={it.tip ?? `${it.label}: ${it.value}${unit}`} tabIndex={0}>
              <span className="col-fill" style={{ height: `${Math.max(0, Math.min(100, (it.value / max) * 100))}%`, background: color }} />
            </span>
          ))}
        </div>
        <div className="col-labels" aria-hidden>
          {items.map((it, i) => {
            const last = items.length - 1;
            // Every n-th label, and always the last; drop an n-th label that would crowd the last.
            const show = i === last || (i % every === 0 && last - i >= every);
            return <span key={it.key}>{show ? it.label : ''}</span>;
          })}
        </div>
      </div>
    </div>
  );
}

/* ------------------------------------------------------------------ Segmented bar */
export type Segment = { key: string; name: string; value: number; color: string; darkInk?: boolean };

/** One whole split into ≤6 parts, read at a glance. Shares print on the blocks where they fit. */
export function SegmentedBar({ segments }: { segments: Segment[] }) {
  const total = segments.reduce((a, s) => a + s.value, 0);
  if (total === 0) return <p className="muted" style={{ margin: 0 }}>Nothing to show yet.</p>;
  return (
    <div className="seg-bar" role="img" aria-label={segments.map((s) => `${s.name}: ${s.value}`).join(', ')}>
      {segments.filter((s) => s.value > 0).map((s) => {
        const share = (s.value / total) * 100;
        return (
          <span key={s.key} className={s.darkInk ? 'dark-ink' : ''} style={{ flex: `${s.value} 0 0`, background: s.color }}
            data-tip={`${s.name}: ${s.value} (${Math.round(share)}%)`} tabIndex={0}>
            {share >= 12 ? s.value : ''}
          </span>
        );
      })}
    </div>
  );
}

export function Legend({ items }: { items: { name: string; color: string }[] }) {
  return (
    <div className="legend">
      {items.map((i) => <span key={i.name}><i style={{ background: i.color }} />{i.name}</span>)}
    </div>
  );
}

/* ------------------------------------------------------------------ Chart card */
export type TableView = { columns: string[]; rows: (string | number)[][]; numeric?: boolean[] };

/** A titled card holding a chart, with a Chart / Table switch so every value is readable without hovering. */
export function ChartCard({ title, subtitle, legend, table, actions, className = '', children }: {
  title: string; subtitle?: string; legend?: ReactNode; table?: TableView; actions?: ReactNode; className?: string; children: ReactNode;
}) {
  const [asTable, setAsTable] = useState(false);
  return (
    <section className={`chart-card ${className}`}>
      <div className="chart-card-head">
        <div>
          <h3>{title}</h3>
          {subtitle && <p>{subtitle}</p>}
        </div>
        <div className="chart-card-tools">
          {actions}
          {table && (
            <button type="button" className="link-button" onClick={() => setAsTable((v) => !v)} aria-pressed={asTable}>
              {asTable ? 'Chart' : 'Table'}
            </button>
          )}
        </div>
      </div>
      {asTable && table ? (
        <div className="table-wrap">
          <table className="module-table">
            <thead><tr>{table.columns.map((c, i) => <th key={c} className={table.numeric?.[i] ? 'num' : ''}>{c}</th>)}</tr></thead>
            <tbody>
              {table.rows.map((r, ri) => (
                <tr key={ri}>{r.map((c, ci) => <td key={ci} className={table.numeric?.[ci] ? 'num' : ''}>{c}</td>)}</tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <>
          {legend}
          {children}
        </>
      )}
    </section>
  );
}
