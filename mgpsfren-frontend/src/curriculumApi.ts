import { request } from './api';

export type CurriculumTrack = 'PLAY_NURSERY' | 'LKG' | 'UKG';
export type DayPlanStatus = 'PLANNED' | 'COMPLETED';
export type DayOfWeek = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

export const TRACK_LABELS: Record<CurriculumTrack, string> = {
  PLAY_NURSERY: 'Play + Nursery',
  LKG: 'LKG',
  UKG: 'UKG'
};

export interface WeekSummary {
  id: string;
  weekNo: number;
  monthName: string;
  startDate: string;
  endDate: string;
  theme: string;
  title: string | null;
  dayPlans: number;
  completedDayPlans: number;
}

export interface PeriodView {
  id: string;
  periodNo: number;
  subject: string;
  learningDomain: string | null;
  topic: string;
  objective: string | null;
  materials: string | null;
  activitySteps: string[];
  assessment: string | null;
  videoUrl: string | null;
  durationMinutes: number | null;
  done: boolean;
}

export interface DayPlanView {
  id: string;
  classId: string;
  dayOfWeek: DayOfWeek;
  planDate: string;
  title: string | null;
  homeConnection: string | null;
  teacherNote: string | null;
  status: DayPlanStatus;
  customized: boolean;
  completedBy: string | null;
  completedAt: string | null;
  periods: PeriodView[];
}

export interface ClassWeekView {
  id: string;
  classId: string;
  track: CurriculumTrack;
  learningOutcome: string | null;
  assessmentChecklist: string[];
  classNote: string | null;
  days: DayPlanView[];
}

export interface WeekDetail {
  week: WeekSummary;
  classes: ClassWeekView[];
}

export interface DayDetail {
  week: WeekSummary;
  learningOutcome: string | null;
  assessmentChecklist: string[];
  classNote: string | null;
  day: DayPlanView;
}

export interface ParentDay {
  dayOfWeek: DayOfWeek;
  planDate: string;
  title: string | null;
  topics: string[];
  homeConnection: string | null;
  status: DayPlanStatus;
}

export interface ParentWeekSummary {
  weekNo: number;
  monthName: string;
  startDate: string;
  theme: string;
  title: string | null;
  learningOutcome: string | null;
  days: ParentDay[];
}

export interface LoadLibraryResult {
  weeksCreated: number;
  classWeeksCreated: number;
  dayPlansCreated: number;
  dayPlansFilled: number;
  dayPlansSkippedCustomized: number;
}

export interface LibrarySummary {
  calendar: { weekNo: number; month: string; phase: string; theme: string; title: string; gapWeeksBefore: number }[];
  contentWeeks: Record<CurriculumTrack, number[]>;
}

export interface PeriodInput {
  subject: string;
  learningDomain?: string | null;
  topic: string;
  objective?: string | null;
  materials?: string | null;
  activitySteps?: string[];
  assessment?: string | null;
  videoUrl?: string | null;
  durationMinutes?: number | null;
}

const json = (body: unknown) => JSON.stringify(body);

export const curriculumApi = {
  library: () => request<LibrarySummary>('/curriculum/library'),
  load: (payload: { schoolId: string; academicYearId: string; firstMonday: string; classes: { classId: string; track: CurriculumTrack }[] }) =>
    request<LoadLibraryResult>('/curriculum/load', { method: 'POST', body: json(payload) }),
  weeks: (schoolId: string, academicYearId: string) =>
    request<WeekSummary[]>(`/curriculum/weeks?schoolId=${schoolId}&academicYearId=${academicYearId}`),
  week: (weekId: string, classId?: string) =>
    request<WeekDetail>(`/curriculum/weeks/${weekId}${classId ? `?classId=${classId}` : ''}`),
  parentWeek: (weekId: string, classId: string) =>
    request<ParentWeekSummary>(`/curriculum/weeks/${weekId}/parent-summary?classId=${classId}`),
  day: (schoolId: string, classId: string, date: string) =>
    request<DayDetail>(`/curriculum/day?schoolId=${schoolId}&classId=${classId}&date=${date}`),
  updateWeek: (weekId: string, body: { theme?: string; title?: string }) =>
    request<WeekSummary>(`/curriculum/weeks/${weekId}`, { method: 'PUT', body: json(body) }),
  shiftWeeks: (weekId: string, weeks: number) =>
    request<WeekSummary[]>(`/curriculum/weeks/${weekId}/shift`, { method: 'POST', body: json({ weeks }) }),
  updateDay: (dayPlanId: string, body: { title?: string; homeConnection?: string; teacherNote?: string }) =>
    request<DayPlanView>(`/curriculum/days/${dayPlanId}`, { method: 'PUT', body: json(body) }),
  completeDay: (dayPlanId: string, completed: boolean, teacherNote?: string) =>
    request<DayPlanView>(`/curriculum/days/${dayPlanId}/complete`, { method: 'POST', body: json({ completed, teacherNote }) }),
  savePeriod: (dayPlanId: string, periodNo: number, body: PeriodInput) =>
    request<PeriodView>(`/curriculum/days/${dayPlanId}/periods/${periodNo}`, { method: 'PUT', body: json(body) }),
  deletePeriod: (dayPlanId: string, periodNo: number) =>
    request<void>(`/curriculum/days/${dayPlanId}/periods/${periodNo}`, { method: 'DELETE' }),
  setPeriodDone: (periodId: string, done: boolean) =>
    request<PeriodView>(`/curriculum/periods/${periodId}/done`, { method: 'PATCH', body: json({ done }) })
};

/** Guess a class's track from its name or code ("Playgroup", "Nursery", "LKG", "UKG"). */
export function guessTrack(name: string, code?: string | null): CurriculumTrack | '' {
  const text = `${name} ${code ?? ''}`.toLowerCase();
  if (/\bukg\b|upper\s*k|senior\s*k|kg\s*2|kg-?ii/.test(text)) return 'UKG';
  if (/\blkg\b|lower\s*k|junior\s*k|kg\s*1|kg-?i\b/.test(text)) return 'LKG';
  if (/play|nursery|pre-?nursery|toddler/.test(text)) return 'PLAY_NURSERY';
  return '';
}

export function toIsoDate(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function formatDate(iso: string, opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' }): string {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, m - 1, d).toLocaleDateString('en-IN', opts);
}

export const DAY_SHORT: Record<string, string> = {
  MONDAY: 'Mon', TUESDAY: 'Tue', WEDNESDAY: 'Wed', THURSDAY: 'Thu', FRIDAY: 'Fri', SATURDAY: 'Sat', SUNDAY: 'Sun'
};
