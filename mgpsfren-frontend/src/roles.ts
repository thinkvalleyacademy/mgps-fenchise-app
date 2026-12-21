/**
 * What each role can do, in plain words, matching the server's permission map
 * (RolePermissionService). Shown wherever a role is chosen.
 */
export const ROLE_HELP: Record<string, { can: string; cannot?: string }> = {
  SUPER_ADMIN: { can: 'Runs head office: every branch, plans, the master curriculum and franchise reports.', cannot: 'Sees branch totals, not individual children’s contact details or dues.' },
  HO_READONLY: { can: 'Head office, read only: every branch’s details, franchise, fee and attendance reports, website enquiries and the audit log.', cannot: 'Cannot change anything, and sees totals, not children’s contact details.' },
  HO_FINANCE: { can: 'Head office finance, read only: fee collection and dues for every branch, and subscription plans.', cannot: 'Cannot change anything; no enquiries, users, curriculum or audit log.' },
  HO_REGIONAL: { can: 'Regional manager, read only: details, reports and the audit log for the branches assigned to them.', cannot: 'No other branches; cannot change anything.' },
  SCHOOL_ADMIN: { can: 'Runs the branch: admissions, staff, fees, exams, notices, set-up and user logins.', cannot: 'Does not take class attendance (teachers do).' },
  PRINCIPAL: { can: 'Same as the school admin for teaching and admissions; can see but not create or delete logins.', cannot: 'Cannot add, change or remove user logins.' },
  TEACHER: { can: 'Their own classes only: attendance, marks and progress reports, lesson plans, class notices.', cannot: 'No fees, no other classes, no school-wide notices, cannot create or complete exams.' },
  ACCOUNTANT: { can: 'Fees: collect, record and report dues; sees parents’ contact details to follow up.', cannot: 'No academics, attendance or user changes.' },
  STAFF: { can: 'Sees the timetable and lesson plans.', cannot: 'No children’s records.' },
  PARENT: { can: 'Their own child: attendance, fees, progress, timetable, lesson plans and notices.', cannot: 'Nothing about other children.' },
  STUDENT: { can: 'Sees the timetable.' }
};
