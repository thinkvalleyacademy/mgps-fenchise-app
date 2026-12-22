import type { Enquiry, EnquirySource, EnquiryStatus } from '../../types';

export const STAGE: Record<EnquiryStatus, { label: string; pill: string }> = {
  NEW: { label: 'New', pill: 'pending' },
  CONTACTED: { label: 'Contacted', pill: 'inactive' },
  VISIT_SCHEDULED: { label: 'Visit booked', pill: 'inactive' },
  VISITED: { label: 'Visited', pill: 'inactive' },
  ADMITTED: { label: 'Admitted', pill: 'active' },
  CLOSED: { label: 'Closed', pill: 'locked' }
};
export const STAGE_ORDER: EnquiryStatus[] = ['NEW', 'CONTACTED', 'VISIT_SCHEDULED', 'VISITED', 'ADMITTED', 'CLOSED'];

export const SOURCE: Record<EnquirySource, string> = {
  WEBSITE: 'Website', WALK_IN: 'Walk-in', PHONE: 'Phone call', WHATSAPP: 'WhatsApp', REFERRAL: 'Referral',
  SOCIAL: 'Social media', EVENT: 'Event / camp', OTHER: 'Other'
};
export const SOURCE_ORDER: EnquirySource[] = ['WALK_IN', 'PHONE', 'WHATSAPP', 'REFERRAL', 'WEBSITE', 'SOCIAL', 'EVENT', 'OTHER'];

export const stageOf = (e: Pick<Enquiry, 'status'>): EnquiryStatus => (e.status ?? 'NEW') as EnquiryStatus;
export const isOpen = (e: Pick<Enquiry, 'status'>) => !['ADMITTED', 'CLOSED'].includes(stageOf(e));

export function isoToday(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
export const addDays = (iso: string, n: number) => {
  const d = new Date(`${iso}T00:00:00`);
  d.setDate(d.getDate() + n);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
};
export const dayLabel = (iso?: string | null) => (iso ? new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '');
export const dateTime = (iso: string) => new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
export const ageLabel = (days?: number) => (days == null ? '' : days === 0 ? 'Today' : days === 1 ? '1 day' : `${days} days`);
export const hoursLabel = (h?: number | null) => (h == null ? '—' : h < 1 ? `${Math.round(h * 60)} min` : h < 48 ? `${Math.round(h * 10) / 10} h` : `${Math.round(h / 24)} days`);
/** "9876543210" → "98765 43210" */
export const phoneLabel = (m: string) => (/^\d{10}$/.test(m) ? `${m.slice(0, 5)} ${m.slice(5)}` : m);
export const whatsappLink = (m: string) => `https://wa.me/91${m.replace(/\D/g, '').slice(-10)}`;

/** "Mother's Goose Play School - Sonbhadra" → "Sonbhadra". */
export function shortBranch(name?: string | null): string {
  if (!name) return '';
  const tail = name.split(/\s[-–]\s/).pop()?.trim();
  return tail || name;
}

/** Splits "Aarav Kumar Singh" into first and last for the admission form. */
export function splitName(name?: string | null): { firstName: string; lastName: string } {
  const parts = (name ?? '').trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return { firstName: '', lastName: '' };
  return { firstName: parts[0], lastName: parts.slice(1).join(' ') };
}
