/**
 * What each role can do, in plain words, matching the server's permission map
 * (RolePermissionService). Shown wherever a role is chosen.
 */
export const ROLE_HELP: Record<string, { can: string; cannot?: string }> = {
  SUPER_ADMIN: { can: 'Runs head office: every branch, plans, the master curriculum and franchise reports.', cannot: 'Sees branch totals, not individual children’s contact details or dues.' },
  HO_READONLY: { can: 'Head office, read only: branch dashboards, reports and compliance.', cannot: 'Cannot change anything.' },
  HO_FINANCE: { can: 'Head office finance: fee and subscription reports for every branch, plans and billing.', cannot: 'No curriculum, users or branch set-up.' },
  HO_REGIONAL: { can: 'Regional manager: dashboards, reports and curriculum compliance for the branches they are given.', cannot: 'No other branches; cannot delete branches or change plans.' },
  SCHOOL_ADMIN: { can: 'Runs the branch: admissions, staff, fees, exams, notices, set-up and user logins.', cannot: 'Does not take class attendance (teachers do).' },
  PRINCIPAL: { can: 'Same as the school admin for teaching and admissions; can see but not create or delete logins.', cannot: 'Cannot add, change or remove user logins.' },
  TEACHER: { can: 'Their own classes only: attendance, marks and progress reports, lesson plans, class notices.', cannot: 'No fees, no other classes, no school-wide notices, cannot create or complete exams.' },
  ACCOUNTANT: { can: 'Fees: collect, record and report dues; sees parents’ contact details to follow up.', cannot: 'No academics, attendance or user changes.' },
  STAFF: { can: 'Sees the timetable and lesson plans.', cannot: 'No children’s records.' },
  PARENT: { can: 'Their own child: attendance, fees, progress, timetable, lesson plans and notices.', cannot: 'Nothing about other children.' },
  STUDENT: { can: 'Sees the timetable.' }
};
