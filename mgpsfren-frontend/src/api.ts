import type {
  SchoolRegistrationPayload,
  SchoolSummary,
  SchoolFacets,
  SchoolPage,
  CodeCheck,
  BillingOverview,
  BranchBilling,
  InvoiceSummary,
  InvoiceDetail,
  PlanOptions,
  SubscriptionPlan,
  SubscriptionPlanDraft,
  SuperAdminSetupPayload,
  SuperAdminStatus,
  AuthResponse,
  AuthProfile,
  TenantSchoolOverview,
  Enquiry,
  EnquirySource,
  EnquiryStatus,
  SchoolStatus
} from './types';

const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, '') ?? 'http://localhost:8080/api';

/**
 * School logos are now served from disk via `/files/...` rather than stored
 * as base64. Prefix a relative reference with the API origin; pass `data:`
 * URLs and already-absolute URLs (old rows) through unchanged.
 */
export function resolveLogoUrl(logoUrl: string | null | undefined): string | undefined {
  if (!logoUrl) return undefined;
  if (logoUrl.startsWith('data:') || /^https?:\/\//i.test(logoUrl)) return logoUrl;
  return `${apiBaseUrl}${logoUrl.startsWith('/') ? '' : '/'}${logoUrl}`;
}

let authToken: string | null = null;

export function setAuthToken(token: string | null) {
  authToken = token;
  myAccessCache = null;
}

// ---- Session persistence ----------------------------------------------------
// The session lives in sessionStorage: it survives a page reload but is cleared
// when the tab is closed. On a 401 the access token is refreshed once with the
// refresh token; if that fails the app is told the session expired.

const SESSION_KEY = 'mgps-session';
type StoredSession = { accessToken: string; refreshToken: string; profile: AuthProfile };
let refreshToken: string | null = null;
let refreshInFlight: Promise<boolean> | null = null;
let onSessionChanged: ((session: StoredSession | null) => void) | null = null;

export function saveSession(response: { accessToken: string; refreshToken?: string; profile: AuthProfile }) {
  authToken = response.accessToken;
  refreshToken = response.refreshToken ?? null;
  myAccessCache = null;
  try {
    sessionStorage.setItem(SESSION_KEY, JSON.stringify({
      accessToken: response.accessToken, refreshToken: refreshToken ?? '', profile: response.profile
    }));
  } catch { /* storage disabled: session stays in memory only */ }
}

export function restoreSession(): StoredSession | null {
  try {
    const raw = sessionStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const session = JSON.parse(raw) as StoredSession;
    if (!session.accessToken || !session.profile) return null;
    authToken = session.accessToken;
    refreshToken = session.refreshToken || null;
    return session;
  } catch {
    return null;
  }
}

export function clearSession() {
  authToken = null;
  refreshToken = null;
  myAccessCache = null;
  try { sessionStorage.removeItem(SESSION_KEY); } catch { /* ignore */ }
}

/** App registers this to update its state after a silent refresh, or log out (null) when it fails. */
export function onSessionChange(listener: ((session: StoredSession | null) => void) | null) {
  onSessionChanged = listener;
}

/** Revokes both tokens on the server (best effort) and clears the local session. */
export async function logoutSession(): Promise<void> {
  const access = authToken;
  const refresh = refreshToken;
  clearSession();
  if (!access && !refresh) return;
  try {
    await fetch(`${apiBaseUrl}/auth/logout`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ accessToken: access, refreshToken: refresh })
    });
  } catch { /* offline: tokens simply expire */ }
}

async function tryRefresh(): Promise<boolean> {
  if (!refreshToken) return false;
  if (!refreshInFlight) {
    refreshInFlight = (async () => {
      try {
        const res = await fetch(`${apiBaseUrl}/auth/refresh`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken })
        });
        if (!res.ok) return false;
        const data = unwrapResponse<AuthResponse>(await res.json());
        saveSession(data);
        onSessionChanged?.({ accessToken: data.accessToken, refreshToken: data.refreshToken, profile: data.profile });
        return true;
      } catch {
        return false;
      } finally {
        setTimeout(() => { refreshInFlight = null; }, 0);
      }
    })();
  }
  return refreshInFlight;
}

type ApiResponse<T> = {
  success?: boolean;
  message?: string;
  data?: T;
};

/** The API wraps errors as {"message": "..."}; show that sentence, not the raw JSON. */
/** A sentence for people, never a raw server body, code (NOT_FOUND) or stack. */
export function errorMessage(text: string, status: number): string {
  let parsed = false;
  try {
    const body = JSON.parse(text);
    parsed = true;
    const message = body?.message || body?.error?.message || (typeof body?.error === 'string' ? body.error : null);
    // Codes like NOT_FOUND or Bad Request are not sentences.
    if (typeof message === 'string' && message.trim() && !/^[A-Z_]+$/.test(message.trim()) && !/^(Bad Request|Not Found|Forbidden|Internal Server Error|Unauthorized)$/i.test(message.trim())) return message;
  } catch { /* not JSON */ }
  if (status === 403) return 'You don’t have permission to do that.';
  if (status === 404) return 'That could not be found. It may have been removed.';
  if (status === 429) return 'Too many tries. Wait a minute and try again.';
  if (status >= 500) return 'The server had a problem. Please try again in a moment.';
  const plain = !parsed && text && text.length < 200 && !/[<{]/.test(text) ? text : null;
  return plain ?? `Something went wrong (error ${status}). Please try again.`;
}

function unwrapResponse<T>(payload: ApiResponse<T> | T): T {
  if (payload && typeof payload === 'object' && 'data' in payload) {
    return (payload as ApiResponse<T>).data as T;
  }

  return payload as T;
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...(init?.headers as Record<string, string> ?? {})
  };

  if (authToken) {
    headers['Authorization'] = `Bearer ${authToken}`;
  }

  let response = await fetch(`${apiBaseUrl}${path}`, {
    ...init,
    headers
  });

  if (response.status === 401 && authToken && !path.startsWith('/auth/') && supportInfo()) {
    // The support view ended or ran out (#40): go back to the head office session, not the login page.
    leaveSupport();
    throw new Error('The support view has ended.');
  }

  if (response.status === 401 && authToken && !path.startsWith('/auth/')) {
    if (await tryRefresh()) {
      headers['Authorization'] = `Bearer ${authToken}`;
      response = await fetch(`${apiBaseUrl}${path}`, { ...init, headers });
    }
    if (response.status === 401) {
      clearSession();
      onSessionChanged?.(null);
      throw new Error('Your session has expired. Please log in again.');
    }
  }

  if (!response.ok) {
    const text = await response.text();
    throw new Error(errorMessage(text, response.status));
  }

  return unwrapResponse<T>(await response.json());
}

export async function fetchSchools(): Promise<SchoolSummary[]> {
  const response = await request<{ content?: SchoolSummary[] } | SchoolSummary[]>('/schools?size=100');

  if (Array.isArray(response)) {
    return response;
  }

  return response.content ?? [];
}

/** The branch list (#43): search, filters, sort and paging on the server. */
export async function searchSchools(params: { q?: string; status?: string; planId?: string; city?: string; sort?: string; page?: number; size?: number }): Promise<SchoolPage> {
  const qs = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') qs.set(k, String(v)); });
  return request(`/schools?${qs.toString()}`);
}

export async function fetchSchoolFacets(): Promise<SchoolFacets> {
  return request('/schools/facets');
}

export async function checkSchoolCode(params: { code?: string; city?: string; name?: string; schoolId?: string }): Promise<CodeCheck> {
  const qs = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => { if (v) qs.set(k, v); });
  return request(`/schools/code-check?${qs.toString()}`);
}

export async function fetchSubscriptionPlans(all = false): Promise<SubscriptionPlan[]> {
  return request(all ? '/subscription-plans?all=true' : '/subscription-plans');
}

export async function fetchPlanOptions(): Promise<PlanOptions> {
  return request('/subscription-plans/modules');
}

export async function createSubscriptionPlan(payload: SubscriptionPlanDraft): Promise<SubscriptionPlan> {
  return request('/subscription-plans', {
    method: 'POST',
    body: JSON.stringify(payload)
  });
}

export async function createSchool(payload: SchoolRegistrationPayload): Promise<unknown> {
  // The backend expects `subscriptionPlanId` as a UUID. Some frontend plan ids
  // are human-friendly keys (e.g. 'growth') — convert non-UUID values to null
  // to avoid deserialization errors on the server.
  const isUuid = (v: any) => typeof v === 'string' && /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/.test(v);
  const planId = isUuid((payload as any).subscriptionPlanId) ? (payload as any).subscriptionPlanId : null;

  return request('/schools', {
    method: 'POST',
    body: JSON.stringify({
      ...payload,
      subscriptionPlanId: planId
    })
  });
}

export async function checkSuperAdminStatus(): Promise<SuperAdminStatus> {
  return request('/setup/superadmin');
}

export async function registerSuperAdmin(payload: SuperAdminSetupPayload): Promise<AuthResponse> {
  const { setupToken, ...body } = payload;
  return request('/setup/superadmin', {
    method: 'POST',
    headers: setupToken ? { 'X-Setup-Token': setupToken } : undefined,
    body: JSON.stringify(body)
  });
}

export async function login(payload: { schoolCode?: string; email: string; password: string }): Promise<AuthResponse> {
  return request('/auth/login', {
    method: 'POST',
    body: JSON.stringify(payload)
  });
}

export async function getSchool(schoolId: string): Promise<SchoolSummary> {
  return request(`/schools/${schoolId}`);
}

export async function getTenantSchoolOverview(schoolId: string): Promise<TenantSchoolOverview> {
  return request(`/schools/${schoolId}/tenant-overview`);
}

export async function updateSchool(schoolId: string, payload: Partial<SchoolRegistrationPayload>): Promise<SchoolSummary> {
  return request(`/schools/${schoolId}`, {
    method: 'PUT',
    body: JSON.stringify(payload)
  });
}

export async function updateSchoolTheme(schoolId: string, themeColor: string): Promise<{ themeColor: string | null }> {
  return request(`/schools/${schoolId}/theme`, { method: 'PUT', body: JSON.stringify({ themeColor }) });
}

export async function updateSchoolStatus(schoolId: string, status: SchoolStatus, reason?: string): Promise<SchoolSummary> {
  return request(`/schools/${schoolId}/status`, {
    method: 'PATCH',
    body: JSON.stringify({ status, reason })
  });
}

export async function deleteSchool(schoolId: string): Promise<void> {
  return request(`/schools/${schoolId}`, {
    method: 'DELETE'
  });
}

export async function registerUser(payload: any): Promise<AuthProfile> {
  return request('/users', {
    method: 'POST',
    body: JSON.stringify(payload)
  });
}

export async function fetchUsers(schoolId?: string): Promise<AuthProfile[]> {
  const path = schoolId ? `/users?schoolId=${schoolId}&size=1000` : '/users?size=1000';
  const response = await request<{ content?: AuthProfile[] } | AuthProfile[]>(path);
  if (Array.isArray(response)) return response;
  return response.content ?? [];
}

