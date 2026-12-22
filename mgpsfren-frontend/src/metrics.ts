/**
 * One definition per number that appears on more than one screen, so a dashboard tile
 * and the screen it links to always agree.
 */
import type { Enquiry } from './types';

/* ---------------------------------------------------------------- dates */

function isoOf(d: Date): string {
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

/**
 * "Last N days" always means N calendar days ending today, today included:
 * last 30 days = today minus 29 days through today. The server's head-office report
 * uses the same window.
 */
export function lastDays(n: number): { from: string; to: string; label: string } {
  const to = new Date();
  const from = new Date();
  from.setDate(from.getDate() - (n - 1));
  return { from: isoOf(from), to: isoOf(to), label: `Last ${n} days` };
}

/** Attendance percentages on dashboards cover this many days. */
export const ATTENDANCE_WINDOW_DAYS = 30;
/** Children below this attendance are flagged for a call home. */
export const LOW_ATTENDANCE_PERCENT = 75;

/* ---------------------------------------------------------------- enquiries */

export type EnquiryCounts = {
  new: number;
  followUp: number;
  admitted: number;
  closed: number;
  /** Still being worked on: new + in follow-up. */
  open: number;
  total: number;
};

/** An enquiry with no status yet counts as New. */
export const enquiryStatus = (e: Pick<Enquiry, 'status'>) => e.status ?? 'NEW';

export function isOpenEnquiry(e: Pick<Enquiry, 'status'>): boolean {
  const s = enquiryStatus(e);
  return s !== 'ADMITTED' && s !== 'CLOSED';
}

/** Counts that always add up: new + followUp + admitted + closed = total. */
export function enquiryCounts(list: Pick<Enquiry, 'status'>[]): EnquiryCounts {
  const c = { new: 0, followUp: 0, admitted: 0, closed: 0 };
  for (const e of list) {
    const s = enquiryStatus(e);
    if (s === 'ADMITTED') c.admitted++;
    else if (s === 'CLOSED') c.closed++;
    else if (s === 'CONTACTED' || s === 'VISIT_SCHEDULED' || s === 'VISITED') c.followUp++;
    else c.new++;
  }
  return { ...c, open: c.new + c.followUp, total: list.length };
}
