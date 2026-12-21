import { Check, X, Clock, AlarmClock, CircleDot } from 'lucide-react';
import type { AbsenceReason, AttendanceStatus } from '../../api';

/** How each mark looks everywhere: register buttons, calendars and the month grid. */
export const ATT: Record<AttendanceStatus, { label: string; short: string; icon: typeof Check; cls: string }> = {
  PRESENT: { label: 'Present', short: 'P', icon: Check, cls: 'present' },
  LATE: { label: 'Late', short: 'LT', icon: AlarmClock, cls: 'late' },
  HALF_DAY: { label: 'Half day', short: '½', icon: CircleDot, cls: 'halfday' },
  ABSENT: { label: 'Absent', short: 'A', icon: X, cls: 'absent' },
  LEAVE: { label: 'Leave', short: 'L', icon: Clock, cls: 'leave' }
};

export const ATT_ORDER: AttendanceStatus[] = ['PRESENT', 'LATE', 'HALF_DAY', 'ABSENT', 'LEAVE'];

export const REASONS: { value: AbsenceReason; label: string }[] = [
  { value: 'SICK', label: 'Unwell' },
  { value: 'FAMILY', label: 'Family reason' },
  { value: 'TRAVEL', label: 'Travelling' },
  { value: 'FESTIVAL', label: 'Festival / function' },
  { value: 'OTHER', label: 'Other' },
  { value: 'NOT_INFORMED', label: 'Not informed' }
];
export const reasonLabel = (r?: string | null) => REASONS.find((x) => x.value === r)?.label ?? null;

/** "09:25:00" → "9:25 am". */
export function timeLabel(t?: string | null): string | null {
  if (!t) return null;
  const [h, m] = t.split(':').map(Number);
  return `${((h + 11) % 12) + 1}:${String(m).padStart(2, '0')} ${h < 12 ? 'am' : 'pm'}`;
}
