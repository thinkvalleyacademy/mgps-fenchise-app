import { RotateCcw } from 'lucide-react';

/**
 * Three distinct states for anything that loads: loading (skeletons, never a false
 * "0" or "nothing yet"), genuinely empty, and failed (with Retry).
 */

/** Placeholder lines shaped like a list while it loads. */
export function SkeletonRows({ rows = 4, height = 18, label = 'Loading' }: { rows?: number; height?: number; label?: string }) {
  return (
    <div className="skeleton-rows" role="status" aria-live="polite" aria-label={label}>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="skeleton" style={{ height, width: `${92 - (i % 3) * 14}%` }} />
      ))}
      <span className="sr-only">{label}…</span>
    </div>
  );
}

/** A short placeholder for one value, e.g. a KPI number. */
export function SkeletonText({ width = '4.5em', height = '1em' }: { width?: string; height?: string }) {
  return <span className="skeleton skeleton-inline" style={{ width, height }} aria-hidden />;
}

/** Load failed: say so plainly and offer to try again. */
export function ErrorState({ message, onRetry }: { message?: string | null; onRetry?: () => void }) {
  return (
    <div className="error-state" role="alert">
      <span>{message || 'Could not load this. Check your connection and try again.'}</span>
      {onRetry && <button type="button" className="secondary small" onClick={onRetry}><RotateCcw size={14} aria-hidden /> Retry</button>}
    </div>
  );
}