export async function updateUser(userId: string, payload: any): Promise<AuthProfile> {
  return request(`/users/${userId}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function updateUserStatus(userId: string, payload: { schoolId?: string; status: string }): Promise<AuthProfile> {
  return request(`/users/${userId}/status`, { method: 'PATCH', body: JSON.stringify(payload) });
}

// Personal data: phones arrive masked. Office roles may reveal one child's contact; each reveal is logged.
let personalDataAllowed = false;
export function setPersonalDataAllowed(allowed: boolean) { personalDataAllowed = allowed; }
export function canSeePersonalData(): boolean { return personalDataAllowed; }

export async function revealStudentContact(studentId: string): Promise<{ parentName?: string | null; parentPhone?: string | null; phone?: string | null }> {
  return request(`/students/${studentId}/contact`);
}

// Passwords: people choose their own. Admins share a one-time set-password link.
export type PasswordLink = { token: string; expiresAt: string; firstName?: string; email?: string };

export function passwordLinkUrl(token: string): string {
  return `${window.location.origin}/set-password?token=${encodeURIComponent(token)}`;
}

export type FamilyCoverage = {
  children: number; withParentLogin: number; parentSignedIn: number; parentActive30Days: number;
  withoutParentLogin: { studentId: string; studentName: string; admissionNumber?: string | null; classId?: string | null; className?: string | null }[];
};
export const familyCoverage = (schoolId: string) => request<FamilyCoverage>(`/access/family-coverage?schoolId=${schoolId}`);

export async function createPasswordLink(userId: string, schoolId?: string | null): Promise<PasswordLink> {
  // Head-office logins belong to no school: the link is made without one.
  return request(schoolId ? `/users/${userId}/password-link?schoolId=${schoolId}` : `/users/${userId}/password-link`, { method: 'POST' });
}

/** Emails the set-password link straight to the person; the admin never sees it. */
export async function emailPasswordLink(userId: string, schoolId: string | null | undefined, isNew = false): Promise<{ sent: boolean; sentTo: string; expiresAt: string }> {
  const q = new URLSearchParams({ isNew: String(isNew) });
  if (schoolId) q.set('schoolId', schoolId);
  return request(`/users/${userId}/password-link/email?${q}`, { method: 'POST' });
}

/** Public: asks for a reset email. The answer is the same whether or not the address has a login. */
export async function requestPasswordReset(email: string): Promise<void> {
  await request('/auth/password/forgot', { method: 'POST', body: JSON.stringify({ email }) });
}

/** Public: whether the server can send email (offers "Forgot password" by email). */
export async function passwordResetAvailable(): Promise<boolean> {
  try { return !!(await request<{ available: boolean }>('/auth/password/forgot')).available; } catch { return false; }
}

let emailEnabledPromise: Promise<boolean> | null = null;
/** For signed-in screens: whether "Send by email" can be offered. Asked once per page load. */
export function emailEnabled(): Promise<boolean> {
  if (!emailEnabledPromise) {
    emailEnabledPromise = request<{ emailEnabled?: boolean }>('/head-office/settings/public')
      .then((v) => !!v.emailEnabled).catch(() => false);
  }
  return emailEnabledPromise;
}

export const hoEmailApi = {
  status: () => request<{ enabled: boolean }>('/head-office/email'),
  test: () => request<{ sentTo: string }>('/head-office/email/test', { method: 'POST' }),
  monthlyNow: (month?: string) => request<{ branchEmails: number; headOfficeEmails: number }>(`/head-office/email/monthly-report${month ? `?month=${month}` : ''}`, { method: 'POST' })
};

// ---------------------------------------------------------------- AI assistant (step 3)
export type AiStatus = { available: boolean; reason?: string | null; usedToday: number; dailyLimit: number };
export type AiDraft = { kind: 'notice'; audience: string; title: string; body: string; titleHi: string; bodyHi: string };
export type AiAnswer = { status: 'OK' | 'BUSY' | 'TIMEOUT' | 'ERROR'; answer: string; usedToday: number; dailyLimit: number; drafts?: AiDraft[] };
export type AiSuggestion = { name: string; title: string; question: string };
export type AiTotals = { questions: number; answered: number; busy: number; failed: number; capped: number; modelCalls: number;
  inputTokens: number; outputTokens: number; namesHidden: number; guarded?: number; estimatedUsd: number | null };
export type AiUsageReport = { today: AiTotals; month: AiTotals; days: { date: string; questions: number; tokens: number }[];
  branches: { branch: string; questions: number }[]; limits: { perUser: number; total: number }; pricesSet: boolean; agentConfigured: boolean };
export const aiApi = {
  status: () => request<AiStatus>('/ai/status'),
  suggestions: () => request<AiSuggestion[]>('/ai/suggestions'),
  ask: (question: string) => request<AiAnswer>('/ai/ask', { method: 'POST', body: JSON.stringify({ question }) }),
  usage: () => request<AiUsageReport>('/head-office/ai/usage')
};

// MCP sign-in for outside AI apps (step 8): the consent page and My Account's connected apps.
export type ConnectRequest = { app: string; returnsTo: string; scope: string; allowed: boolean; reason?: string | null; signedInAs: string };
export type ConnectedApp = { id: string; app: string; returnsTo: string; connectedAt: string; lastUsedAt?: string | null };
export const connectApi = {
  request: (token: string) => request<ConnectRequest>(`/oauth/requests/${encodeURIComponent(token)}`),
  approve: (token: string) => request<{ url: string }>(`/oauth/requests/${encodeURIComponent(token)}/approve`, { method: 'POST' }),
  deny: (token: string) => request<{ url: string }>(`/oauth/requests/${encodeURIComponent(token)}/deny`, { method: 'POST' }),
  connections: () => request<ConnectedApp[]>('/oauth/connections'),
  disconnect: (id: string) => request<void>(`/oauth/connections/${id}`, { method: 'DELETE' })
};

export async function fetchRegionalBranches(userId: string): Promise<string[]> {
  return request(`/head-office/users/${userId}/branches`);
}

export async function saveRegionalBranches(userId: string, schoolIds: string[]): Promise<string[]> {
  return request(`/head-office/users/${userId}/branches`, { method: 'PUT', body: JSON.stringify({ schoolIds }) });
}

export async function checkPasswordLink(token: string): Promise<{ valid: boolean; firstName?: string | null; reason?: string | null }> {
  return request('/auth/password/link-status', { method: 'POST', body: JSON.stringify({ token }) });
}

export async function setPasswordWithLink(token: string, newPassword: string): Promise<void> {
  return request('/auth/password/set', { method: 'POST', body: JSON.stringify({ token, newPassword }) });
}

export async function changeOwnPassword(currentPassword: string, newPassword: string): Promise<void> {
  return request('/auth/password/change', { method: 'POST', body: JSON.stringify({ currentPassword, newPassword }) });
}

export async function deleteUser(userId: string, schoolId?: string): Promise<void> {
  const path = schoolId ? `/users/${userId}?schoolId=${schoolId}` : `/users/${userId}`;
  return request(path, { method: 'DELETE' });
}

// Academic Structure
export async function fetchAcademicYears(schoolId: string): Promise<any[]> {
  return request(`/academic/years?schoolId=${schoolId}`);
}

export async function fetchAcademicYearOptions(): Promise<any[]> {
  return request('/academic/years/options');
}

export async function createAcademicYear(payload: any): Promise<any> {
  return request('/academic/years', { method: 'POST', body: JSON.stringify(payload) });
}

export async function activateAcademicYear(yearId: string, schoolId: string): Promise<any> {
  return request(`/academic/years/${yearId}/activate?schoolId=${schoolId}`, { method: 'PATCH' });
}

export async function fetchClasses(schoolId: string, academicYearId?: string): Promise<any[]> {
  const query = academicYearId ? `&academicYearId=${academicYearId}` : '';
  return request(`/academic/classes?schoolId=${schoolId}${query}`);
}

export async function fetchClassOptions(): Promise<any[]> {
  return request('/academic/classes/options');
}

export async function createClass(payload: any): Promise<any> {
  return request('/academic/classes', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchSections(classId: string): Promise<any[]> {
  return request(`/academic/sections?classId=${classId}`);
}

export async function createSection(payload: any): Promise<any> {
  return request('/academic/sections', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchSubjects(classId: string): Promise<any[]> {
  return request(`/academic/subjects?classId=${classId}`);
}

export async function fetchSubjectOptions(): Promise<any[]> {
  return request('/academic/subjects/options');
}

export async function createSubject(payload: any): Promise<any> {
  return request('/academic/subjects', { method: 'POST', body: JSON.stringify(payload) });
}

// Student Management
export async function admitStudent(payload: any): Promise<any> {
  return request('/students/admission', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchStudents(schoolId: string): Promise<any[]> {
  const response = await request<{ content?: any[] } | any[]>(`/students?schoolId=${schoolId}&size=1000`);
  if (Array.isArray(response)) return response;
  return response.content ?? [];
}

export type AttendanceStatus = 'PRESENT' | 'LATE' | 'HALF_DAY' | 'ABSENT' | 'LEAVE';
export type AbsenceReason = 'SICK' | 'FAMILY' | 'TRAVEL' | 'FESTIVAL' | 'OTHER' | 'NOT_INFORMED';

export type ClassAttendanceRow = {
  studentId: string;
  admissionNumber?: string;
  studentName: string;
  sectionName?: string;
  status?: AttendanceStatus | null;
  remarks?: string | null;
  absenceReason?: AbsenceReason | null;
  /** "09:25:00" for a late child. */
  arrivedAt?: string | null;
  markedByName?: string | null;
  markedAt?: string | null;
  parentContactedAt?: string | null;
  parentNotified?: boolean;
  changed?: boolean;
  /** Leave the parent asked for on this day (#84). */
  leave?: LeaveBrief | null;
};

export type ClassAttendanceSheet = {
  classId: string;
  attendanceDate: string;
  rows: ClassAttendanceRow[];
  presentCount: number;
  absentCount: number;
  leaveCount: number;
  unmarkedCount: number;
  /** The school calendar says the school is closed this day (weekly off, holiday or break). */
  closed?: boolean;
  closedReason?: string | null;
  lateCount?: number;
  halfDayCount?: number;
  /** Last day teachers can change this register. */
  editableUntil?: string;
  editable?: boolean;
  /** The caller is the principal or admin and can correct any past day, with a reason. */
  canCorrect?: boolean;
  /** "11:00": when parents of absent / late children get the app notice. */
  noticeTime?: string;
};

export type AttendanceEntry = { studentId: string; status: AttendanceStatus; remarks?: string; absenceReason?: AbsenceReason | null; arrivedAt?: string | null };

export type ClassMonth = {
  classId: string; className: string; month: string; classPercent: number; schoolDays: number;
  days: { date: string; open: boolean; closedReason?: string | null }[];
  rows: { studentId: string; name: string; admissionNumber?: string | null; marks: Record<string, AttendanceStatus>; present: number; late: number;
    halfDay: number; absent: number; leave: number; marked: number; percent: number; absentRun: number }[];
};
export type ChildAttendanceHistory = {
  studentId: string; name: string; className?: string | null; from: string; to: string; present: number; late: number; halfDay: number;
  absent: number; leave: number; percent: number;
  days: { date: string; status: AttendanceStatus; reason?: AbsenceReason | null; reasonLabel?: string | null; arrivedAt?: string | null; remarks?: string | null; markedByName?: string | null; markedAt?: string | null }[];
  changes: { date: string; oldStatus?: AttendanceStatus | null; newStatus: AttendanceStatus; oldReason?: string | null; newReason?: string | null; note?: string | null; afterWindow: boolean; changedByName?: string | null; changedAt: string }[];
};

export const attendanceApi = {
  month: (schoolId: string, classId: string, month: string) => request<ClassMonth>(`/students/attendance/month?schoolId=${schoolId}&classId=${classId}&month=${month}`),
  history: (studentId: string, from?: string, to?: string) =>
    request<ChildAttendanceHistory>(`/students/attendance/history/${studentId}?${from ? `from=${from}&` : ''}${to ? `to=${to}` : ''}`),
  correct: (body: { studentId: string; date: string; status: AttendanceStatus; absenceReason?: AbsenceReason | null; arrivedAt?: string | null; remarks?: string; reason: string }) =>
    request<ChildAttendanceHistory>('/students/attendance/correct', { method: 'POST', body: JSON.stringify(body) }),
  whatsapp: (studentId: string, date: string) => request<{ link: string; parentName?: string | null; message: string }>(`/students/attendance/${studentId}/whatsapp?date=${date}`, { method: 'POST' })
};

// ---------------------------------------------------------------- parent leave and absence reasons (#84)

export type LeaveStatus = 'PENDING' | 'APPROVED' | 'DECLINED' | 'CANCELLED';
export type LeaveBrief = {
  requestId: string; status: LeaveStatus; reason: AbsenceReason; reasonLabel?: string; note?: string | null;
  fromDate: string; toDate: string; parentName?: string | null; hasAttachment?: boolean;
};
export type LeaveRequestView = {
  requestId: string; studentId: string; studentName: string; className?: string | null; parentName?: string | null;
  kind: 'LEAVE' | 'EXPLANATION'; fromDate: string; toDate: string; schoolDays: number;
  reason: AbsenceReason; reasonLabel?: string; note?: string | null; hasAttachment: boolean; attachmentName?: string | null;
  status: LeaveStatus; decidedByName?: string | null; decidedAt?: string | null; decisionNote?: string | null;
  createdAt: string; canCancel: boolean;
};
export type ParentLeaveView = {
  studentId: string; studentName: string; requests: LeaveRequestView[];
  toExplain: { date: string; teacherNote?: string | null }[]; reasons: AbsenceReason[];
};

export const leaveApi = {
  mine: (studentId: string) => request<ParentLeaveView>(`/leave/children/${studentId}`),
  apply: (studentId: string, body: { fromDate: string; toDate: string; reason: AbsenceReason; note?: string; attachment?: { name: string; dataUrl: string } | null }) =>
    request<LeaveRequestView>(`/leave/children/${studentId}`, { method: 'POST', body: JSON.stringify(body) }),
  explain: (studentId: string, body: { date: string; reason: AbsenceReason; note?: string }) =>
    request<LeaveRequestView>(`/leave/children/${studentId}/explain`, { method: 'POST', body: JSON.stringify(body) }),
  cancel: (id: string) => request<LeaveRequestView>(`/leave/requests/${id}/cancel`, { method: 'POST' }),
  list: (schoolId: string, status: 'pending' | 'recent' = 'pending') => request<LeaveRequestView[]>(`/leave/requests?schoolId=${schoolId}&status=${status}`),
  count: (schoolId: string) => request<{ pending: number }>(`/leave/requests/count?schoolId=${schoolId}`),
  approve: (id: string, note?: string) => request<LeaveRequestView>(`/leave/requests/${id}/approve`, { method: 'POST', body: JSON.stringify({ note }) }),
  decline: (id: string, note: string) => request<LeaveRequestView>(`/leave/requests/${id}/decline`, { method: 'POST', body: JSON.stringify({ note }) }),
  /** The doctor's note or letter, opened in a new tab with the login token. */
  async openAttachment(id: string): Promise<void> {
    const win = window.open('', '_blank');
    const res = await fetch(`${apiBaseUrl}/leave/requests/${id}/attachment`, { headers: authToken ? { Authorization: `Bearer ${authToken}` } : {} });
    if (!res.ok) { win?.close(); throw new Error('Could not open the file'); }
    const url = URL.createObjectURL(await res.blob());
    if (win) win.location.href = url; else window.open(url, '_blank');
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  }
};

export async function fetchClassAttendance(schoolId: string, classId: string, date: string): Promise<ClassAttendanceSheet> {
  return request(`/students/attendance/class?schoolId=${schoolId}&classId=${classId}&date=${date}`);
}

export async function saveClassAttendance(payload: {
  schoolId: string;
  classId: string;
  attendanceDate: string;
  entries: AttendanceEntry[];
}): Promise<ClassAttendanceSheet> {
  return request('/students/attendance/class', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchStudentsByClass(schoolId: string, classId: string): Promise<any[]> {
  return request(`/students/class?schoolId=${schoolId}&classId=${classId}`);
}

// Examinations
export type ExamSummary = {
  examId: string;
  schoolId: string;
  academicYearId: string;
  classId?: string | null;
  name: string;
  examType: string;
  startDate?: string | null;
  endDate?: string | null;
  status: 'SCHEDULED' | 'COMPLETED' | 'CANCELLED';
  /** Progress, counted by the server against the children now in the class. */
  students?: number;
  papers?: number;
  marksEntered?: number;
  marksExpected?: number;
  reportsWritten?: number;
};

export type ExamPaper = {
  scheduleId: string;
  examId: string;
  subjectId: string;
  examDate: string;
  startTime: string;
  endTime: string;
  roomNumber?: string | null;
  maxMarks: number;
  passingMarks?: number | null;
};

export type ExamMark = {
  studentId: string;
  marksObtained?: number | null;
  absent: boolean;
  remarks?: string | null;
};

export type SkillRatingItem = { skillArea: string; rating: string; comment?: string | null };

export type ProgressReport = {
  reportId?: string;
  examId: string;
  studentId: string;
  overallRemarks?: string | null;
  ratings: SkillRatingItem[];
  updatedAt?: string | null;
};

export type StudentResult = {
  studentId: string;
  studentName: string;
  totalMarksObtained?: number | null;
  totalMaxMarks?: number | null;
  percentage?: number | null;
  grade?: string | null;
  rank?: number | null;
  subjectsAppeared: number;
  subjectsAbsent: number;
};

export async function fetchExams(schoolId: string): Promise<ExamSummary[]> {
  return request(`/exams?schoolId=${schoolId}`);
}

export async function createExam(payload: {
  schoolId: string; academicYearId: string; classId: string; name: string; examType: string; startDate?: string; endDate?: string;
}): Promise<ExamSummary> {
  return request('/exams', { method: 'POST', body: JSON.stringify(payload) });
}

export async function updateExamStatus(examId: string, status: ExamSummary['status']): Promise<ExamSummary> {
  return request(`/exams/${examId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) });
}

