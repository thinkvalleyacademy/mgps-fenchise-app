export type SchoolStatus = 'ACTIVE' | 'INACTIVE' | 'SUSPENDED';

export interface SubscriptionPlan {
  planId: string;
  planName: string;
  description?: string;
  maxStudents?: number;
  maxStaff?: number;
  maxUsers?: number;
  monthlyPrice?: string;
  isActive?: boolean;
  billingCycle?: BillingCycle;
  trialDays?: number;
  gstRate?: string;
  modules?: string[];
  features?: string;
  branchCount?: number;
}

export type BillingCycle = 'MONTHLY' | 'QUARTERLY' | 'HALF_YEARLY' | 'YEARLY';

export interface SubscriptionPlanDraft {
  planName: string;
  description?: string;
  maxStudents?: number;
  maxStaff?: number;
  maxUsers?: number;
  monthlyPrice?: string;
  isActive?: boolean;
  billingCycle?: BillingCycle;
  trialDays?: number;
  gstRate?: string;
  modules?: string[];
  features?: string;
}

export interface SchoolSummary {
  schoolId: string;
  name: string;
  adminEmail: string;
  adminPhone?: string;
  city?: string;
  state?: string;
  databaseName: string;
  logoUrl?: string;
  themeColor?: string | null;
  status: SchoolStatus;
  subscriptionPlan?: SubscriptionPlan;
  createdAt?: string;
  updatedAt?: string;
  address?: string;
  postalCode?: string;
  profile?: SchoolProfile;
}

/** Branch onboarding details (#43). Status fields are read-only. */
export interface SchoolProfile {
  code?: string;
  ownerName?: string;
  ownerPhone?: string;
  ownerEmail?: string;
  principalName?: string;
  territory?: string;
  gstin?: string;
  capacity?: number | null;
  timezone?: string;
  language?: string;
  statusReason?: string;
  statusChangedAt?: string;
  statusChangedBy?: string;
}

export interface SchoolFacets {
  total: number;
  byStatus: Record<SchoolStatus, number>;
  cities: string[];
  plans: { planId: string; planName: string }[];
  statusMeaning: Record<SchoolStatus, string>;
}

