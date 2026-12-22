import type { BillingCycle, InvoiceStatus, SubscriptionDisplayStatus } from '../../types';

/** ₹4,999.00 — invoices show paise. */
export const rupees = (n: number | string | null | undefined) =>
  `₹${Number(n ?? 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;

/** ₹4,999 — whole rupees for tiles and prices. */
export const rupeesShort = (n: number | string | null | undefined) => `₹${Math.round(Number(n ?? 0)).toLocaleString('en-IN')}`;

export const CYCLE: Record<BillingCycle, { label: string; per: string; months: number }> = {
  MONTHLY: { label: 'Monthly', per: 'month', months: 1 },
  QUARTERLY: { label: 'Quarterly', per: 'quarter', months: 3 },
  HALF_YEARLY: { label: 'Half-yearly', per: 'half-year', months: 6 },
  YEARLY: { label: 'Yearly', per: 'year', months: 12 }
};

export const SUB_STATUS: Record<SubscriptionDisplayStatus, { label: string; pill: string }> = {
  TRIAL: { label: 'Free trial', pill: 'info' },
  ACTIVE: { label: 'Active', pill: 'active' },
  OVERDUE: { label: 'Overdue', pill: 'suspended' },
  CANCELLED: { label: 'Cancelled', pill: 'inactive' },
  NOT_SET_UP: { label: 'Not set up', pill: 'inactive' }
};

export const INV_STATUS: Record<InvoiceStatus, { label: string; pill: string }> = {
  DUE: { label: 'Due', pill: 'due-soft' },
  PARTIAL: { label: 'Part paid', pill: 'due-soft' },
  OVERDUE: { label: 'Overdue', pill: 'suspended' },
  PAID: { label: 'Paid', pill: 'active' },
  VOID: { label: 'Cancelled', pill: 'inactive' }
};

export const METHODS = [
  { value: 'UPI', label: 'UPI' },
  { value: 'BANK', label: 'Bank transfer' },
  { value: 'CHEQUE', label: 'Cheque' },
  { value: 'CASH', label: 'Cash' }
] as const;

export function day(iso?: string | null) {
  if (!iso) return '—';
  const d = new Date(iso.length === 10 ? `${iso}T00:00:00` : iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
}

export function period(start?: string, end?: string) {
  if (!start || !end) return '—';
  const s = new Date(`${start}T00:00:00`), e = new Date(`${end}T00:00:00`);
  const sameYear = s.getFullYear() === e.getFullYear();
  const f = (d: Date, y: boolean) => d.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', ...(y ? { year: 'numeric' } : {}) });
  return `${f(s, !sameYear)} – ${f(e, true)}`;
}

export function todayIso() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export function shortBranch(name: string) {
  return name.replace(/^Mother'?s Goose Play School\s*[-–—]\s*/i, '');
}