export async function fetchExamPapers(examId: string): Promise<ExamPaper[]> {
  return request(`/exams/${examId}/schedules`);
}

export async function createExamPaper(payload: {
  examId: string; subjectId: string; examDate: string; startTime: string; endTime: string; maxMarks: number; passingMarks?: number; roomNumber?: string;
}): Promise<ExamPaper> {
  return request('/exams/schedules', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchPaperMarks(scheduleId: string): Promise<ExamMark[]> {
  return request(`/exams/schedules/${scheduleId}/marks`);
}

export async function saveMarks(examScheduleId: string, entries: ExamMark[]): Promise<ExamMark[]> {
  return request('/exams/marks', { method: 'POST', body: JSON.stringify({ examScheduleId, entries }) });
}

export async function fetchExamResults(examId: string, classId: string): Promise<StudentResult[]> {
  return request(`/exams/${examId}/results?classId=${classId}`);
}

export async function fetchProgressTemplate(): Promise<{ skillAreas: string[]; ratingScale: string[] }> {
  return request('/exams/progress-reports/template');
}

export async function fetchProgressReports(examId: string): Promise<ProgressReport[]> {
  return request(`/exams/${examId}/progress-reports`);
}

export async function saveProgressReport(examId: string, studentId: string, payload: { overallRemarks?: string; ratings: SkillRatingItem[] }): Promise<ProgressReport> {
  return request(`/exams/${examId}/progress-reports/${studentId}`, { method: 'PUT', body: JSON.stringify(payload) });
}

// Communication
export type Announcement = {
  announcementId: string;
  schoolId: string;
  title: string;
  body: string;
  titleHi?: string | null;
  bodyHi?: string | null;
  audienceRole?: string | null;
  classId?: string | null;
  createdBy?: string | null;
  createdByName?: string | null;
  expiresAt?: string | null;
  createdAt: string;
  pinned?: boolean;
  archived?: boolean;
  publishAt?: string | null;
  published?: boolean;
  attachmentName?: string | null;
  editedAt?: string | null;
  /** Your own copy: null when it was not sent to you (e.g. you wrote it). */
  read?: boolean | null;
  /** For its author and school-wide staff. */
  recipients?: number | null;
  readCount?: number | null;
  canManage?: boolean;
  /** Sent by head office (#41): read-only for the branch. */
  fromHeadOffice?: boolean;
};

export type InboxNotification = {
  notificationId: string;
  title: string;
  body: string;
  category: string;
  read: boolean;
  createdAt: string;
  /** Where in the app to act on it, e.g. /my-child/fees. */
  link?: string | null;
};

export type FileUpload = { name: string; dataUrl: string };
export type AnnouncementInput = {
  schoolId: string; title: string; body: string; titleHi?: string; bodyHi?: string; audienceRole?: string; classId?: string;
  expiresAt?: string; publishAt?: string; pinned?: boolean; attachment?: FileUpload; removeAttachment?: boolean;
};
export type AnnouncementView = 'current' | 'scheduled' | 'archived';

export async function fetchAnnouncements(schoolId: string, view: AnnouncementView = 'current'): Promise<Announcement[]> {
  return request(`/announcements?schoolId=${schoolId}${view === 'current' ? '' : `&view=${view}`}`);
}

export async function postAnnouncement(payload: AnnouncementInput): Promise<Announcement> {
  return request('/announcements', { method: 'POST', body: JSON.stringify(payload) });
}

export async function updateAnnouncement(id: string, payload: AnnouncementInput): Promise<Announcement> {
  return request(`/announcements/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function setAnnouncementStatus(id: string, change: { pinned?: boolean; archived?: boolean }): Promise<Announcement> {
  return request(`/announcements/${id}`, { method: 'PATCH', body: JSON.stringify(change) });
}

export async function markAnnouncementRead(id: string): Promise<void> {
  await request(`/announcements/${id}/read`, { method: 'POST' });
}

export type NoticeReader = { userId: string; name: string; role?: string | null; read: boolean };
export async function fetchAnnouncementReaders(id: string): Promise<NoticeReader[]> {
  return request(`/announcements/${id}/readers`);
}

export async function deleteAnnouncement(announcementId: string): Promise<void> {
  await request(`/announcements/${announcementId}`, { method: 'DELETE' });
}

export async function fetchMyNotifications(): Promise<InboxNotification[]> {
  return request('/notifications/me');
}

export async function markNotificationRead(notificationId: string): Promise<InboxNotification> {
  return request(`/notifications/${notificationId}/read`, { method: 'PATCH' });
}

export async function markAllNotificationsRead(): Promise<{ updated: number }> {
  return request('/notifications/read-all', { method: 'POST' });
}

/** Opens a private file (notice or question attachment) with the login token, in a new tab. */
export async function openPrivateFile(path: string): Promise<void> {
  const win = window.open('', '_blank');
  const res = await fetch(`${apiBaseUrl}${path}`, { headers: authToken ? { Authorization: `Bearer ${authToken}` } : {} });
  if (!res.ok) {
    win?.close();
    throw new Error('Could not open the file');
  }
  const url = URL.createObjectURL(await res.blob());
  if (win) win.location.href = url; else window.location.href = url;
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

export type MessageTemplate = { templateId: string; name: string; title: string; body: string; titleHi?: string | null; bodyHi?: string | null; updatedAt?: string };
export type TemplateInput = { schoolId: string; name: string; title: string; body: string; titleHi?: string; bodyHi?: string };
export const templateApi = {
  list: (schoolId: string) => request<MessageTemplate[]>(`/message-templates?schoolId=${schoolId}`),
  create: (body: TemplateInput) => request<MessageTemplate>('/message-templates', { method: 'POST', body: JSON.stringify(body) }),
  update: (id: string, body: TemplateInput) => request<MessageTemplate>(`/message-templates/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  remove: (id: string) => request<void>(`/message-templates/${id}`, { method: 'DELETE' })
};

export type QueryCategory = 'FEES' | 'ATTENDANCE' | 'ACADEMIC' | 'TRANSPORT' | 'HEALTH' | 'OTHER';
export type QueryStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED';
export type ParentQuery = {
  queryId: string; studentId: string; studentName: string; className?: string | null; parentName: string;
  category: QueryCategory; subject: string; status: QueryStatus; assignedTo?: string | null; assignedToName?: string | null;
  unread: boolean; messages: number; lastMessage?: string | null; lastFromSchool: boolean;
  lastMessageAt: string; createdAt: string; resolvedAt?: string | null;
};
export type QueryMessage = { messageId: string; authorName: string; fromSchool: boolean; mine: boolean; body: string; attachmentName?: string | null; createdAt: string };
export type QueryThread = { query: ParentQuery; messages: QueryMessage[]; canAssign: boolean; canReply: boolean };
export type QueryFilter = 'open' | 'mine' | 'unassigned' | 'resolved' | 'all';
export const queryApi = {
  list: (schoolId: string | undefined, filter: QueryFilter) =>
    request<ParentQuery[]>(`/queries?filter=${filter}${schoolId ? `&schoolId=${schoolId}` : ''}`),
  counts: (schoolId?: string) => request<{ open: number; unread: number }>(`/queries/count${schoolId ? `?schoolId=${schoolId}` : ''}`),
  assignees: (schoolId: string) => request<{ userId: string; name: string; role?: string | null }[]>(`/queries/assignees?schoolId=${schoolId}`),
  ask: (body: { studentId: string; category: QueryCategory; subject: string; body: string; attachment?: FileUpload }) =>
    request<QueryThread>('/queries', { method: 'POST', body: JSON.stringify(body) }),
  open: (id: string) => request<QueryThread>(`/queries/${id}`),
  reply: (id: string, body: string, attachment?: FileUpload) =>
    request<QueryThread>(`/queries/${id}/messages`, { method: 'POST', body: JSON.stringify({ body, attachment }) }),
  assign: (id: string, userId: string) => request<QueryThread>(`/queries/${id}/assign`, { method: 'POST', body: JSON.stringify({ userId }) }),
  resolve: (id: string, note?: string) => request<QueryThread>(`/queries/${id}/resolve`, { method: 'POST', body: JSON.stringify({ note }) }),
  attachmentPath: (id: string, messageId: string) => `/queries/${id}/messages/${messageId}/attachment`
};

// Audit (super admin)
export type AuditLogEntry = {
  id: string;
  schoolId?: string | null;
  actorUserId?: string | null;
  actorEmail?: string | null;
  action: string;
  entityType?: string | null;
  entityId?: string | null;
  details?: string | null;
  createdAt: string;
};

export async function fetchAuditLogs(params: { schoolId?: string; action?: string; limit?: number; from?: string; to?: string; before?: string }): Promise<AuditLogEntry[]> {
  const q = new URLSearchParams();
  if (params.schoolId) q.set('schoolId', params.schoolId);
  if (params.action) q.set('action', params.action);
  if (params.from) q.set('from', params.from);
  if (params.to) q.set('to', params.to);
  if (params.before) q.set('before', params.before);
  q.set('limit', String(params.limit ?? 100));
  return request(`/audit/logs?${q.toString()}`);
}

// Access scope (teacher classes, parent children)
export type ClassRef = { classId: string; className?: string | null };
export type ChildRef = { studentId: string; studentName: string; admissionNumber?: string | null; classId?: string | null; className?: string | null; relationship?: string | null };
export type MyAccess = { role: string | null; unrestricted: boolean; classes: ClassRef[]; children: ChildRef[] };

let myAccessCache: Promise<MyAccess> | null = null;

export function fetchMyAccess(force = false): Promise<MyAccess> {
  if (!myAccessCache || force) {
    myAccessCache = request<MyAccess>('/access/me').catch((err) => {
      myAccessCache = null;
      throw err;
    });
  }
  return myAccessCache;
}

export function clearMyAccessCache() {
  myAccessCache = null;
}

/** Classes the logged-in user may work with: all for admins, assigned ones for teachers. */
export async function fetchVisibleClasses(schoolId: string): Promise<any[]> {
  const [classes, access] = await Promise.all([fetchClasses(schoolId), fetchMyAccess().catch(() => null)]);
  if (!access || access.unrestricted) return classes;
  const allowed = new Set(access.classes.map((c) => c.classId));
  return classes.filter((c: any) => allowed.has(c.classId));
}

export async function fetchTeacherClasses(userId: string): Promise<ClassRef[]> {
  return request(`/access/teachers/${userId}/classes`);
}

export async function saveTeacherClasses(userId: string, classIds: string[]): Promise<ClassRef[]> {
  return request(`/access/teachers/${userId}/classes`, { method: 'PUT', body: JSON.stringify({ classIds }) });
}

export async function fetchParentStudents(userId: string): Promise<ChildRef[]> {
  return request(`/access/parents/${userId}/students`);
}

export async function saveParentStudents(userId: string, students: { studentId: string; relationship?: string }[]): Promise<ChildRef[]> {
  return request(`/access/parents/${userId}/students`, { method: 'PUT', body: JSON.stringify({ students }) });
}

// Parent portal
export type PortalAttendance = {
  from: string; to: string; presentDays: number; absentDays: number; leaveDays: number; lateDays?: number; halfDays?: number; attendancePercent: number;
  days: { date: string; status: AttendanceStatus; remarks?: string | null; reason?: string | null; arrivedAt?: string | null }[];
  /** Days the school was closed in the range (no attendance expected). */
  closedDays?: { date: string; reason: string; kind: 'WEEKLY_OFF' | 'HOLIDAY' | 'BREAK' }[];
};

export type PortalProgress = {
  examId: string; examName: string; examDate?: string | null; overallRemarks?: string | null;
  ratings: { skillArea: string; rating: string }[];
  marksObtained?: number | null; maxMarks?: number | null; grade?: string | null;
  examType?: string | null; percentage?: number | null;
  subjects?: { subject: string; marks?: number | null; maxMarks?: number | null; absent: boolean; remarks?: string | null }[];
};

export async function fetchMyChildren(): Promise<ChildRef[]> {
  return request('/portal/children');
}

export async function fetchChildAttendance(studentId: string, from: string, to: string): Promise<PortalAttendance> {
  return request(`/portal/children/${studentId}/attendance?from=${from}&to=${to}`);
}

export async function fetchChildFees(studentId: string): Promise<any[]> {
  return request(`/portal/children/${studentId}/fees`);
}

export async function fetchChildProgress(studentId: string): Promise<PortalProgress[]> {
  return request(`/portal/children/${studentId}/progress`);
}

export type StudentDetails = {
  parentRelation?: string | null; guardian2Name?: string | null; guardian2Phone?: string | null; guardian2Relation?: string | null;
  emergencyName?: string | null; emergencyPhone?: string | null; emergencyRelation?: string | null; pickupPeople?: string | null;
  bloodGroup?: string | null; allergies?: string | null; immunisationStatus?: string | null; immunisationNotes?: string | null;
  previousSchool?: string | null; transportMode?: string | null; transportRoute?: string | null;
};
export type Sibling = { studentId: string; name: string; className?: string; admissionNumber?: string; status?: string };

/** One child with the full record (details and siblings). */
export async function fetchStudent(studentId: string): Promise<any> {
  return request(`/students/${studentId}`);
}

export async function updateStudent(studentId: string, payload: any): Promise<any> {
  return request(`/students/${studentId}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function deleteStudent(studentId: string): Promise<void> {
  return request(`/students/${studentId}`, { method: 'DELETE' });
}

export type BulkAction = 'PROMOTE' | 'MOVE' | 'MARK_LEFT';
export type BulkRequest = {
  schoolId: string; action: BulkAction; studentIds: string[];
  targetYearId?: string; classId?: string; sectionId?: string;
  leftStatus?: 'TRANSFERRED' | 'DROPPED_OUT' | 'GRADUATED'; leftDate?: string;
};
export type BulkRow = { studentId: string; name: string; admissionNumber?: string; from?: string; to?: string; ok: boolean; problem?: string };
export type BulkPreview = { action: BulkAction; rows: BulkRow[]; ready: number; blocked: number; targetYearName?: string };

/** What would change for each child, without changing anything. */
export async function previewBulkStudents(body: BulkRequest): Promise<BulkPreview> {
  return request('/students/bulk/preview', { method: 'POST', body: JSON.stringify(body) });
}
export async function applyBulkStudents(body: BulkRequest): Promise<BulkPreview> {
  return request('/students/bulk/apply', { method: 'POST', body: JSON.stringify(body) });
}

export type ImportRow = {
  firstName?: string; lastName?: string; dateOfBirth?: string; gender?: string; className?: string; sectionName?: string;
  parentName?: string; parentPhone?: string; email?: string; address?: string; medicalInfo?: string;
  parentRelation?: string; guardian2Name?: string; guardian2Phone?: string; guardian2Relation?: string;
  emergencyName?: string; emergencyPhone?: string; bloodGroup?: string; allergies?: string; previousSchool?: string; transportMode?: string;
  [extra: string]: string | undefined;
};
export type ImportCheck = { row: number; name: string; ok: boolean; errors: string[]; duplicateOf?: string };
export type ImportPreview = { rows: ImportCheck[]; ready: number; blocked: number };
export type ImportResult = { created: number; skipped: number; rows: ImportCheck[] };

export async function previewStudentImport(schoolId: string, rows: ImportRow[]): Promise<ImportPreview> {
  return request('/students/import/preview', { method: 'POST', body: JSON.stringify({ schoolId, rows }) });
}
export async function importStudents(schoolId: string, rows: ImportRow[]): Promise<ImportResult> {
  return request('/students/import', { method: 'POST', body: JSON.stringify({ schoolId, rows }) });
}

export async function assignStudentClass(studentId: string, payload: { classId: string; sectionId: string }): Promise<any> {
  return request(`/students/${studentId}/assign-class`, { method: 'PATCH', body: JSON.stringify(payload) });
}

// Staff Management
export async function onboardStaff(payload: any): Promise<any> {
  return request('/staff', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchStaff(schoolId: string): Promise<any[]> {
  const response = await request<{ content?: any[] } | any[]>(`/staff?schoolId=${schoolId}&size=1000`);
  if (Array.isArray(response)) return response;
  return response.content ?? [];
}

export type StaffRecordDetails = {
  gender?: string | null; bloodGroup?: string | null; emergencyName?: string | null; emergencyPhone?: string | null;
  emergencyRelation?: string | null; idType?: string | null; idNumber?: string | null;
};
export type StaffRecord = {
  staffId: string;
  details?: StaffRecordDetails | null;
  login?: { userId: string; email: string; name?: string; roles: string[]; linked: boolean } | null;
  classes: { classId: string; className: string }[];
  subjects: { subjectId: string; name: string; className?: string }[];
  canAssignClasses: boolean;
};
export type StaffDocumentView = { documentId: string; documentType: string; fileName?: string; remarks?: string; uploadedAt: string };

export async function fetchStaffRecord(staffId: string): Promise<StaffRecord> {
  return request(`/staff/${staffId}/record`);
}
export async function saveStaffRecord(staffId: string, body: { details?: StaffRecordDetails; subjectIds?: string[]; classIds?: string[]; userId?: string; unlinkLogin?: boolean }): Promise<StaffRecord> {
  return request(`/staff/${staffId}/record`, { method: 'PUT', body: JSON.stringify(body) });
}
export async function fetchStaffDocuments(staffId: string): Promise<StaffDocumentView[]> {
  return request(`/staff/${staffId}/documents`);
}
export async function uploadStaffDocument(staffId: string, body: { documentType: string; fileName: string; fileUrl: string; remarks?: string }): Promise<StaffDocumentView> {
  return request(`/staff/${staffId}/documents`, { method: 'POST', body: JSON.stringify(body) });
}
export async function deleteStaffDocument(staffId: string, documentId: string): Promise<void> {
  await request(`/staff/${staffId}/documents/${documentId}`, { method: 'DELETE' });
}
export async function openStaffDocument(staffId: string, documentId: string): Promise<void> {
  const win = window.open('', '_blank');
  const res = await fetch(`${apiBaseUrl}/staff/${staffId}/documents/${documentId}/file`, {
    headers: authToken ? { Authorization: `Bearer ${authToken}` } : {}
  });
  if (!res.ok) { win?.close(); throw new Error('Could not open the document'); }
  const url = URL.createObjectURL(await res.blob());
  if (win) win.location.href = url; else window.open(url, '_blank');
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

export async function updateStaff(staffId: string, payload: any): Promise<any> {
  return request(`/staff/${staffId}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function deleteStaff(staffId: string): Promise<void> {
  return request(`/staff/${staffId}`, { method: 'DELETE' });
}

// Fee Management
export async function fetchFeeCategories(schoolId: string): Promise<any[]> {
  return request(`/fees/categories?schoolId=${schoolId}`);
}

export async function createFeeCategory(payload: any): Promise<any> {
  return request('/fees/categories', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchFeeStructures(schoolId: string, academicYearId: string): Promise<any[]> {
  return request(`/fees/structures?schoolId=${schoolId}&academicYearId=${academicYearId}`);
}

export async function createFeeStructure(payload: any): Promise<any[]> {
  return request('/fees/structures', { method: 'POST', body: JSON.stringify(payload) });
}

/** Edit a fee plan line. Fees already assigned to students keep their old amount. */
export async function updateFeeStructure(id: string, payload: { amount?: number; dueDate?: string | null; isDefault?: boolean; active?: boolean }): Promise<any> {
  return request(`/fees/structures/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function fetchFeeSettings(schoolId: string): Promise<{ schoolId: string; yearlyDiscountPercent: number }> {
  return request(`/fees/settings?schoolId=${schoolId}`);
}

export async function updateFeeSettings(schoolId: string, yearlyDiscountPercent: number): Promise<{ schoolId: string; yearlyDiscountPercent: number }> {
  return request(`/fees/settings?schoolId=${schoolId}`, {
    method: 'PUT',
    body: JSON.stringify({ yearlyDiscountPercent })
  });
}

export async function bulkCollectFees(payload: {
  schoolId: string;
  studentId: string;
  academicYearId?: string;
  collectionType: 'MONTH' | 'QUARTER' | 'YEAR';
  paymentMode: string;
  transactionId?: string;
  remarks?: string;
}): Promise<any> {
  return request('/fees/payments/bulk', { method: 'POST', body: JSON.stringify(payload) });
}

export async function applyFeeDiscount(studentFeeId: string, amount: number, reason: string): Promise<any> {
  return request(`/fees/student-fees/${studentFeeId}/discount?amount=${amount}&reason=${encodeURIComponent(reason)}`, { method: 'PATCH' });
}

export async function fetchSchoolFeeReport(schoolId: string, academicYearId: string): Promise<any> {
  return request(`/fees/reports/school-overall?schoolId=${schoolId}&academicYearId=${academicYearId}`);
}

export async function fetchClassFeeReport(schoolId: string, academicYearId: string): Promise<any[]> {
  return request(`/fees/reports/class-wise?schoolId=${schoolId}&academicYearId=${academicYearId}`);
}

export async function fetchStudentFeeReport(classId: string, academicYearId?: string): Promise<any[]> {
  const yearQuery = academicYearId ? `&academicYearId=${academicYearId}` : '';
  return request(`/fees/reports/student-wise?classId=${classId}${yearQuery}`);
}

export async function assignFeeToStudent(studentId: string, structureId: string): Promise<any> {
  return request(`/fees/assign?studentId=${studentId}&structureId=${structureId}`, { method: 'POST' });
}

export async function fetchStudentFees(studentId: string, academicYearId?: string): Promise<any[]> {
  const query = academicYearId ? `?academicYearId=${academicYearId}` : '';
  return request(`/fees/student/${studentId}${query}`);
}

export async function processPayment(payload: any): Promise<any> {
  return request('/fees/payments', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchRecentPayments(schoolId: string): Promise<any[]> {
  return request(`/fees/payments/recent?schoolId=${schoolId}`);
}

// Class Schedule Management
export async function fetchSchedules(className: string, session: string, weekNumber?: number): Promise<any[]> {
  const query = weekNumber ? `&weekNumber=${weekNumber}` : '';
  return request(`/academic/schedules?className=${encodeURIComponent(className)}&session=${encodeURIComponent(session)}${query}`);
}

export async function createSchedule(payload: any): Promise<any> {
  return request('/academic/schedules', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchSchedulePeriods(className: string, session: string): Promise<any[]> {
  return request(`/academic/schedules/periods?className=${encodeURIComponent(className)}&session=${encodeURIComponent(session)}`);
}

export async function saveSchedulePeriod(payload: any): Promise<any> {
  return request('/academic/schedules/periods', { method: 'POST', body: JSON.stringify(payload) });
}

export async function deleteSchedulePeriod(id: string): Promise<void> {
  return request(`/academic/schedules/periods/${id}`, { method: 'DELETE' });
}

export async function updateSchedule(id: string, payload: any): Promise<any> {
  return request(`/academic/schedules/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
}

export async function deleteSchedule(id: string): Promise<void> {
  return request(`/academic/schedules/${id}`, { method: 'DELETE' });
}

export async function duplicateSchedule(payload: {
  sourceClassName: string;
  sourceSession: string;
  sourceWeekNumber?: number;
  targetClassName: string;
  targetSession: string;
  targetWeekNumber?: number;
}): Promise<void> {
  return request('/academic/schedules/duplicate', { method: 'POST', body: JSON.stringify(payload) });
}

export function buildSchoolPreview(name: string) {
  const slug = name
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');

  return {
    databaseName: slug ? `mgps_${slug}` : 'mgps_school_db',
    subdomain: slug ? `${slug}.smsapp.com` : 'school.smsapp.com'
  };
}

export async function fetchEnquiries(): Promise<Enquiry[]> {
  const response = await request<{ content?: Enquiry[] } | Enquiry[]>('/enquiries?size=1000');
  if (Array.isArray(response)) return response;
  return response.content ?? [];
}

// ---------------------------------------------------------------- admissions pipeline (#56, #42)

export type EnquiryBranch = { id: string; name: string; city?: string | null };
export type EnquiryAccess = {
  access: { headOffice: boolean; canEdit: boolean; canAssignBranch: boolean; schoolId?: string | null; branches: EnquiryBranch[] };
  stages: EnquiryStatus[]; sources: EnquirySource[]; classes: string[]; lostReasons: string[];
};
export type EnquiryDetail = {
  enquiry: Enquiry; history: { at: string; byName?: string | null; type: string; text?: string | null }[];
  repeats: Enquiry[]; canEdit: boolean; canAssignBranch: boolean;
};
export type EnquiryUpdate = {
  status?: EnquiryStatus; note?: string; ownerUserId?: string; nextFollowUp?: string; lostReason?: string; schoolId?: string;
  studentClass?: string; childName?: string; childDob?: string; source?: EnquirySource;
};
export type NewEnquiry = {
  fullName: string; mobileNumber: string; email?: string; studentClass?: string; childName?: string; childDob?: string;
  source: EnquirySource; query?: string; schoolId?: string; ownerUserId?: string; nextFollowUp?: string;
};
export type EnquiryBranchRow = {
  schoolId?: string | null; branchName: string; total: number; byStage: Record<EnquiryStatus, number>; admitted: number;
  conversionPct?: number | null; open: number; firstResponseOverdue: number; followUpsDue: number; medianResponseHours?: number | null;
};
export type EnquiryReport = {
  from: string; to: string; branches: EnquiryBranchRow[]; total: EnquiryBranchRow;
  sources: { source: EnquirySource; total: number; admitted: number; conversionPct?: number | null }[];
};

export const enquiryApi = {
  list: () => request<Enquiry[]>('/enquiries'),
  access: () => request<EnquiryAccess>('/enquiries/access'),
  detail: (id: string) => request<EnquiryDetail>(`/enquiries/${id}`),
  update: (id: string, body: EnquiryUpdate) => request<EnquiryDetail>(`/enquiries/${id}`, { method: 'PATCH', body: JSON.stringify(body) }),
  create: (body: NewEnquiry) => request<Enquiry>('/enquiries/new', { method: 'POST', body: JSON.stringify(body) }),
  sameNumber: (mobile: string) => request<Enquiry[]>(`/enquiries/same-number?mobile=${encodeURIComponent(mobile)}`),
  owners: (schoolId: string) => request<{ userId: string; name: string; role: string }[]>(`/enquiries/owners?schoolId=${schoolId}`),
  report: (from?: string, to?: string) => request<EnquiryReport>(`/enquiries/report?${from ? `from=${from}&` : ''}${to ? `to=${to}` : ''}`),
  remove: (id: string) => request<void>(`/enquiries/${id}`, { method: 'DELETE' })
};

export async function updateEnquiry(id: string, payload: { status?: string; notes?: string }): Promise<Enquiry> {
  return request(`/enquiries/${id}`, { method: 'PATCH', body: JSON.stringify(payload) });
}

export async function deleteEnquiry(id: string): Promise<void> {
  return request(`/enquiries/${id}`, { method: 'DELETE' });
}

// Reports
export type FeeDueRow = {
  studentId: string; studentName: string; admissionNumber?: string | null; classId?: string | null; className: string;
  parentName?: string | null; parentPhone?: string | null; totalDue: number; paid: number; discount: number; fine: number;
  outstanding: number; oldestDueDate?: string | null;
};
export type ClassFeeRow = { classId: string; className: string; students: number; expected: number; collected: number; discounted: number; fines: number; outstanding: number };
export type FeeReport = {
  academicYearId?: string | null; academicYearName?: string | null; classId?: string | null; expected: number; collected: number; discounted: number;
  fines: number; outstanding: number; studentsWithDues: number; classes: ClassFeeRow[]; dues: FeeDueRow[];
  /** The caller may not see individual children; `dues` is empty. */
  individualsHidden?: boolean;
};
export type ClassAttendanceSummary = { classId: string; className: string; students: number; daysMarked: number; present: number; absent: number; leave: number; attendancePercent: number };
export type StudentAttendanceSummary = { studentId: string; studentName: string; admissionNumber?: string | null; className: string; parentPhone?: string | null; present: number; absent: number; leave: number; attendancePercent: number;
  /** Most marked school days in a row absent, and the run still going at the end of the range. */
  longestAbsentStreak?: number; currentAbsentStreak?: number };
export type DayAttendance = { date: string; present: number; absent: number; leave: number; attendancePercent: number };
export type AttendanceReport = { from: string; to: string; classId?: string | null; threshold: number; overallPercent: number; classes: ClassAttendanceSummary[]; lowAttendance: StudentAttendanceSummary[]; days?: DayAttendance[];
  /** The caller may not see individual children; `lowAttendance` is empty. */
  individualsHidden?: boolean; lowAttendanceCount?: number;
  /** Children absent STREAK_DAYS or more marked days in a row. */
  absentStreaks?: StudentAttendanceSummary[]; absentStreakCount?: number };
export type FranchiseSchoolRow = {
  schoolId: string; schoolName: string; city?: string | null; status?: string | null; planName?: string | null; activeStudents: number;
  feeCollected: number; feeOutstanding: number; attendancePercent30d?: number | null; error?: string | null;
  /** Fees received between the report's from and to dates. */
  collectedInRange?: number | null;
};
export type FranchiseReport = { generatedAt: string; schools: number; activeStudents: number; feeCollected: number; feeOutstanding: number; rows: FranchiseSchoolRow[];
  from?: string; to?: string; collectedInRange?: number };

export type PaymentRow = { receiptNumber?: string | null; paidAt: string; mode: string; amount: number; transactionId?: string | null;
  studentId: string; studentName: string; admissionNumber?: string | null; classId?: string | null; className?: string | null; feeName?: string | null };
export type CollectionsReport = { from: string; to: string; classId?: string | null; total: number; payments: number; children: number;
  days: { date: string; amount: number; payments: number }[];
  modes: { mode: string; amount: number; payments: number }[];
  classes: { classId?: string | null; className: string; amount: number; payments: number; children: number }[];
  rows: PaymentRow[]; individualsHidden?: boolean };

export async function fetchCollectionsReport(schoolId: string, from: string, to: string, classId?: string): Promise<CollectionsReport> {
  return request(`/reports/collections?schoolId=${schoolId}&from=${from}&to=${to}${classId ? `&classId=${classId}` : ''}`);
}

export async function fetchFeeReport(schoolId: string, academicYearId?: string, classId?: string): Promise<FeeReport> {
  const year = academicYearId ? `&academicYearId=${academicYearId}` : '';
  const cls = classId ? `&classId=${classId}` : '';
  return request(`/reports/fees?schoolId=${schoolId}${year}${cls}`);
}

export type PeopleReport = {
  from: string; to: string; children: number; boys: number; girls: number; joined: number; left: number;
  classes: { className: string; children: number; boys: number; girls: number; joined: number; left: number }[];
  months: { month: string; admitted: number; left: number; enquiries: number }[];
  enquiries: number; enquiriesAdmitted: number; enquiriesLost: number; conversionPercent: number;
  stages: { stage: string; label: string; count: number }[];
  sources: { source: string; enquiries: number; admitted: number }[];
  lostReasons: Record<string, number>;
  staff: number; staffActive: number; staffByDesignation: Record<string, number>;
  staffRows: { name: string; designation?: string | null; status?: string | null; present: number; halfDay: number; absent: number; onLeave: number; leaveDaysApproved: number }[];
  staffDaysMarked: number; staffPresencePercent: number; leaveDaysByType: Record<string, number>; pendingLeave: number;
};
export const fetchPeopleReport = (schoolId: string, from: string, to: string) =>
  request<PeopleReport>(`/reports/people?schoolId=${schoolId}&from=${from}&to=${to}`);

export async function fetchAttendanceReport(schoolId: string, from: string, to: string, threshold: number, classId?: string): Promise<AttendanceReport> {
  return request(`/reports/attendance?schoolId=${schoolId}&from=${from}&to=${to}&threshold=${threshold}${classId ? `&classId=${classId}` : ''}`);
}

export async function fetchFranchiseReport(from?: string, to?: string): Promise<FranchiseReport> {
  return request(`/reports/franchise${from && to ? `?from=${from}&to=${to}` : ''}`);
}

// Automatic parent notices
export type AlertRunResult = { absenceNotices: number; feeDueSoonNotices: number; feeReminderNotices: number; childrenWithoutLinkedParent: number };

export async function runParentAlerts(schoolId: string): Promise<AlertRunResult> {
  return request(`/alerts/run?schoolId=${schoolId}`, { method: 'POST' });
}

// ---- Uploaded timetables (simple image/PDF timetable per class or whole school) ----

export interface TimetableDocument {
  id: string;
  schoolId: string;
  classId?: string | null;
  title: string;
  fileUrl: string;
  fileName?: string | null;
  contentType?: string | null;
  uploadedBy?: string | null;
  createdAt?: string;
}

export async function fetchTimetableDocuments(schoolId: string, classId?: string): Promise<TimetableDocument[]> {
  const query = classId ? `&classId=${classId}` : '';
  return request(`/timetable/documents?schoolId=${schoolId}${query}`);
}

export async function uploadTimetableDocument(payload: {
  schoolId: string;
  classId?: string | null;
  title: string;
  fileName?: string;
  dataUrl: string;
}): Promise<TimetableDocument> {
  return request('/timetable/documents', { method: 'POST', body: JSON.stringify(payload) });
}

export async function deleteTimetableDocument(id: string): Promise<void> {
  return request(`/timetable/documents/${id}`, { method: 'DELETE' });
}


// ---- Staff attendance & leave ----------------------------------------------

export type StaffAttendanceStatus = 'PRESENT' | 'ABSENT' | 'HALF_DAY' | 'ON_LEAVE';
export type StaffRegisterRow = { staffId: string; name: string; employeeCode?: string; designation?: string; status: StaffAttendanceStatus | null; remarks?: string | null };
export type StaffLeave = { leaveId: string; staffId: string; leaveType: string; startDate: string; endDate: string; reason?: string; status: 'PENDING' | 'APPROVED' | 'REJECTED'; approvedBy?: string; remarks?: string; createdAt?: string };
export type SchoolLeaveRow = { leave: StaffLeave; staffName: string; designation?: string };

export async function fetchStaffRegister(schoolId: string, date: string): Promise<StaffRegisterRow[]> {
  return request(`/staff/attendance/register?schoolId=${schoolId}&date=${date}`);
}

export async function markStaffAttendance(staffId: string, payload: { attendanceDate: string; status: StaffAttendanceStatus; remarks?: string }): Promise<unknown> {
  return request(`/staff/${staffId}/attendance`, { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchSchoolLeaves(schoolId: string, status?: string): Promise<SchoolLeaveRow[]> {
  return request(`/staff/leave?schoolId=${schoolId}${status ? `&status=${status}` : ''}`);
}

export async function applyStaffLeave(staffId: string, payload: { schoolId: string; leaveType: string; startDate: string; endDate: string; reason: string }): Promise<StaffLeave> {
  return request(`/staff/${staffId}/leave`, { method: 'POST', body: JSON.stringify(payload) });
}

export async function decideStaffLeave(leaveId: string, decision: 'approve' | 'reject', payload: { approvedBy: string; remarks?: string }): Promise<StaffLeave> {
  return request(`/staff/leave/${leaveId}/${decision}`, { method: 'PATCH', body: JSON.stringify(payload) });
}

export async function assignStaffDepartment(staffId: string, departmentId: string | null): Promise<unknown> {
  return request(`/staff/${staffId}/department`, { method: 'PATCH', body: JSON.stringify({ departmentId }) });
}

// ---- Student lifecycle -------------------------------------------------------

export type StudentAttendanceTotals = { studentId: string; totalDays: number; presentDays: number; absentDays: number; leaveDays: number; attendancePercentage: number };
export type StudentDocument = { documentId: string; documentType: string; documentNumber?: string; fileName?: string; fileUrl?: string; remarks?: string; uploadedAt?: string };
export type TransferCertificate = {
  certificateNumber: string; studentId: string; studentName: string; admissionNumber?: string; classId?: string; sectionId?: string;
  issueDate?: string; transferDate?: string; status?: string; parentName?: string; dateOfBirth?: string;
};

export async function fetchStudentAttendanceTotals(studentId: string): Promise<StudentAttendanceTotals> {
  return request(`/students/${studentId}/attendance/summary`);
}

export async function promoteStudent(studentId: string, payload: { academicYearId: string; classId: string; sectionId?: string | null }): Promise<unknown> {
  return request(`/students/${studentId}/promote`, { method: 'PATCH', body: JSON.stringify(payload) });
}

export async function transferStudent(studentId: string, payload: { status: string; transferDate: string }): Promise<unknown> {
  return request(`/students/${studentId}/transfer`, { method: 'PATCH', body: JSON.stringify(payload) });
}

export async function fetchTransferCertificate(studentId: string): Promise<TransferCertificate> {
  return request(`/students/${studentId}/transfer-certificate`);
}

export async function fetchStudentDocuments(studentId: string): Promise<StudentDocument[]> {
  return request(`/students/${studentId}/documents`);
}

export async function uploadStudentDocument(studentId: string, payload: { documentType: string; documentNumber?: string; fileName: string; fileUrl: string; remarks?: string }): Promise<StudentDocument> {
  return request(`/students/${studentId}/documents`, { method: 'POST', body: JSON.stringify(payload) });
}

/** Student documents are private: fetched with the login token and opened as a blob URL. */
/** A document's file as a local object URL (for showing the child's photo). Revoke it when done. */
export async function studentDocumentUrl(studentId: string, documentId: string): Promise<string> {
  const res = await fetch(`${apiBaseUrl}/students/${studentId}/documents/${documentId}/file`, {
    headers: authToken ? { Authorization: `Bearer ${authToken}` } : {}
  });
  if (!res.ok) throw new Error('Could not load the file');
  return URL.createObjectURL(await res.blob());
}

export async function openStudentDocument(studentId: string, documentId: string): Promise<void> {
  const win = window.open('', '_blank');
  const res = await fetch(`${apiBaseUrl}/students/${studentId}/documents/${documentId}/file`, {
    headers: authToken ? { Authorization: `Bearer ${authToken}` } : {}
  });
  if (!res.ok) {
    win?.close();
    throw new Error('Could not open the document');
  }
  const url = URL.createObjectURL(await res.blob());
  if (win) win.location.href = url; else window.location.href = url;
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

// ---- Departments & houses ----------------------------------------------------

export type SimpleItem = { id: string; name: string; code?: string; isActive?: boolean };

export async function fetchDepartments(schoolId: string): Promise<SimpleItem[]> {
  return request(`/academic/departments?schoolId=${schoolId}`);
}

export async function createDepartment(payload: { schoolId: string; name: string; code?: string; headName?: string }): Promise<SimpleItem> {
  return request('/academic/departments', { method: 'POST', body: JSON.stringify(payload) });
}

export async function fetchHouses(schoolId: string): Promise<SimpleItem[]> {
  return request(`/academic/houses?schoolId=${schoolId}`);
}

export async function createHouse(payload: { schoolId: string; name: string; color?: string; motto?: string }): Promise<SimpleItem> {
  return request('/academic/houses', { method: 'POST', body: JSON.stringify(payload) });
}

// ---- Subscription plans ------------------------------------------------------

export async function updateSubscriptionPlan(planId: string, payload: SubscriptionPlanDraft): Promise<SubscriptionPlan> {
  return request(`/subscription-plans/${planId}`, { method: 'PUT', body: JSON.stringify(payload) });
}

// ------------------------------------------------------------------ School calendar

export type CalendarEventKind = 'HOLIDAY' | 'BREAK' | 'TERM' | 'EVENT';
export type Weekday = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';
export type CalendarDay = { date: string; open: boolean; kind?: CalendarEventKind | null; reason?: string | null; term?: string | null };
export type CalendarEvent = { id: string; kind: CalendarEventKind; title: string; startDate: string; endDate: string; days: number; closesSchool: boolean };
export type CalendarView = { weeklyOff: Weekday[]; events: CalendarEvent[]; days: CalendarDay[] };
export type CalendarEventInput = { schoolId: string; kind: CalendarEventKind; title: string; startDate: string; endDate: string };

export const calendarApi = {
  range: (schoolId: string, from: string, to: string) =>
    request<CalendarView>(`/calendar?schoolId=${schoolId}&from=${from}&to=${to}`),
  day: (schoolId: string, date: string) => request<CalendarDay>(`/calendar/day?schoolId=${schoolId}&date=${date}`),
  create: (body: CalendarEventInput) => request<CalendarEvent>('/calendar/events', { method: 'POST', body: JSON.stringify(body) }),
  update: (id: string, body: CalendarEventInput) =>
    request<CalendarEvent>(`/calendar/events/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  remove: (id: string) => request<void>(`/calendar/events/${id}`, { method: 'DELETE' }),
  setWeeklyOff: (schoolId: string, days: Weekday[]) =>
    request<Weekday[]>('/calendar/weekly-off', { method: 'PUT', body: JSON.stringify({ schoolId, days }) }),
  addNationalHolidays: (schoolId: string, from: string, to: string) =>
    request<{ added: number; skipped: number }>(`/calendar/national-holidays?schoolId=${schoolId}&from=${from}&to=${to}`, { method: 'POST' })
};

export type SetupStep = {
  key: string; title: string; why: string; done: boolean; complete: number; total: number;
  missing: string[]; module: string; feeds: string[]; blocked: boolean;
};
export type SetupStatus = {
  schoolId: string; sessionName?: string; percent: number; stepsDone: number; stepsTotal: number;
  nextStep?: string; steps: SetupStep[];
};
export async function fetchSetupStatus(schoolId: string): Promise<SetupStatus> {
  return request<SetupStatus>(`/school-setup?schoolId=${encodeURIComponent(schoolId)}`);
}

// Two-step sign-in (authenticator app).
export type TwoFactorStatus = { enabled: boolean; backupCodesLeft: number; enabledAt?: string };
export async function fetchTwoFactorStatus(): Promise<TwoFactorStatus> {
  return request('/auth/2fa');
}
export async function beginTwoFactorSetup(): Promise<{ secret: string; otpauthUrl: string }> {
  return request('/auth/2fa/setup', { method: 'POST' });
}
export async function enableTwoFactor(code: string): Promise<string[]> {
  return request('/auth/2fa/enable', { method: 'POST', body: JSON.stringify({ code }) });
}
export async function disableTwoFactor(password: string, code: string): Promise<void> {
  return request('/auth/2fa/disable', { method: 'POST', body: JSON.stringify({ password, code }) });
}
export async function resetUserTwoFactor(userId: string, schoolId?: string | null): Promise<void> {
  return request(schoolId ? `/users/${userId}/2fa/reset?schoolId=${schoolId}` : `/users/${userId}/2fa/reset`, { method: 'POST' });
}
export async function loginWithCode(challengeToken: string, code: string): Promise<AuthResponse> {
  return request('/auth/login/2fa', { method: 'POST', body: JSON.stringify({ challengeToken, code }) });
}

// ---------------------------------------------------------------- My account (#27)
export type AccountPreferences = { language: 'en' | 'hi'; attendanceAlerts: boolean; feeReminders: boolean; messageAlerts: boolean };
export type Account = {
  userId: string; firstName: string; lastName: string; email: string; phone?: string | null; roles: string[];
  lastLoginAt?: string | null; memberSince?: string | null;
  school?: { name: string; city?: string; phone?: string; email?: string; address?: string } | null;
  preferences: AccountPreferences;
};
export function fetchAccount(): Promise<Account> {
  return request('/account');
}
export function saveAccountProfile(body: { firstName: string; lastName: string; phone: string }): Promise<Account> {
  return request('/account/profile', { method: 'PUT', body: JSON.stringify(body) });
}
export function saveAccountPreferences(body: Partial<AccountPreferences>): Promise<AccountPreferences> {
  return request('/account/preferences', { method: 'PUT', body: JSON.stringify(body) });
}

export type ChildContacts = {
  emergencyName?: string | null; emergencyPhone?: string | null; emergencyRelation?: string | null;
  guardian2Name?: string | null; guardian2Phone?: string | null; guardian2Relation?: string | null;
  pickupPeople?: string | null;
};
export type ContactChange = {
  requestId: string; studentId: string; studentName: string; admissionNumber?: string; className?: string;
  requestedByName?: string; parentNote?: string; status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN';
  current?: ChildContacts | null; proposed: ChildContacts; decidedByName?: string; decidedAt?: string; decisionNote?: string;
  createdAt: string;
};
export type ParentContactView = { studentId: string; studentName: string; onFile: ChildContacts; latest?: ContactChange | null };
export function fetchMyChildContacts(): Promise<ParentContactView[]> {
  return request('/portal/contacts');
}
export function requestContactChange(studentId: string, contacts: ChildContacts, note: string): Promise<ContactChange> {
  return request(`/portal/children/${studentId}/contact-change`, { method: 'POST', body: JSON.stringify({ contacts, note }) });
}
export function fetchContactChanges(schoolId: string, pending = true): Promise<ContactChange[]> {
  return request(`/contact-changes?schoolId=${schoolId}&pending=${pending}`);
}
export function fetchContactChangeCount(schoolId: string): Promise<{ pending: number }> {
  return request(`/contact-changes/count?schoolId=${schoolId}`);
}
export function decideContactChange(id: string, approve: boolean, note?: string): Promise<ContactChange> {
  return request(`/contact-changes/${id}/${approve ? 'approve' : 'reject'}`, { method: 'POST', body: JSON.stringify({ note }) });
}

// ---------------------------------------------------------------- play-school daily life (#28)

/** Fetches a permission-checked file (photo) as an object URL for an <img>. Revoke it when done. */
export async function privateObjectUrl(path: string): Promise<string> {
  const res = await fetch(`${apiBaseUrl}${path}`, { headers: authToken ? { Authorization: `Bearer ${authToken}` } : {} });
  if (!res.ok) throw new Error('Could not load the photo');
  return URL.createObjectURL(await res.blob());
}

export type Mood = 'HAPPY' | 'CALM' | 'TIRED' | 'UPSET' | 'UNWELL';
export type Meal = 'ALL' | 'MOST' | 'SOME' | 'NONE';
export type DiaryInput = {
  studentId: string; mood?: Mood | null; breakfast?: Meal | null; lunch?: Meal | null; snack?: Meal | null;
  napFrom?: string | null; napTo?: string | null; napNote?: string | null; temperature?: number | null;
  medicine?: string | null; healthNote?: string | null; teacherNote?: string | null;
};
export type DiaryView = DiaryInput & { date: string; hasPhoto: boolean; updatedAt?: string | null };
export type DiaryRow = { studentId: string; studentName: string; admissionNumber?: string | null; attendance?: string | null; diary?: DiaryView | null };
export type ClassSheet = { classId: string; className: string; date: string; closedReason?: string | null; written: number; rows: DiaryRow[] };
export type ClassUpdate = { updateId: string; classId: string; className?: string | null; date: string; title: string; body?: string | null; photoIds: string[]; createdByName: string; createdAt: string; canDelete: boolean };
export type HomeworkItem = { homeworkId: string; classId: string; className?: string | null; title: string; details?: string | null; assignedOn: string; dueOn?: string | null; attachmentName?: string | null; done?: boolean | null; doneCount: number; classSize: number; canEdit: boolean };
export type HomeworkInput = { classId: string; title: string; details?: string; assignedOn?: string; dueOn?: string | null; attachment?: FileUpload | null; removeAttachment?: boolean };
export type PickupLog = { logId: string; studentId: string; studentName: string; className?: string | null; pickedAt: string; collectedBy: string; relation?: string | null; authorised: boolean; note?: string | null; recordedByName?: string | null };
export type ApprovedPerson = { name: string; relation?: string | null; phone?: string | null; source: 'PARENT' | 'GUARDIAN' | 'LIST' };
export type PickupCard = { studentId: string; studentName: string; className?: string | null; admissionNumber?: string | null; attendance?: string | null; approved: ApprovedPerson[]; today: PickupLog[] };
export type ChildHit = { studentId: string; studentName: string; className?: string | null; admissionNumber?: string | null; attendance?: string | null; collected: boolean };
export type GateDay = { date: string; present: number; collected: number; flagged: number; logs: PickupLog[]; waiting: ChildHit[] };
export type ChildDay = { studentId: string; studentName: string; className?: string | null; date: string; closed: boolean; dayNote?: string | null; attendance?: string | null; diary?: DiaryView | null; updates: ClassUpdate[]; homework: HomeworkItem[]; pickups: PickupLog[] };

export const dailyApi = {
  sheet: (classId: string, date: string) => request<ClassSheet>(`/daily/diary?classId=${classId}&date=${date}`),
  save: (classId: string, date: string, entries: DiaryInput[]) =>
    request<ClassSheet>('/daily/diary', { method: 'PUT', body: JSON.stringify({ classId, date, entries }) }),
  setPhoto: (studentId: string, date: string, dataUrl: string) =>
    request<DiaryView>(`/daily/diary/${studentId}/${date}/photo`, { method: 'POST', body: JSON.stringify({ dataUrl }) }),
  removePhoto: (studentId: string, date: string) => request<void>(`/daily/diary/${studentId}/${date}/photo`, { method: 'DELETE' }),
  diaryPhotoPath: (studentId: string, date: string) => `/daily/diary/${studentId}/${date}/photo`,
  day: (studentId: string, date: string) => request<ChildDay>(`/daily/children/${studentId}/day?date=${date}`),
  childHomework: (studentId: string) => request<HomeworkItem[]>(`/daily/children/${studentId}/homework`),
  markDone: (studentId: string, homeworkId: string, done: boolean) =>
    request<HomeworkItem>(`/daily/children/${studentId}/homework/${homeworkId}/done?done=${done}`, { method: 'POST' }),
  updates: (classId: string) => request<ClassUpdate[]>(`/daily/updates?classId=${classId}`),
  postUpdate: (body: { classId: string; date?: string; title: string; body?: string; photos: string[] }) =>
    request<ClassUpdate>('/daily/updates', { method: 'POST', body: JSON.stringify(body) }),
  deleteUpdate: (id: string) => request<void>(`/daily/updates/${id}`, { method: 'DELETE' }),
  updatePhotoPath: (id: string, photoId: string) => `/daily/updates/${id}/photos/${photoId}`,
  homework: (classId: string) => request<HomeworkItem[]>(`/daily/homework?classId=${classId}`),
  createHomework: (body: HomeworkInput) => request<HomeworkItem>('/daily/homework', { method: 'POST', body: JSON.stringify(body) }),
  updateHomework: (id: string, body: HomeworkInput) => request<HomeworkItem>(`/daily/homework/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteHomework: (id: string) => request<void>(`/daily/homework/${id}`, { method: 'DELETE' }),
  homeworkFilePath: (id: string) => `/daily/homework/${id}/attachment`,
  search: (schoolId: string, q: string) => request<ChildHit[]>(`/daily/pickup/search?schoolId=${schoolId}&q=${encodeURIComponent(q)}`),
  card: (studentId: string) => request<PickupCard>(`/daily/pickup/${studentId}`),
  recordPickup: (body: { studentId: string; collectedBy: string; relation?: string; note?: string }) =>
    request<PickupLog>('/daily/pickup', { method: 'POST', body: JSON.stringify(body) }),
  gate: (schoolId: string, classId?: string) => request<GateDay>(`/daily/pickup/today?schoolId=${schoolId}${classId ? `&classId=${classId}` : ''}`),
  options: (schoolId: string) => request<{ showHouses: boolean }>(`/school-options?schoolId=${schoolId}`),
  saveOptions: (schoolId: string, showHouses: boolean) =>
    request<{ showHouses: boolean }>(`/school-options?schoolId=${schoolId}`, { method: 'PUT', body: JSON.stringify({ showHouses }) })
};

// ---------------------------------------------------------------- fees: receipts, UPI, ledger (#25)

export type Instalment = { number: number; label: string; dueDate?: string | null; amount: number; paid: number; status: 'PAID' | 'PART' | 'OVERDUE' | 'DUE' | 'UPCOMING' };
export type LedgerLine = {
  studentFeeId: string; category: string; recurrence: 'MONTHLY' | 'ONE_TIME'; amount: number; sessionTotal: number; dueNow: number; paid: number;
  discount: number; discountReason?: string | null; fine: number; fineRule?: string | null; balance: number; status?: string | null;
  academicYearName?: string | null; schedule: Instalment[];
};
export type ReceiptLineView = { category: string; amount: number; discount: number; period?: string | null };
export type ReceiptView = {
  receiptId: string; receiptNumber: string; date: string; studentId: string; studentName: string; admissionNumber?: string | null;
  className?: string | null; total: number; paymentMode?: string | null; transactionId?: string | null; remarks?: string | null;
  source: 'OFFICE' | 'PARENT_UPI'; status: 'ACTIVE' | 'REVERSED'; reversedAt?: string | null; reversalReason?: string | null;
  refundMode?: string | null; collectedBy?: string | null; lines: ReceiptLineView[];
};
export type UpiClaim = {
  claimId: string; studentId: string; studentName: string; className?: string | null; parentName: string; amount: number;
  transactionRef: string; paidOn: string; note?: string | null; hasProof: boolean; status: 'SUBMITTED' | 'VERIFIED' | 'REJECTED';
  reviewNote?: string | null; createdAt: string; reviewedAt?: string | null; receiptNumber?: string | null; receiptId?: string | null; balanceDue?: number | null;
};
export type FeeLedger = {
  studentId: string; studentName: string; admissionNumber?: string | null; className?: string | null; schoolName?: string | null; schoolLogo?: string | null;
  totals: { dueNow: number; paid: number; discount: number; fine: number; sessionTotal: number; maxPayable: number; nextDue?: Instalment | null };
  lines: LedgerLine[]; receipts: ReceiptView[]; claims: UpiClaim[];
  upi?: { upiId: string; payeeName?: string | null; hasQr: boolean; note?: string | null } | null;
};
export type DayBook = {
  date: string; byMode: { mode: string; count: number; total: number }[]; received: number; refunded: number;
  cashExpected: number; upiExpected: number; otherExpected: number; receipts: ReceiptView[]; reversed: ReceiptView[]; claimsPending: number;
  closing?: { cashExpected: number; cashCounted: number; difference: number; upiMatched: boolean; note?: string | null; closedByName?: string | null; closedAt: string } | null;
};
export type PaymentSettings = {
  upiId?: string | null; payeeName?: string | null; hasQr: boolean; paymentNote?: string | null; receiptPrefix: string;
  siblingDiscountPercent: number; yearlyDiscountPercent: number; nextReceiptNumber: string; canEdit: boolean;
};
export type SiblingPlan = {
  percent: number; families: number; linesToApply: number; totalDiscount: number; applied: boolean;
  groups: { studentId: string; name: string; className?: string | null; eldest: boolean; lines: { studentFeeId: string; category: string; discount: number; outcome: string }[] }[][];
};

export const ledgerApi = {
  ledger: (studentId: string, academicYearId?: string) => request<FeeLedger>(`/fees/ledger/${studentId}${academicYearId ? `?academicYearId=${academicYearId}` : ''}`),
  collect: (body: { schoolId: string; studentId: string; academicYearId?: string; amount: number; paymentMode: string; transactionId?: string; remarks?: string }) =>
    request<ReceiptView>('/fees/payments/allocate', { method: 'POST', body: JSON.stringify(body) }),
  reverse: (receiptId: string, reason: string, refundMode?: string | null) =>
    request<ReceiptView>(`/fees/receipts/${receiptId}/reverse`, { method: 'POST', body: JSON.stringify({ reason, refundMode: refundMode || null }) }),
  claims: (schoolId: string, status: 'pending' | 'done') => request<UpiClaim[]>(`/fees/upi-payments?schoolId=${schoolId}&status=${status}`),
  pendingCount: (schoolId: string) => request<{ pending: number }>(`/fees/upi-payments/count?schoolId=${schoolId}`),
  verify: (claimId: string, amount?: number, note?: string) =>
    request<UpiClaim>(`/fees/upi-payments/${claimId}/verify`, { method: 'POST', body: JSON.stringify({ amount: amount ?? null, note: note || null }) }),
  reject: (claimId: string, note: string) => request<UpiClaim>(`/fees/upi-payments/${claimId}/reject`, { method: 'POST', body: JSON.stringify({ note }) }),
  proofPath: (claimId: string) => `/fee-pay/upi-payments/${claimId}/proof`,
  dayBook: (schoolId: string, date: string) => request<DayBook>(`/fees/daybook?schoolId=${schoolId}&date=${date}`),
  closeDay: (body: { schoolId: string; date: string; cashCounted: number; upiMatched: boolean; note?: string }) =>
    request<DayBook>('/fees/daybook/close', { method: 'POST', body: JSON.stringify(body) }),
  settings: (schoolId: string) => request<PaymentSettings>(`/fees/payment-settings?schoolId=${schoolId}`),
  saveSettings: (schoolId: string, body: { upiId?: string; payeeName?: string; qrDataUrl?: string; removeQr?: boolean; paymentNote?: string; receiptPrefix?: string; siblingDiscountPercent?: number }) =>
    request<PaymentSettings>(`/fees/payment-settings?schoolId=${schoolId}`, { method: 'PUT', body: JSON.stringify(body) }),
  schoolQrPath: (schoolId: string) => `/fee-pay/qr?schoolId=${schoolId}`,
  sibling: (schoolId: string, academicYearId: string | undefined, apply: boolean) =>
    request<SiblingPlan>(`/fees/sibling-discount?schoolId=${schoolId}${academicYearId ? `&academicYearId=${academicYearId}` : ''}&apply=${apply}`, { method: 'POST' }),
  // parent
  myChild: (studentId: string) => request<FeeLedger>(`/fee-pay/children/${studentId}`),
  report: (studentId: string, body: { amount: number; transactionRef: string; paidOn: string; note?: string; proof?: FileUpload | null }) =>
    request<UpiClaim>(`/fee-pay/children/${studentId}/upi-payments`, { method: 'POST', body: JSON.stringify(body) }),
  childQrPath: (studentId: string) => `/fee-pay/children/${studentId}/qr`,
  receipt: (receiptId: string) => request<ReceiptView>(`/fee-pay/receipts/${receiptId}`)
};

// ------------------------------------------------------------------ Franchise billing (#39)

export const billingApi = {
  overview: (): Promise<BillingOverview> => request('/billing/overview'),
  branch: (schoolId: string): Promise<BranchBilling> => request(`/billing/branches/${schoolId}`),
  invoices: (status?: string): Promise<InvoiceSummary[]> => request(`/billing/invoices${status ? `?status=${encodeURIComponent(status)}` : ''}`),
  invoice: (id: string): Promise<InvoiceDetail> => request(`/billing/invoices/${id}`),
  changeSubscription: (schoolId: string, body: { planId?: string; cycle?: string; status?: string; trialEndsOn?: string; notes?: string }): Promise<BranchBilling> =>
    request(`/billing/branches/${schoolId}/subscription`, { method: 'PUT', body: JSON.stringify(body) }),
  issueNext: (schoolId: string): Promise<InvoiceDetail> => request(`/billing/branches/${schoolId}/invoices`, { method: 'POST' }),
  recordPayment: (invoiceId: string, body: { amount: number; paidOn: string; method: string; reference?: string; note?: string }): Promise<InvoiceDetail> =>
    request(`/billing/invoices/${invoiceId}/payments`, { method: 'POST', body: JSON.stringify(body) }),
  voidInvoice: (invoiceId: string, reason: string): Promise<InvoiceDetail> =>
    request(`/billing/invoices/${invoiceId}/void`, { method: 'POST', body: JSON.stringify({ reason }) })
};

// ------------------------------------------------------------------ Timetable builder (#59)

export type TtSlot = { id: string; position: number; label: string; start: string; end: string; kind: 'PERIOD' | 'BREAK' };
export type TtSection = { id: string; classId: string; className: string; name: string };
export type TtPerson = { id: string; name: string };
export type TtSubstitution = { id: string; date: string; substituteId: string; substituteName?: string; reason?: string };
export type TtLesson = {
  id: string; sectionId: string; sectionName?: string; day: number; slotId: string; activity: string;
  subjectId?: string; subjectName?: string; teacherId?: string; teacherName?: string; room?: string; notes?: string;
  substitution?: TtSubstitution;
};
export type TtSetup = {
  academicYear: { id: string; name: string }; days: number[]; slots: TtSlot[]; sections: TtSection[]; teachers: TtPerson[];
  subjects: { id: string; classId: string; name: string }[]; activities: string[]; lessonCount: number; canManage: boolean; today: string;
};
export type TtCover = { id: string; date: string; sectionName?: string; slotId: string; activity: string; forTeacherName?: string; reason?: string };
export type TtGrid = {
  title: string; sectionId?: string; teacherId?: string; weekOf: string; days: number[]; slots: TtSlot[]; lessons: TtLesson[];
  canManage: boolean; warnings?: string[]; covers?: TtCover[];
};
export type TtSubDay = {
  date: string; schoolDay: boolean; onLeave: TtPerson[]; needsCover: number; canManage: boolean;
  lessons: { lessonId: string; sectionName: string; slotId: string; slotLabel: string; time: string; activity: string; teacherId: string; teacherName: string; teacherOnLeave: boolean;
    substitution?: { id: string; substituteId: string; substituteName?: string; reason?: string; createdBy?: string } }[];
};

const q = (weekOf?: string) => (weekOf ? `?weekOf=${weekOf}` : '');

export const timetableApi = {
  setup: (): Promise<TtSetup> => request('/timetable/setup'),
  saveSlots: (slots: { id?: string; label: string; start: string; end: string; kind: string }[]): Promise<TtSetup> =>
    request('/timetable/slots', { method: 'PUT', body: JSON.stringify(slots) }),
  playSchoolDay: (): Promise<TtSetup> => request('/timetable/slots/play-school-day', { method: 'POST' }),
  saveDays: (days: number[]): Promise<TtSetup> => request('/timetable/days', { method: 'PUT', body: JSON.stringify(days) }),
  section: (id: string, weekOf?: string): Promise<TtGrid> => request(`/timetable/sections/${id}${q(weekOf)}`),
  teacher: (id: string, weekOf?: string): Promise<TtGrid> => request(`/timetable/teachers/${id}${q(weekOf)}`),
  mine: (weekOf?: string): Promise<{ teacher?: TtGrid; children: { studentId: string; studentName: string; grid?: TtGrid }[] }> => request(`/timetable/mine${q(weekOf)}`),
  saveCell: (sectionId: string, body: { day: number; slotId: string; activity: string; subjectId?: string | null; teacherId?: string | null; room?: string; notes?: string }): Promise<TtGrid> =>
    request(`/timetable/sections/${sectionId}/cells`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteLesson: (id: string) => request(`/timetable/lessons/${id}`, { method: 'DELETE' }),
  clearSection: (id: string): Promise<{ cleared: number }> => request(`/timetable/sections/${id}/lessons`, { method: 'DELETE' }),
  copy: (from: string, targets: string[], replace: boolean): Promise<{ copied: number; notes: string[]; skippedTeachers: number }> =>
    request(`/timetable/sections/${from}/copy`, { method: 'POST', body: JSON.stringify({ targets, replace }) }),
  subDay: (date?: string): Promise<TtSubDay> => request(`/timetable/substitutions${date ? `?date=${date}` : ''}`),
  free: (date: string, slotId: string): Promise<TtPerson[]> => request(`/timetable/substitutions/free?date=${date}&slotId=${slotId}`),
  addSub: (body: { lessonId: string; date: string; substituteId: string; reason?: string }): Promise<TtSubDay> =>
    request('/timetable/substitutions', { method: 'POST', body: JSON.stringify(body) }),
  removeSub: (id: string): Promise<TtSubDay> => request(`/timetable/substitutions/${id}`, { method: 'DELETE' })
};

// ------------------------------------------------------------------ Teacher priorities (#73)

export type TeacherWorkItem = { examId: string; examName: string; classId: string; className: string; status: string; startDate?: string; endDate?: string; done: number; expected: number };
export type TeacherWork = { classes: number; marks: TeacherWorkItem[]; reports: TeacherWorkItem[]; examsComplete: number };
export type MyLeaveItem = { leaveId: string; leaveType: string; startDate: string; endDate: string; reason?: string; status: 'PENDING' | 'APPROVED' | 'REJECTED'; approvedBy?: string; remarks?: string; createdAt?: string };
export type MyLeave = { linked: boolean; today: string; types: string[]; items: MyLeaveItem[] };

export const teacherApi = {
  work: (): Promise<TeacherWork> => request('/teacher/work'),
  myLeave: (): Promise<MyLeave> => request('/staff/me/leave'),
  askLeave: (body: { leaveType: string; startDate: string; endDate: string; reason: string }): Promise<MyLeave> =>
    request('/staff/me/leave', { method: 'POST', body: JSON.stringify(body) })
};

// ------------------------------------------------------------------ Branch oversight and support view (#40)

export type SupportSessionView = {
  id: string; schoolId: string; schoolName?: string; userName?: string; reason: string; minutes: number;
  startedAt: string; expiresAt: string; endedAt?: string | null; endReason?: string | null; active: boolean;
  requests: number; blockedWrites: number; lastSeenAt?: string | null;
};
type Agg = Record<string, number | string | null>;
export type BranchClassOps = {
  classId: string; name: string; sections: number; children: number; teachers?: string | null;
  register?: { lastDay?: string | null; present: number; marked: number } | null;
  lessons30?: { done: number; planned: number } | null;
  timetable?: { lessons: number; noTeacher: number } | null;
  diary7?: number | null;
  dues?: { children: number; amount: number } | null;
};
export type BranchOperations = {
  schoolId: string; schoolName: string; today: string; session?: string | null;
  people?: { children: number; staff: number; teachers: number; parents: number } | null;
  attendance?: { lastDay?: string | null; present7: number; marked7: number; rate7?: number | null } | null;
  classes: BranchClassOps[];
  fees?: { outstanding: number; childrenWithDues: number; childrenOverdue: number; collectedThisMonth: number; upiToCheck: number } | null;
  queries?: { open: number; unanswered: number; oldestOpen?: string | null; last30: number } | null;
  leave?: { staffOnLeaveToday: number; staffPending: number; childPending: number } | null;
  communication?: { notices30: number; diary7: number; lastActivity?: string | null; actions7: number } | null;
  exams?: { upcoming: number; nextOn?: string | null; completed: number } | null;
  enquiries?: Agg | null;
};

export const branchApi = {
  operations: (schoolId: string): Promise<BranchOperations> => request(`/head-office/branches/${schoolId}/operations`),
  supportHistory: (schoolId: string): Promise<SupportSessionView[]> => request(`/head-office/branches/${schoolId}/support-sessions`),
  startSupport: (schoolId: string, reason: string, minutes: number): Promise<{ session: SupportSessionView; accessToken: string; expiresIn: number; profile: AuthProfile }> =>
    request(`/head-office/branches/${schoolId}/support-sessions`, { method: 'POST', body: JSON.stringify({ reason, minutes }) }),
  endSupport: (id: string): Promise<SupportSessionView> => request(`/head-office/support-sessions/${id}/end`, { method: 'POST' })
};

// Owners who run several branches (#63).
export type MyBranch = { schoolId: string; name: string; city?: string | null; open: boolean; home: boolean; current: boolean };
export const branchAccessApi = {
  mine: (): Promise<MyBranch[]> => request('/me/branches'),
  /** A new session in that branch; it replaces this tab's session. */
  switchTo: async (schoolId: string): Promise<void> => {
    const res = await request<{ accessToken: string; refreshToken: string; profile: AuthProfile }>('/me/branch', { method: 'POST', body: JSON.stringify({ schoolId }) });
    saveSession(res);
  },
  report: (from?: string, to?: string): Promise<FranchiseReport> => request(`/reports/my-branches${from && to ? `?from=${from}&to=${to}` : ''}`),
  grants: (userId: string): Promise<{ userId: string; home: string; schoolIds: string[] }> => request(`/head-office/branch-admins/${userId}/branches`),
  setGrants: (userId: string, schoolIds: string[]): Promise<{ userId: string; home: string; schoolIds: string[] }> =>
    request(`/head-office/branch-admins/${userId}/branches`, { method: 'PUT', body: JSON.stringify({ schoolIds }) }),
};

// Head-office circulars and branch help requests (#41).
export type HoCircularSummary = {
  id: string; title: string; body: string; titleHi?: string | null; bodyHi?: string | null;
  category: string; audience: string; needsAck: boolean; createdByName?: string; createdAt: string;
  branches: number; delivered: number; failed: number; acknowledged: number; recipients: number;
};
export type HoCircularDetail = HoCircularSummary & {
  rows: { schoolId: string; schoolName: string; recipients: number; deliveredAt?: string | null; error?: string | null;
    acknowledgedAt?: string | null; acknowledgedByName?: string | null; read?: number | null }[];
};
export type BranchCircular = {
  id: string; title: string; body: string; titleHi?: string | null; bodyHi?: string | null; category: string; audience: string;
  needsAck: boolean; sentAt: string; sentByName?: string; recipients: number; acknowledgedAt?: string | null; acknowledgedByName?: string | null;
};
export type HelpRequest = {
  id: string; schoolId: string; schoolName: string; subject: string; category: string; status: 'OPEN' | 'ANSWERED' | 'CLOSED';
  raisedByName?: string; createdAt: string; updatedAt: string; closedAt?: string | null; messages?: number; lastFromHeadOffice?: boolean;
};
export type HelpThread = HelpRequest & { thread: { id: string; fromHeadOffice: boolean; authorName?: string; body: string; createdAt: string }[] };
export type SendCircular = { title: string; body: string; titleHi?: string; bodyHi?: string; category: string; audience: string; needsAck: boolean; schoolIds: string[] };

export const hoCommsApi = {
  circulars: (): Promise<HoCircularSummary[]> => request('/head-office/circulars'),
  circular: (id: string): Promise<HoCircularDetail> => request(`/head-office/circulars/${id}`),
  send: (body: SendCircular): Promise<HoCircularDetail> => request('/head-office/circulars', { method: 'POST', body: JSON.stringify(body) }),
  requests: (status?: string): Promise<HelpRequest[]> => request(`/head-office/help-requests${status ? `?status=${status}` : ''}`),
  request: (id: string): Promise<HelpThread> => request(`/head-office/help-requests/${id}`),
  reply: (id: string, body: string, close = false): Promise<HelpThread> =>
    request(`/head-office/help-requests/${id}/reply`, { method: 'POST', body: JSON.stringify({ body, close }) }),
};

export const branchHoApi = {
  circulars: (): Promise<BranchCircular[]> => request('/branch/circulars'),
  acknowledge: (id: string): Promise<{ acknowledgedAt: string; acknowledgedByName: string }> => request(`/branch/circulars/${id}/acknowledge`, { method: 'POST' }),
  requests: (): Promise<HelpRequest[]> => request('/branch/help-requests'),
  request: (id: string): Promise<HelpThread> => request(`/branch/help-requests/${id}`),
  raise: (subject: string, category: string, body: string): Promise<HelpThread> =>
    request('/branch/help-requests', { method: 'POST', body: JSON.stringify({ subject, category, body }) }),
  reply: (id: string, body: string, close = false): Promise<HelpThread> =>
    request(`/branch/help-requests/${id}/reply`, { method: 'POST', body: JSON.stringify({ body, close }) }),
};

// While a support view is open, the head office session waits here and the read-only support token is in use.
const SUPPORT_KEY = 'mgps-support';
export type SupportInfo = { session: SupportSessionView; back: StoredSession };

export function supportInfo(): SupportInfo | null {
  try {
    const raw = sessionStorage.getItem(SUPPORT_KEY);
    return raw ? (JSON.parse(raw) as SupportInfo) : null;
  } catch { return null; }
}

/** Switch this tab to the support view. The current session is kept to come back to. */
export function enterSupport(res: { session: SupportSessionView; accessToken: string; profile: AuthProfile }) {
  const raw = sessionStorage.getItem(SESSION_KEY);
  if (!raw) throw new Error('Sign in again first');
  sessionStorage.setItem(SUPPORT_KEY, JSON.stringify({ session: res.session, back: JSON.parse(raw) }));
  saveSession({ accessToken: res.accessToken, refreshToken: '', profile: res.profile });
  onSessionChanged?.({ accessToken: res.accessToken, refreshToken: '', profile: res.profile });
}

/** Back to the head office session (the server-side session is ended separately). */
export function leaveSupport(): SupportInfo | null {
  const info = supportInfo();
  if (!info) return null;
  sessionStorage.removeItem(SUPPORT_KEY);
  saveSession(info.back);
  onSessionChanged?.(info.back);
  return info;
}

/** End the support view on the server, then return to head office. */
export async function endSupport(): Promise<SupportInfo | null> {
  const info = leaveSupport();
  if (info) { try { await branchApi.endSupport(info.session.id); } catch { /* it ends by itself when time runs out */ } }
  return info;
}

// ---------------------------------------------------------------- head-office settings (#45)
export type HoSettings = {
  organisationName?: string | null; supportPhone?: string | null; supportEmail?: string | null;
  sellerGstin?: string | null; sellerAddress?: string | null; sac?: string | null; defaultThemeColor?: string | null;
  aiEnabled?: string | null; aiBranches?: string | null; aiDailyPerUser?: string | null; aiDailyTotal?: string | null;
  aiMonthlyBudgetUsd?: string | null; aiPriceInputUsdPerM?: string | null; aiPriceOutputUsdPerM?: string | null;
  aiExternalClients?: string | null;
};
export const hoSettingsApi = {
  all: () => request<HoSettings>('/head-office/settings'),
  update: (changes: Record<string, string>) => request<HoSettings>('/head-office/settings', { method: 'PUT', body: JSON.stringify(changes) }),
  publicView: () => request<HoSettings>('/head-office/settings/public')
};