export interface SchoolPage {
  content: SchoolSummary[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface CodeCheck {
  available: boolean;
  code?: string;
  usedBy?: string;
  problem?: string;
  suggestion?: string;
}

export interface SchoolRegistrationPayload {
  name: string;
  adminEmail: string;
  adminPhone: string;
  address: string;
  city: string;
  state: string;
  postalCode: string;
  logoUrl: string;
  /** Brand colour #RRGGBB; empty = default MGPS theme. */
  themeColor?: string;
  subscriptionPlanId: string;
  profile?: SchoolProfile;
  /** First session (yyyy-mm-dd); defaults to the April–March session. Create only. */
  sessionStart?: string;
  sessionEnd?: string;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
  profile: AuthProfile;
  /** Password was right; an authenticator code is still needed (then POST /auth/login/2fa). */
  twoFactorRequired?: boolean;
  challengeToken?: string;
}

export interface AuthProfile {
  userId: string;
  schoolId?: string;
  firstName: string;
  lastName: string;
  email: string;
  phone?: string;
  role: string;
  /** Primary role plus any additional roles. */
  roles?: string[];
  additionalRoles?: string[];
  status: string;
  lastLoginAt?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface SuperAdminSetupPayload {
  firstName: string;
  lastName: string;
  email: string;
  phone: string;
  password: string;
  /** One-time token from the server's SETUP_TOKEN env var; sent as a header, never in the body. */
  setupToken?: string;
}

export interface SuperAdminStatus {
  hasSuperAdmin: boolean;
}

export interface TenantActivity {
  id: string;
  schoolId?: string;
  actorEmail?: string;
  action: string;
  entityType?: string;
  entityId?: string;
  details?: string;
  createdAt: string;
}

export interface TenantSchoolOverview {
  school: {
    schoolId: string;
    schoolName: string;
    adminEmail?: string;
    adminPhone?: string;
    city?: string;
    state?: string;
    postalCode?: string;
    status?: string;
    databaseName?: string;
    logoUrl?: string;
    themeColor?: string | null;
    subscriptionPlanId?: string;
    subscriptionPlanName?: string;
    maxStudents?: number;
    maxStaff?: number;
    maxUsers?: number;
    monthlyPrice?: number;
  };
  dashboard?: {
    students: number;
    staff: number;
    users: number;
    classes: number;
    sessions: number;
    studentAttendanceRecords: number;
    staffAttendanceRecords: number;
    attendanceCoveragePercent: number;
  };
  users: AuthProfile[];
  activity: TenantActivity[];
}

export interface Enquiry {
  id: string;
  fullName: string;
  /** Optional — parents may leave only a phone number. */
  email?: string | null;
  mobileNumber: string;
  studentClass: string;
  query: string;
  createdAt: string;
  status?: EnquiryStatus;
  notes?: string | null;
  updatedAt?: string;
  stageLabel?: string;
  /** The branch it belongs to; null while head office hasn't routed it (#42). */
  schoolId?: string | null;
  branchName?: string | null;
  source?: EnquirySource;
  childName?: string | null;
  childDob?: string | null;
  ownerUserId?: string | null;
  ownerName?: string | null;
  nextFollowUp?: string | null;
  lostReason?: string | null;
  firstContactAt?: string | null;
  duplicateOf?: string | null;
  convertedStudentId?: string | null;
  convertedAt?: string | null;
  ageDays?: number;
  firstResponseOverdue?: boolean;
  followUpDue?: boolean;
  responseHours?: number | null;
}

export type EnquiryStatus = 'NEW' | 'CONTACTED' | 'VISIT_SCHEDULED' | 'VISITED' | 'ADMITTED' | 'CLOSED';
export type EnquirySource = 'WEBSITE' | 'WALK_IN' | 'PHONE' | 'WHATSAPP' | 'REFERRAL' | 'SOCIAL' | 'EVENT' | 'OTHER';

// ------------------------------------------------------------------ Franchise billing (#39)

export type SubscriptionDisplayStatus = 'TRIAL' | 'ACTIVE' | 'OVERDUE' | 'CANCELLED' | 'NOT_SET_UP';
export type InvoiceStatus = 'DUE' | 'PARTIAL' | 'PAID' | 'VOID' | 'OVERDUE';

export interface BranchBilling {
  schoolId: string;
  name: string;
  code?: string;
  city?: string;
  branchStatus: SchoolStatus;
  gstin?: string;
  plan: { planId?: string; planName?: string; monthlyPrice?: number; gstRate?: number };
  subscription: {
    id?: string;
    status?: 'TRIAL' | 'ACTIVE' | 'CANCELLED';
    displayStatus: SubscriptionDisplayStatus;
    cycle?: BillingCycle;
    cycleLabel?: string;
    trialEndsOn?: string;
    currentPeriodStart?: string;
    currentPeriodEnd?: string;
    invoicedThrough?: string;
    nextInvoiceOn?: string;
    nextPeriodStart?: string;
    nextAmount?: number;
    notes?: string;
  };
  usage: { students?: number; staff?: number; users?: number; maxStudents?: number; maxStaff?: number; maxUsers?: number; overLimit?: boolean; unavailable?: boolean };
  outstanding: number;
  overdue: number;
  daysOverdue: number;
  reminderStage: number;
  suggestHold: boolean;
  invoices?: InvoiceSummary[];
  payments?: BillingPayment[];
  canManage?: boolean;
}

export interface BillingOverview {
  today: string;
  kpis: {
    monthlyRecurring: number; outstanding: number; overdue: number; overdueBranches: number;
    collectedThisMonth: number; trialsEndingSoon: number; renewalsNext30Days: number; overLimitBranches: number;
  };
  branches: BranchBilling[];
  canManage: boolean;
}

export interface InvoiceSummary {
  id: string;
  number: string;
  schoolId: string;
  schoolName: string;
  planName: string;
  cycle: BillingCycle;
  periodStart: string;
  periodEnd: string;
  issuedOn: string;
  dueOn: string;
  taxable: number;
  total: number;
  paid: number;
  outstanding: number;
  status: InvoiceStatus;
  displayStatus: InvoiceStatus;
  daysOverdue: number;
  voidReason?: string;
}

export interface InvoiceDetail extends InvoiceSummary {
  schoolGstin?: string;
  schoolAddress?: string;
  gstRate: number;
  cgst: number;
  sgst: number;
  igst: number;
  createdBy?: string;
  seller: { name: string; gstin?: string; address?: string; sac?: string };
  payments: BillingPayment[];
}

export interface BillingPayment {
  id: string;
  invoiceId: string;
  invoiceNumber?: string;
  amount: number;
  paidOn: string;
  method: 'UPI' | 'BANK' | 'CHEQUE' | 'CASH';
  methodLabel: string;
  reference?: string;
  note?: string;
  recordedBy?: string;
}

export interface PlanOptions {
  modules: string[];
  cycles: { value: BillingCycle; label: string; months: number }[];
}
