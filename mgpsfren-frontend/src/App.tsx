import { useEffect, useMemo, useState, createContext, useContext } from 'react';
import CreateSchoolForm from './components/CreateSchoolForm';
import LoginModule from './components/LoginModule';
import SetPasswordPage from './components/SetPasswordPage';
import { ChangePasswordDialog, PasswordLinkDialog } from './components/PasswordDialogs';
import ConfirmDeleteDialog from './components/ui/ConfirmDeleteDialog';
import StudentDirectory from './components/StudentDirectory';
import DataDirectory from './components/ui/DataDirectory';
import { SkeletonRows } from './components/ui/States';
import FeeManagementModule from './components/FeeManagementModule';
import EnquiryModule from './components/EnquiryModule';
import AttendanceModule from './components/AttendanceModule';
import ExamModule from './components/ExamModule';
import CommunicationModule from './components/CommunicationModule';
import AuditLogModule from './components/AuditLogModule';
import UserLinksModal from './components/UserLinksModal';
import ParentPortalModule from './components/ParentPortalModule';
import ReportsModule from './components/ReportsModule';
import FranchiseDashboard from './components/FranchiseDashboard';
import TeacherTodayDashboard from './components/TeacherTodayDashboard';
import ImportStudentsDialog from './components/students/ImportStudentsDialog';
import { ClassScheduleModule } from './components/ClassScheduleModule';
import TimetableUploadsModule from './components/TimetableUploadsModule';
import SchoolThemeCard from './components/SchoolThemeCard';
import SchoolDashboard from './components/SchoolDashboard';
import StudentProfilePanel from './components/StudentProfilePanel';
import HousesDepartmentsModule from './components/HousesDepartmentsModule';
import { StaffAttendanceRegister, StaffLeavePanel } from './components/StaffAttendanceLeave';
import { applySchoolTheme } from './theme';
import { Bell, Menu } from 'lucide-react';
import { openInbox, resetUnread, useUnreadCount } from './inbox';
import { Sidebar, MODULE_SUBTITLES, initials } from './components/AppNav';

// The period-by-period timetable builder is kept for later; schools upload a timetable file for now.
const ADVANCED_TIMETABLE = import.meta.env.VITE_ENABLE_ADVANCED_TIMETABLE === 'true';
const ASSIGNABLE_ROLES = ['SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER', 'ACCOUNTANT', 'STAFF', 'PARENT', 'STUDENT'];

function rolesOf(profile: { role?: string; roles?: string[] } | null | undefined): string[] {
  if (!profile) return [];
  const all = new Set<string>(profile.roles ?? []);
  if (profile.role) all.add(profile.role);
  return Array.from(all);
}

function greeting(): string {
  const h = new Date().getHours();
  return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening';
}

function formatRole(role: string): string {
  return role.split('_').map((w) => w.charAt(0) + w.slice(1).toLowerCase()).join(' ');
}
import { CurriculumModule } from './components/CurriculumModule';
import { HeadOfficeCurriculum } from './components/HeadOfficeCurriculum';
import { SchoolCalendarModule } from './components/SchoolCalendarModule';
import { buildSchoolPreview, checkSuperAdminStatus, createSchool, createSubscriptionPlan, fetchSchools, fetchSubscriptionPlans, login, registerSuperAdmin, getSchool, getTenantSchoolOverview, updateSchool, updateSchoolStatus, registerUser, setPersonalDataAllowed, fetchUsers, updateUser, updateUserStatus, deleteUser, saveSession, restoreSession, logoutSession, onSessionChange, fetchAcademicYears, fetchAcademicYearOptions, createAcademicYear, activateAcademicYear, fetchClasses, fetchClassOptions, createClass, fetchSections, createSection, fetchSubjects, fetchSubjectOptions, createSubject, admitStudent, fetchStudents, updateStudent, deleteStudent, onboardStaff, fetchStaff, updateStaff, deleteStaff, fetchFeeStructures, fetchEnquiries, fetchSchedules, createSchedule, updateSchedule, deleteSchedule, duplicateSchedule, resolveLogoUrl, updateSubscriptionPlan } from './api';
import type {
  AuthProfile,
  SchoolRegistrationPayload,
  SchoolSummary,
  SubscriptionPlan,
  SubscriptionPlanDraft,
  TenantSchoolOverview,
  SuperAdminSetupPayload,
  SuperAdminStatus,
  SchoolStatus
} from './types';

// Auth Context
interface AuthContextType {
  user: AuthProfile | null;
  token: string | null;
}
const AuthContext = createContext<AuthContextType>({ user: null, token: null });
export const useAuth = () => useContext(AuthContext);

const initialForm: SchoolRegistrationPayload = {
  name: 'MGPS Horizon School',
  adminEmail: 'admin@horizon.mgps.example',
  adminPhone: '9876543210',
  address: '42 Palm Avenue, Near Central Park',
  city: 'Pune',
  state: 'Maharashtra',
  postalCode: '411001',
  logoUrl: '',
  subscriptionPlanId: 'basic'
};

const initialSetupForm: SuperAdminSetupPayload = {
  firstName: 'MGPS',
  lastName: 'Admin',
  email: 'superadmin@mgps.example',
  phone: '',
  password: '',
  setupToken: ''
};

function formatDate(value?: string) {
  if (!value) return 'Just now';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat('en-IN', {
    month: 'short',
    day: 'numeric',
    year: 'numeric'
  }).format(date);
}

const moduleDefinitions: Record<string, { description: string }> = {
  Dashboard: {
    description: 'Executive summary and KPI widgets for your role.'
  },
  'Academic Session': {
    description: 'Manage academic years and current active session.'
  },
  'School Calendar': {
    description: 'Weekly days off, holidays, breaks and terms.'
  },
  'Class Management': {
    description: 'Configure and manage school classes.'
  },
  'Section Management': {
    description: 'Manage class sections and student distribution.'
  },
  'Subject Management': {
    description: 'Define and assign subjects to classes.'
  },
  'Houses & Departments': {
    description: 'Student houses for activities and staff departments.'
  },
  'School Management': {
    description: 'View, filter, and manage franchise school records.'
  },
  'User Management': {
    description: 'Manage users, roles, and access permissions within your tenant.'
  },
  'Subscription Management': {
    description: 'Review and manage subscription plans and billing status.'
  },
  'Audit Logs': {
    description: 'Track system activity and user actions across the franchise.'
  },
  Reports: {
    description: 'Access system reports and generate operational insights.'
  },
  'Student Management': {
    description: 'Manage student records, classes, and enrollment status.'
  },
  'Staff Management': {
    description: 'Manage staff profiles, assignments, and attendance.'
  },
  Fees: {
    description: 'Manage fee structures, student dues and collection.'
  },
  Timetable: {
    description: 'Create and review class timetable schedules and assignments.'
  },
  Curriculum: {
    description: 'Daily class-wise lesson plans for Playgroup, Nursery, LKG and UKG.'
  },
  Attendance: {
    description: 'Track attendance and review daily attendance reports.'
  },
  Examination: {
    description: 'Exams, marks, progress reports and report cards.'
  },
  Communication: {
    description: 'Manage announcements, notices and messaging.'
  },
  Enquiries: {
    description: 'View public inquiries submitted through the website.'
  },
  'My Child': {
    description: 'Attendance, fees and progress reports for your child.'
  }
};


export default function App() {
  const isSetupRoute = window.location.pathname === '/setup/superadmin';
  const [setupStatus, setSetupStatus] = useState<SuperAdminStatus | null>(null);
  const [setupForm, setSetupForm] = useState<SuperAdminSetupPayload>(initialSetupForm);
  const [setupError, setSetupError] = useState<string | null>(null);
  const [setupSuccess, setSetupSuccess] = useState<string | null>(null);
  const [isSetupSubmitting, setIsSetupSubmitting] = useState(false);
  // A session saved in this tab survives a page reload (see api.ts saveSession).
  const [restoredSession] = useState(() => restoreSession());
  const [authProfile, setAuthProfile] = useState<AuthProfile | null>(restoredSession?.profile ?? null);
  const [accessToken, setAccessToken] = useState<string | null>(restoredSession?.accessToken ?? null);
  const [loginForm, setLoginForm] = useState({ schoolCode: '', email: '', password: '' });
  const [loginError, setLoginError] = useState<string | null>(null);
  const [isLoggingIn, setIsLoggingIn] = useState(false);
  const [availableModules, setAvailableModules] = useState<string[]>([]);
  const [selectedModule, setSelectedModule] = useState<string>(() => sessionStorage.getItem('mgps-module') ?? 'Dashboard');
  const [linkUser, setLinkUser] = useState<any | null>(null);
  const [passwordLinkFor, setPasswordLinkFor] = useState<{ user: any; isNew: boolean } | null>(null);
  const [showChangePassword, setShowChangePassword] = useState(false);
  // Office roles may reveal a child's parent phone; head office and teachers see masked numbers only.
  setPersonalDataAllowed(rolesOf(authProfile).some((r) => ['SCHOOL_ADMIN', 'PRINCIPAL', 'ACCOUNTANT'].includes(r)));
  const [userToDelete, setUserToDelete] = useState<any | null>(null);
  const [navOpen, setNavOpen] = useState(false);
  // Unread inbox items: one count for the nav badge, the topbar bell and the home screens.
  const unreadCount = useUnreadCount(!!authProfile && availableModules.includes('Communication'));
  useEffect(() => {
    const go = () => { setSelectedModule('Communication'); setNavOpen(false); };
    window.addEventListener('mgps-open-inbox', go);
    return () => window.removeEventListener('mgps-open-inbox', go);
  }, []);
  const [schoolView, setSchoolView] = useState<'list' | 'create' | 'edit' | 'view'>('list');
  const [selectedSchoolId, setSelectedSchoolId] = useState<string | null>(null);
  const [detailTab, setDetailTab] = useState<'overview' | 'users' | 'subscription' | 'activity'>('overview');
  const [tenantOverview, setTenantOverview] = useState<TenantSchoolOverview | null>(null);
  const [schoolUsers, setSchoolUsers] = useState<AuthProfile[]>([]);
  // Start as loading so "no users" never flashes before the first load.
  const [isUsersLoading, setIsUsersLoading] = useState(true);
  const [usersError, setUsersError] = useState<string | null>(null);
  const [showUserForm, setShowUserForm] = useState(false);
  const [editingUserId, setEditingUserId] = useState<string | null>(null);
  const [userForm, setUserForm] = useState({
    firstName: '',
    lastName: '',
    email: '',
    password: '',
    role: 'SCHOOL_ADMIN',
    additionalRoles: [] as string[]
  });

  const [schools, setSchools] = useState<SchoolSummary[]>([]);
  const [plans, setPlans] = useState<SubscriptionPlan[]>([]);
  const [plansError, setPlansError] = useState<string | null>(null);
  const [showPlanForm, setShowPlanForm] = useState(false);
  const [editingPlanId, setEditingPlanId] = useState<string | null>(null);
  const [planForm, setPlanForm] = useState<SubscriptionPlanDraft>({
    planName: '',
    description: '',
    maxStudents: 500,
    maxStaff: 50,
    maxUsers: 100,
    monthlyPrice: '4999',
    isActive: true
  });
  const [isLoadingSchools, setIsLoadingSchools] = useState(true);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (window.location.pathname === '/' && !isSetupRoute) {
      window.history.replaceState({}, '', '/login');
    }

    if (isSetupRoute) {
      checkSuperAdminStatus()
        .then((status) => setSetupStatus(status))
        .catch((err) => setSetupError(err instanceof Error ? err.message : 'Unable to determine super admin status'));
      return;
    }

    // The school list and plans are super-admin data: load them once a super admin is
    // signed in (fresh login or a restored session), never on the login page.
    if (!authProfile || !rolesOf(authProfile).includes('SUPER_ADMIN')) {
      setIsLoadingSchools(false);
      return;
    }

    let active = true;
    setIsLoadingSchools(true);

    fetchSchools()
      .then((items) => {
        if (!active) return;
        setSchools(items);
      })
      .catch((err) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Unable to fetch schools');
      })
      .finally(() => {
        if (active) setIsLoadingSchools(false);
      });

    fetchSubscriptionPlans()
      .then((items) => {
        if (!active) return;
        // Map backend plans to SubscriptionPlan type if needed (e.g. id -> planId)
        const mapped = (items ?? []).map(p => ({
          ...p,
          planId: (p as any).id || p.planId
        }));
        setPlans(mapped);
        setPlansError(null);
      })
      .catch(err => {
        if (!active) return;
        console.error('Failed to fetch subscription plans', err);
        setPlans([]);
        setPlansError(err instanceof Error ? err.message : 'Unable to fetch subscription plans');
      });

    return () => {
      active = false;
    };
  }, [isSetupRoute, authProfile]);

  useEffect(() => {
    if (authProfile) {
      const modules = getModulesForRoles(rolesOf(authProfile));
      setAvailableModules(modules);
      setSelectedModule((current) => (modules.includes(current) ? current : modules[0]));
      if (window.location.pathname !== '/dashboard') {
        window.history.replaceState({}, '', '/dashboard');
      }
    }
  }, [authProfile]);

  useEffect(() => {
    sessionStorage.setItem('mgps-module', selectedModule);
  }, [selectedModule]);

  useEffect(() => {
    // Silent token refresh updates the profile/token; a failed refresh logs out.
    onSessionChange((session) => {
      if (session) {
        setAccessToken(session.accessToken);
        setAuthProfile(session.profile);
      } else {
        resetToLogin();
      }
    });
    return () => onSessionChange(null);
  }, []);

  useEffect(() => {
    // Colour the portal with the user's own school theme (never the theme of a school a
    // super admin happens to be inspecting). Cached so the next visit doesn't flash.
    const own = authProfile?.schoolId && tenantOverview?.school.schoolId === authProfile.schoolId;
    if (!authProfile?.schoolId) {
      applySchoolTheme(null);
      localStorage.removeItem('mgps-theme');
    } else if (own) {
      applySchoolTheme(tenantOverview?.school.themeColor);
      if (tenantOverview?.school.themeColor) localStorage.setItem('mgps-theme', tenantOverview.school.themeColor);
      else localStorage.removeItem('mgps-theme');
    }
  }, [authProfile?.schoolId, tenantOverview]);

  useEffect(() => {
    if (selectedModule === 'User Management' && authProfile?.schoolId) {
      loadSchoolUsers(authProfile.schoolId);
    }
  }, [selectedModule, authProfile?.schoolId]);

  useEffect(() => {
    // Loaded once per login (rather than per-module) so the school's logo/name
    // are available in the topbar across every module, not just Dashboard.
    if (authProfile?.schoolId) {
      loadTenantOverview(authProfile.schoolId);
    }
  }, [authProfile?.schoolId]);

  function getModulesForRoles(roles: string[]) {
    const schoolAdmin = ['Dashboard', 'Academic Session', 'School Calendar', 'Class Management', 'Section Management', 'Subject Management', 'Houses & Departments', 'User Management', 'Student Management', 'Staff Management', 'Fees', 'Timetable', 'Curriculum', 'Attendance', 'Examination', 'Communication', 'Reports'];
    const moduleMap: Record<string, string[]> = {
      SUPER_ADMIN: ['Dashboard', 'School Management', 'User Management', 'Curriculum', 'Subscription Management', 'Enquiries', 'Audit Logs', 'Reports'],
      SCHOOL_ADMIN: schoolAdmin,
      PRINCIPAL: schoolAdmin,
      TEACHER: ['Dashboard', 'Timetable', 'Curriculum', 'Attendance', 'Examination', 'Communication', 'School Calendar'],
      ACCOUNTANT: ['Dashboard', 'Fees', 'Reports'],
      STAFF: ['Dashboard', 'Timetable', 'Communication'],
      PARENT: ['My Child', 'Timetable', 'Curriculum', 'Communication', 'School Calendar'],
      STUDENT: ['My Child', 'Timetable', 'Communication']
    };
    // Union across every role the user holds, in a stable order.
    // The first granted module is where the user lands: Dashboard for staff, My Child for families.
    const order = ['Dashboard', 'My Child', ...moduleMap.SUPER_ADMIN, ...schoolAdmin];
    const granted = new Set(roles.flatMap((role) => moduleMap[role] ?? []));
    const modules = order.filter((m, i) => granted.has(m) && order.indexOf(m) === i);
    return modules.length > 0 ? modules : ['Dashboard'];
  }


  const selectedSchool = useMemo(() => {
    if (!selectedSchoolId) return null;
    return schools.find((s) => s.schoolId === selectedSchoolId) ?? null;
  }, [schools, selectedSchoolId]);

  const activeUserManagementSchoolId = selectedSchoolId ?? authProfile?.schoolId ?? null;

  function renderUserManagementPanel(options: { embedded?: boolean } = {}) {
    const canSelectSchool = authProfile?.role === 'SUPER_ADMIN' && !options.embedded;

    return (
      <section className={options.embedded ? 'users-panel' : 'module-panel'}>
        <div className="module-header">
          <div>
            <p className="section-label">User Management</p>
            <h2>Manage user roles and access</h2>
          </div>
          <span className="badge">Permissions</span>
        </div>

        {canSelectSchool && (
          <div style={{ marginBottom: 20 }}>
            <select className="secondary" value={selectedSchoolId ?? ''} onChange={(e) => {
              const schoolId = e.target.value || null;
              setSelectedSchoolId(schoolId);
              setSchoolUsers([]);
              if (schoolId) {
                loadSchoolUsers(schoolId);
                loadTenantOverview(schoolId);
              }
            }}>
              <option value="">Select school</option>
              {schools.map((school) => (
                <option key={school.schoolId} value={school.schoolId}>{school.name}</option>
              ))}
            </select>
          </div>
        )}

        {!activeUserManagementSchoolId ? (
          <div className="empty-state">
            <strong>Select a school to manage users.</strong>
            <p>Tenant users will appear after a school is selected.</p>
          </div>
        ) : (
          <>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 20 }}>
              <h3>Users</h3>
              {!showUserForm && (
                <button className="primary small" onClick={() => {
                  resetUserForm();
                  setShowUserForm(true);
                }}>Add User</button>
              )}
            </div>

            {showUserForm ? (
              <form onSubmit={handleCreateUser} className="card-form-wrap">
                <div className="form-grid">
                  <label>
                    First Name
                    <input value={userForm.firstName} onChange={e => setUserForm({ ...userForm, firstName: e.target.value })} required />
                  </label>
                  <label>
                    Last Name
                    <input value={userForm.lastName} onChange={e => setUserForm({ ...userForm, lastName: e.target.value })} required />
                  </label>
                  <label>
                    Email
                    <input type="email" value={userForm.email} onChange={e => setUserForm({ ...userForm, email: e.target.value })} required />
                  </label>
                  <label>
                    Role
                    <select value={userForm.role} onChange={e => setUserForm({ ...userForm, role: e.target.value, additionalRoles: userForm.additionalRoles.filter(r => r !== e.target.value) })}>
                      {ASSIGNABLE_ROLES.map(r => <option key={r} value={r}>{formatRole(r)}</option>)}
                    </select>
                  </label>
                </div>
                <fieldset className="role-picker">
                  <legend>Additional roles <span className="hint">(optional, e.g. a principal who also teaches)</span></legend>
                  {ASSIGNABLE_ROLES.filter(r => r !== userForm.role).map(r => (
                    <label key={r} className="role-option">
                      <input
                        type="checkbox"
                        checked={userForm.additionalRoles.includes(r)}
                        onChange={e => setUserForm({
                          ...userForm,
                          additionalRoles: e.target.checked
                            ? [...userForm.additionalRoles, r]
                            : userForm.additionalRoles.filter(x => x !== r)
                        })}
                      />
                      {formatRole(r)}
                    </label>
                  ))}
                </fieldset>
                {error && <p className="error">{error}</p>}
                <div className="actions" style={{ marginTop: 16 }}>
                  <button type="submit" className="primary" disabled={isSubmitting}>
                    {isSubmitting ? 'Saving...' : editingUserId ? 'Update User' : 'Create User'}
                  </button>
                  <button type="button" className="secondary" onClick={() => {
                    resetUserForm();
                    setShowUserForm(false);
                  }}>Cancel</button>
                </div>
              </form>
            ) : (
              <DataDirectory
                rows={schoolUsers}
                rowKey={(u) => u.userId}
                loading={isUsersLoading}
                error={usersError}
                onRetry={() => activeUserManagementSchoolId && loadSchoolUsers(activeUserManagementSchoolId)}
                noun={['login', 'logins']}
                emptyText="No logins yet. Use “Add User” to create the first one."
                searchPlaceholder="Name or email"
                matches={(u, q) => `${u.firstName ?? ''} ${u.lastName ?? ''} ${u.email ?? ''}`.toLowerCase().includes(q)}
                defaultSort={{ key: 'name', dir: 'asc' }}
                filters={[
                  { label: 'Role', options: [{ value: '', label: 'All roles' }, ...ASSIGNABLE_ROLES.map((r) => ({ value: r, label: formatRole(r) }))], test: (u, v) => rolesOf(u).includes(v) },
                  { label: 'Status', options: [{ value: '', label: 'Any status' }, { value: 'ACTIVE', label: 'Active' }, { value: 'INACTIVE', label: 'Suspended' }, { value: 'LOCKED', label: 'Locked' }], test: (u, v) => u.status === v }
                ]}
                columns={[
                  { key: 'name', label: 'Name', sortValue: (u) => `${u.firstName ?? ''} ${u.lastName ?? ''}`, render: (u) => <strong>{u.firstName} {u.lastName}</strong> },
                  { key: 'email', label: 'Email', sortValue: (u) => u.email, render: (u) => u.email },
                  { key: 'role', label: 'Role', sortValue: (u) => rolesOf(u).map(formatRole).join(', '), render: (u) => rolesOf(u).map(r => <span key={r} className="badge" style={{ marginRight: 4 }}>{formatRole(r)}</span>) },
                  { key: 'status', label: 'Status', sortValue: (u) => u.status, render: (u) => <span className={`status-pill ${u.status.toLowerCase()}`}>{u.status === 'INACTIVE' ? 'Suspended' : u.status.charAt(0) + u.status.slice(1).toLowerCase()}</span> },
                  { key: 'last', label: 'Last sign-in', sortValue: (u) => u.lastLoginAt ?? '', render: (u) => u.lastLoginAt ? new Date(u.lastLoginAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : <span className="muted">Never</span> }
                ]}
                actions={(user) => <>
                  <button className="secondary small" type="button" onClick={() => handleEditUser(user)}>Edit</button>
                  <button className="secondary small" type="button" onClick={() => setPasswordLinkFor({ user, isNew: false })}>Password link</button>
                  {rolesOf(user).includes('TEACHER') && <button className="secondary small" type="button" onClick={() => setLinkUser({ ...user, role: 'TEACHER' })}>Classes</button>}
                  {rolesOf(user).includes('PARENT') && <button className="secondary small" type="button" onClick={() => setLinkUser({ ...user, role: 'PARENT' })}>Children</button>}
                  {user.status !== 'ACTIVE' && <button className="secondary small" type="button" onClick={() => handleUserStatusChange(user.userId, 'ACTIVE')}>Activate</button>}
                  {user.status === 'ACTIVE' && <button className="secondary small" type="button" onClick={() => handleUserStatusChange(user.userId, 'INACTIVE')}>Suspend</button>}
                  {user.status !== 'LOCKED' && <button className="secondary small" type="button" onClick={() => handleUserStatusChange(user.userId, 'LOCKED')}>Lock</button>}
                  <button className="secondary small error-text" type="button" onClick={() => setUserToDelete(user)} disabled={user.userId === authProfile?.userId} title={user.userId === authProfile?.userId ? 'You can’t delete your own account' : undefined}>Delete</button>
                </>}
              />
            )}
          </>
        )}
        {userToDelete && (
          <ConfirmDeleteDialog title="Delete this login?" name={`${userToDelete.firstName} ${userToDelete.lastName}`.trim()}
            onConfirm={() => handleDeleteUser(userToDelete.userId)} onClose={() => setUserToDelete(null)}>
            <p style={{ margin: 0 }}><strong>{userToDelete.firstName} {userToDelete.lastName}</strong> ({userToDelete.email}) will no longer be able to sign in.
              To stop access for a while instead, use <strong>Suspend</strong>.</p>
          </ConfirmDeleteDialog>
        )}
        {passwordLinkFor && activeUserManagementSchoolId && (
          <PasswordLinkDialog user={passwordLinkFor.user} schoolId={activeUserManagementSchoolId} isNewUser={passwordLinkFor.isNew} onClose={() => setPasswordLinkFor(null)} />
        )}
        {linkUser && (
          <UserLinksModal
            user={linkUser}
            schoolId={linkUser.schoolId ?? authProfile?.schoolId ?? ''}
            onClose={() => setLinkUser(null)}
          />
        )}
      </section>
    );
  }

  function renderModuleContent() {
    // School Admin Specific Data Fetching (Simplified)
    const schoolId = authProfile?.schoolId;
    const myRoles = rolesOf(authProfile);

    switch (selectedModule) {
      case 'Academic Session':
        return <AcademicSessionModule schoolId={schoolId!} />;
      case 'Class Management':
        return <ClassManagementModule schoolId={schoolId!} />;
      case 'Section Management':
        return <SectionManagementModule schoolId={schoolId!} />;
      case 'Subject Management':
        return <SubjectManagementModule schoolId={schoolId!} />;
      case 'Student Management':
        return <StudentManagementModule schoolId={schoolId!} school={tenantOverview?.school} />;
      case 'Staff Management':
        return <StaffWorkspace schoolId={schoolId!} approverName={`${authProfile?.firstName ?? ''} ${authProfile?.lastName ?? ''}`.trim()} />;
      case 'Houses & Departments':
        return <HousesDepartmentsModule schoolId={schoolId!} />;
      case 'Fees':
        return <FeeManagementModule schoolId={schoolId!} />;
      case 'Timetable':
        if (ADVANCED_TIMETABLE) {
          return <ClassScheduleModule schoolId={schoolId!} />;
        }
        return <TimetableUploadsModule schoolId={schoolId!} canManage={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r))} />;
      case 'School Calendar':
        return <SchoolCalendarModule schoolId={schoolId!} canManage={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r))} />;
      case 'Curriculum':
        // Head office manages the curriculum for every branch; it has no school of its own here.
        if (myRoles.includes('SUPER_ADMIN') && !schoolId) {
          return <HeadOfficeCurriculum />;
        }
        // Multi-role users get the most capable curriculum view they are entitled to.
        return <CurriculumModule schoolId={schoolId!} role={['SUPER_ADMIN', 'SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER'].find(r => myRoles.includes(r)) ?? authProfile?.role ?? ''} />;
      case 'School Management':
        return (
          <section className="module-panel">
            <div className="module-header">
              <div>
                <p className="section-label">School Management</p>
                <h2>{schoolView === 'list' ? 'Franchise school registry' : schoolView === 'create' ? 'Onboard new school' : schoolView === 'edit' ? `Edit ${selectedSchool?.name}` : 'School details'}</h2>
              </div>
              <span className="badge">{schoolView === 'list' ? `${schools.length} schools` : schoolView.toUpperCase()}</span>
            </div>

            <div style={{ display: 'flex', gap: 12, marginBottom: 12 }}>
              <button type="button" className={`secondary ${schoolView === 'list' ? 'active' : ''}`} onClick={() => { setSchoolView('list'); setSelectedSchoolId(null); }}>
                List
              </button>
              <button type="button" className={`primary ${schoolView === 'create' ? 'active' : ''}`} onClick={() => { setSchoolView('create'); setSelectedSchoolId(null); }}>
                Create School
              </button>
            </div>

            {schoolView === 'list' && (
              schools.length === 0 ? (
                <div className="empty-state">
                  <strong>No schools available yet</strong>
                  <p>Once schools are registered, they will appear here with status, subscription and admin details.</p>
                </div>
              ) : (
                <div className="table-wrap">
                  <table className="module-table">
                    <thead>
                      <tr>
                        <th>School</th>
                        <th>Admin email</th>
                        <th>Status</th>
                        <th>Plan</th>
                        <th>Created</th>
                        <th>Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      {schools.map((school) => (
                        <tr key={school.schoolId}>
                          <td>{school.name}</td>
                          <td>{school.adminEmail}</td>
                          <td>
                            <span className={`status-pill ${school.status.toLowerCase()}`}>{school.status}</span>
                          </td>
                          <td>{school.subscriptionPlan?.planName ?? 'N/A'}</td>
                          <td>{formatDate(school.createdAt)}</td>
                          <td>
                            <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap' }}>
                              <button type="button" className="secondary small" onClick={() => handleViewSchool(school.schoolId)}>View</button>
                              <button type="button" className="secondary small" onClick={() => handleInitiateEditSchool(school.schoolId)}>Edit</button>
                              {school.status !== 'ACTIVE' && (
                                <button type="button" className="secondary small" onClick={() => handleSchoolStatusChange(school.schoolId, 'ACTIVE')}>Activate</button>
                              )}
                              {school.status === 'ACTIVE' && (
                                <button type="button" className="secondary small" onClick={() => handleSchoolStatusChange(school.schoolId, 'SUSPENDED')}>Suspend</button>
                              )}
                              {school.status !== 'INACTIVE' && (
                                <button type="button" className="secondary small" onClick={() => handleSchoolStatusChange(school.schoolId, 'INACTIVE')}>Inactive</button>
                              )}
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )
            )}

            {schoolView === 'create' && (
              <div className="card-form-wrap">
                <CreateSchoolForm
                  plans={plans}
                  submitting={isSubmitting}
                  onSubmit={handleCreateSchool}
                  onCancel={() => setSchoolView('list')}
                  onCreatePlan={() => { setSelectedModule('Subscription Management'); setShowPlanForm(true); }}
                />
                {plansError && <p className="error" style={{ marginTop: 12 }}>Could not load subscription plans: {plansError}</p>}
                {error && <p className="error" style={{ marginTop: 12 }}>{error}</p>}
              </div>
            )}

            {schoolView === 'edit' && selectedSchool && (
              <div className="card-form-wrap">
                <CreateSchoolForm
                  plans={plans}
                  submitting={isSubmitting}
                  submitLabel="Update school"
                  initial={{
                    name: selectedSchool.name,
                    adminEmail: selectedSchool.adminEmail,
                    adminPhone: selectedSchool.adminPhone ?? '',
                    address: '', // Simplified for now
                    city: selectedSchool.city ?? '',
                    state: selectedSchool.state ?? '',
                    postalCode: '',
                    logoUrl: selectedSchool.logoUrl ?? '',
                    themeColor: selectedSchool.themeColor ?? '',
                    subscriptionPlanId: selectedSchool.subscriptionPlan?.planId ?? plans[0]?.planId ?? ''
                  }}
                  onSubmit={handleEditSchool}
                  onCancel={() => { setSchoolView('list'); setSelectedSchoolId(null); }}
                />
                {error && <p className="error" style={{ marginTop: 12 }}>{error}</p>}
              </div>
            )}

            {schoolView === 'view' && selectedSchool && (
              <div className="detail-view">
                <div style={{ display: 'flex', gap: 12, marginBottom: 24, borderBottom: '1px solid var(--border)' }}>
                  <button className={`nav-item ${detailTab === 'overview' ? 'active' : ''}`} onClick={() => setDetailTab('overview')} style={{ border: 'none', background: 'transparent', padding: '12px 0', marginRight: 24, borderBottom: detailTab === 'overview' ? '2px solid var(--accent)' : 'none', borderRadius: 0 }}>Overview</button>
                  <button className={`nav-item ${detailTab === 'users' ? 'active' : ''}`} onClick={() => setDetailTab('users')} style={{ border: 'none', background: 'transparent', padding: '12px 0', marginRight: 24, borderBottom: detailTab === 'users' ? '2px solid var(--accent)' : 'none', borderRadius: 0 }}>Users</button>
                  <button className={`nav-item ${detailTab === 'subscription' ? 'active' : ''}`} onClick={() => setDetailTab('subscription')} style={{ border: 'none', background: 'transparent', padding: '12px 0', marginRight: 24, borderBottom: detailTab === 'subscription' ? '2px solid var(--accent)' : 'none', borderRadius: 0 }}>Subscription</button>
                  <button className={`nav-item ${detailTab === 'activity' ? 'active' : ''}`} onClick={() => setDetailTab('activity')} style={{ border: 'none', background: 'transparent', padding: '12px 0', borderBottom: detailTab === 'activity' ? '2px solid var(--accent)' : 'none', borderRadius: 0 }}>Activity Logs</button>
                </div>

                {detailTab === 'overview' && (
                  <>
                    <div className="detail-grid">
                      <div className="detail-item">
                        <label>School Name</label>
                        <p>{selectedSchool.name}</p>
                      </div>
                      <div className="detail-item">
                        <label>Status</label>
                        <p className={`status-pill ${selectedSchool.status.toLowerCase()}`}>{selectedSchool.status}</p>
                      </div>
                      <div className="detail-item">
                        <label>Admin Contact</label>
                        <p>{selectedSchool.adminEmail}</p>
                        <p>{selectedSchool.adminPhone}</p>
                      </div>
                      <div className="detail-item">
                        <label>Location</label>
                        <p>{selectedSchool.city}, {selectedSchool.state}</p>
                      </div>
                      <div className="detail-item">
                        <label>Subscription</label>
                        <p><strong>{selectedSchool.subscriptionPlan?.planName}</strong></p>
                        <p>{selectedSchool.subscriptionPlan?.monthlyPrice} / month</p>
                      </div>
                      <div className="detail-item">
                        <label>Database</label>
                        <p><code>{selectedSchool.databaseName}</code></p>
                      </div>
                      <div className="detail-item">
                        <label>Created Date</label>
                        <p>{formatDate(selectedSchool.createdAt)}</p>
                      </div>
                    </div>
                    <TenantDashboardCards dashboard={tenantOverview?.dashboard} />
                  </>
                )}

                {detailTab === 'users' && (
                  renderUserManagementPanel({ embedded: true })
                )}

                {detailTab === 'subscription' && (
                  <div className="detail-grid">
                    <div className="detail-item">
                      <label>Plan</label>
                      <p><strong>{tenantOverview?.school.subscriptionPlanName ?? 'No plan assigned'}</strong></p>
                    </div>
                    <div className="detail-item">
                      <label>Monthly price</label>
                      <p>{tenantOverview?.school.monthlyPrice ?? 0}</p>
                    </div>
                    <div className="detail-item">
                      <label>Student limit</label>
                      <p>{tenantOverview?.school.maxStudents ?? 0}</p>
                    </div>
                    <div className="detail-item">
                      <label>Staff limit</label>
                      <p>{tenantOverview?.school.maxStaff ?? 0}</p>
                    </div>
                    <div className="detail-item">
                      <label>User limit</label>
                      <p>{tenantOverview?.school.maxUsers ?? 0}</p>
                    </div>
                  </div>
                )}

                {detailTab === 'activity' && (
                  <div className="table-wrap">
                    <table className="module-table">
                      <thead>
                        <tr>
                          <th>Timestamp</th>
                          <th>Actor</th>
                          <th>Action</th>
                          <th>Entity</th>
                        </tr>
                      </thead>
                      <tbody>
                        {(tenantOverview?.activity ?? []).length === 0 ? (
                          <tr><td colSpan={4}>No tenant activity recorded.</td></tr>
                        ) : tenantOverview?.activity.map(activity => (
                          <tr key={activity.id}>
                            <td>{formatDate(activity.createdAt)}</td>
                            <td>{activity.actorEmail ?? 'System'}</td>
                            <td>{activity.action}</td>
                            <td>{activity.entityType ?? 'N/A'}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}

                <div className="actions" style={{ marginTop: 32 }}>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button type="button" className="primary" onClick={() => handleInitiateEditSchool(selectedSchool.schoolId)}>
                      Edit School
                    </button>
                    {selectedSchool.status !== 'ACTIVE' && (
                      <button type="button" className="secondary" onClick={() => handleSchoolStatusChange(selectedSchool.schoolId, 'ACTIVE')}>
                        Activate
                      </button>
                    )}
                    {selectedSchool.status === 'ACTIVE' && (
                      <button type="button" className="secondary" onClick={() => handleSchoolStatusChange(selectedSchool.schoolId, 'SUSPENDED')}>
                        Suspend
                      </button>
                    )}
                    <button type="button" className="secondary" onClick={() => setSchoolView('list')}>
                      Back to List
                    </button>
                  </div>
                </div>
              </div>
            )}
          </section>
        );

      case 'Dashboard':
        if (myRoles.includes('TEACHER') && !myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r)) && schoolId) {
          return <TeacherTodayDashboard schoolId={schoolId} onOpen={setSelectedModule} />;
        }
        if (authProfile?.schoolId) {
          const canManage = myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r));
          return (
            <SchoolDashboard schoolId={authProfile.schoolId} counts={tenantOverview?.dashboard} onOpen={setSelectedModule}>
              {canManage && (
                <SchoolThemeCard
                  schoolId={authProfile.schoolId}
                  themeColor={tenantOverview?.school.themeColor}
                  onSaved={(color) => setTenantOverview((cur) => cur ? { ...cur, school: { ...cur.school, themeColor: color } } : cur)}
                />
              )}
            </SchoolDashboard>
          );
        }
        return <FranchiseDashboard schools={schools} onOpen={setSelectedModule} />;

      case 'User Management':
        return renderUserManagementPanel();


      case 'Subscription Management':
        return (
          <section className="module-panel">
            <div className="module-header">
              <div>
                <p className="section-label">Subscription Management</p>
                <h2>Plan assignment and billing</h2>
              </div>
              <div style={{ display: 'flex', gap: 8 }}>
                <button type="button" className="primary small" onClick={() => {
                  setEditingPlanId(null);
                  setPlanForm({ planName: '', description: '', maxStudents: 500, maxStaff: 50, maxUsers: 100, monthlyPrice: '4999', isActive: true });
                  setShowPlanForm((current) => !current || editingPlanId !== null);
                }}>{showPlanForm && !editingPlanId ? 'Hide form' : 'Create Plan'}</button>
                <span className="badge">Subscriptions</span>
              </div>
            </div>

            {showPlanForm && (
              <form onSubmit={handleCreatePlan} style={{ display: 'grid', gap: 12, marginBottom: 20, padding: 16, borderRadius: 12, background: 'var(--surface-2)' }}>
                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 12 }}>
                  <label style={{ display: 'grid', gap: 6 }}>
                    <span>Plan name</span>
                    <input value={planForm.planName} onChange={(e) => setPlanForm((cur) => ({ ...cur, planName: e.target.value }))} placeholder="FREE / BASIC" required />
                  </label>
                  <label style={{ display: 'grid', gap: 6 }}>
                    <span>Monthly price</span>
                    <input type="number" value={planForm.monthlyPrice ?? ''} onChange={(e) => setPlanForm((cur) => ({ ...cur, monthlyPrice: e.target.value }))} placeholder="4999" required />
                  </label>
                  <label style={{ display: 'grid', gap: 6 }}>
                    <span>Max students</span>
                    <input type="number" value={planForm.maxStudents ?? ''} onChange={(e) => setPlanForm((cur) => ({ ...cur, maxStudents: Number(e.target.value) }))} />
                  </label>
                  <label style={{ display: 'grid', gap: 6 }}>
                    <span>Max staff</span>
                    <input type="number" value={planForm.maxStaff ?? ''} onChange={(e) => setPlanForm((cur) => ({ ...cur, maxStaff: Number(e.target.value) }))} />
                  </label>
                  <label style={{ display: 'grid', gap: 6 }}>
                    <span>Max users</span>
                    <input type="number" value={planForm.maxUsers ?? ''} onChange={(e) => setPlanForm((cur) => ({ ...cur, maxUsers: Number(e.target.value) }))} />
                  </label>
                </div>
                <label style={{ display: 'grid', gap: 6 }}>
                  <span>Description</span>
                  <textarea value={planForm.description ?? ''} onChange={(e) => setPlanForm((cur) => ({ ...cur, description: e.target.value }))} rows={3} placeholder="Describe the plan" />
                </label>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button type="submit" className="primary small" disabled={isSubmitting}>{isSubmitting ? 'Saving...' : editingPlanId ? 'Update plan' : 'Save plan'}</button>
                  <button type="button" className="secondary small" onClick={() => { setShowPlanForm(false); setEditingPlanId(null); }}>Cancel</button>
                </div>
              </form>
            )}

            <div className="module-card-grid">
              {plans.map((plan) => (
                <article key={plan.planId} className="module-card">
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 12 }}>
                    <h4>{plan.planName}</h4>
                    <span className="badge">{plan.planId.toUpperCase()}</span>
                  </div>
                  <p>{plan.description}</p>
                  <div style={{ margin: '16px 0', borderTop: '1px solid var(--border)', paddingTop: 12 }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                      <span>Students</span>
                      <strong>{plan.maxStudents?.toLocaleString()}</strong>
                    </div>
                    <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                      <span>Staff</span>
                      <strong>{plan.maxStaff?.toLocaleString()}</strong>
                    </div>
                  </div>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <strong style={{ fontSize: '1.4rem', color: 'var(--gold)' }}>{plan.monthlyPrice}</strong>
                    <button className="secondary small" type="button" onClick={() => {
                      setEditingPlanId(plan.planId);
                      setPlanForm({
                        planName: plan.planName,
                        description: plan.description ?? '',
                        maxStudents: plan.maxStudents,
                        maxStaff: plan.maxStaff,
                        maxUsers: (plan as any).maxUsers,
                        monthlyPrice: plan.monthlyPrice != null ? String(plan.monthlyPrice) : '',
                        isActive: (plan as any).isActive ?? true
                      });
                      setShowPlanForm(true);
                      window.scrollTo({ top: 0, behavior: 'smooth' });
                    }}>Edit</button>
                  </div>
                </article>
              ))}
            </div>
          </section>
        );

      case 'Audit Logs':
        return <AuditLogModule schools={schools} />;

      case 'Reports':
        return <ReportsModule role={authProfile?.role ?? ''} schoolId={schoolId} schools={schools} schoolName={tenantOverview?.school.schoolName} />;

      case 'Enquiries':
        return <EnquiryModule />;

      case 'Attendance':
        return <AttendanceModule schoolId={schoolId!} canMark={myRoles.includes('TEACHER')} canSeeOverview={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN'].includes(r))} />;

      case 'My Child':
        return <ParentPortalModule />;

      case 'Examination':
        return <ExamModule schoolId={schoolId!} schoolName={tenantOverview?.school.schoolName} canManage={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN'].includes(r))} />;

      case 'Communication':
        return <CommunicationModule schoolId={schoolId!} canPost={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER'].includes(r))} canRunAlerts={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL'].includes(r))} schoolWide={myRoles.some(r => ['SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN'].includes(r))} currentUserId={authProfile?.userId} />;

    }
  }

  function updateLoginField<K extends keyof typeof loginForm>(key: K, value: string) {
    setLoginForm((current) => ({ ...current, [key]: value }));
  }

  async function handleLoginSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setLoginError(null);
    setIsLoggingIn(true);

    try {
      const response = await login(loginForm);
      saveSession(response);
      setAuthProfile(response.profile);
      setAccessToken(response.accessToken);
    } catch (err) {
      setLoginError(err instanceof Error ? err.message : 'Unable to login');
    } finally {
      setIsLoggingIn(false);
    }
  }

  function resetToLogin() {
    resetUnread();
    applySchoolTheme(null);
    localStorage.removeItem('mgps-theme');
    sessionStorage.removeItem('mgps-module');
    setSelectedModule('Dashboard');
    setAuthProfile(null);
    setAccessToken(null);
    setLoginForm({ schoolCode: '', email: '', password: '' });
    window.history.replaceState({}, '', '/login');
  }

  function logout() {
    void logoutSession(); // revokes the tokens on the server
    resetToLogin();
  }

  function updateSetupField<K extends keyof SuperAdminSetupPayload>(key: K, value: SuperAdminSetupPayload[K]) {
    setSetupForm((current) => ({ ...current, [key]: value }));
  }

  async function handleCreateSchool(payload: SchoolRegistrationPayload) {
    setIsSubmitting(true);
    setError(null);
    try {
      await createSchool(payload);
      setSchoolView('list');
      const refreshed = await fetchSchools();
      setSchools(refreshed);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to create school');
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleEditSchool(payload: SchoolRegistrationPayload) {
    if (!selectedSchoolId) return;
    setIsSubmitting(true);
    setError(null);
    try {
      await updateSchool(selectedSchoolId, payload);
      setSchoolView('list');
      setSelectedSchoolId(null);
      const refreshed = await fetchSchools();
      setSchools(refreshed);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update school');
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleSchoolStatusChange(schoolId: string, status: SchoolStatus) {
    setError(null);
    try {
      const updated = await updateSchoolStatus(schoolId, status);
      setSchools((current) => current.map((school) => (
        school.schoolId === schoolId ? { ...school, ...updated } : school
      )));
      if (selectedSchoolId === schoolId) {
        loadTenantOverview(schoolId);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update school status');
    }
  }

  async function handleCreatePlan(event: React.FormEvent) {
    event.preventDefault();
    setIsSubmitting(true);
    setError(null);
    try {
      if (editingPlanId) {
        await updateSubscriptionPlan(editingPlanId, planForm);
        setEditingPlanId(null);
        setShowPlanForm(false);
        const refreshedPlans = await fetchSubscriptionPlans();
        setPlans(refreshedPlans.map((plan) => ({ ...plan, planId: (plan as any).id || plan.planId })));
        return;
      }
      const createdPlan = await createSubscriptionPlan(planForm);
      const normalizedPlan = {
        ...createdPlan,
        planId: (createdPlan as any).planId ?? (createdPlan as any).id ?? ''
      } as SubscriptionPlan;
      setPlans((current) => [normalizedPlan, ...current]);
      setShowPlanForm(false);
      setPlanForm({
        planName: '',
        description: '',
        maxStudents: 500,
        maxStaff: 50,
        maxUsers: 100,
        monthlyPrice: '4999',
        isActive: true
      });
      const refreshed = await fetchSubscriptionPlans();
      setPlans(refreshed.map((plan) => ({ ...plan, planId: (plan as any).id || plan.planId })));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to create plan');
    } finally {
      setIsSubmitting(false);
    }
  }

  function handleViewSchool(schoolId: string) {
    setSelectedSchoolId(schoolId);
    setSchoolView('view');
    setDetailTab('overview');
    loadSchoolUsers(schoolId);
    loadTenantOverview(schoolId);
  }

  async function loadTenantOverview(schoolId: string) {
    try {
      setTenantOverview(await getTenantSchoolOverview(schoolId));
    } catch (err) {
      console.error('Failed to load tenant school information', err);
      setTenantOverview(null);
    }
  }

  async function loadSchoolUsers(schoolId: string) {
    setIsUsersLoading(true);
    setUsersError(null);
    try {
      const users = await fetchUsers(schoolId);
      setSchoolUsers(users);
    } catch (err) {
      setUsersError(err instanceof Error ? err.message : 'Could not load users');
    } finally {
      setIsUsersLoading(false);
    }
  }

  async function handleCreateUser(e: React.FormEvent) {
    e.preventDefault();
    const targetSchoolId = activeUserManagementSchoolId;
    if (!targetSchoolId) return;
    setIsSubmitting(true);
    try {
      if (editingUserId) {
        await updateUser(editingUserId, {
          schoolId: targetSchoolId,
          firstName: userForm.firstName,
          lastName: userForm.lastName,
          email: userForm.email,
          role: userForm.role,
          additionalRoles: userForm.additionalRoles
        });
      } else {
        // No password is typed in: the new user sets their own from a one-time link.
        const created = await registerUser({ ...userForm, password: '', schoolId: targetSchoolId });
        if (created?.userId) setPasswordLinkFor({ user: created, isNew: true });
      }
      setShowUserForm(false);
      resetUserForm();
      loadSchoolUsers(targetSchoolId);
      loadTenantOverview(targetSchoolId);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to create user');
    } finally {
      setIsSubmitting(false);
    }
  }

  /** Throws on failure so the confirm dialog can show the reason. */
  async function handleDeleteUser(userId: string) {
    const targetSchoolId = activeUserManagementSchoolId;
    if (!targetSchoolId) return;
    await deleteUser(userId, targetSchoolId);
    loadSchoolUsers(targetSchoolId);
    loadTenantOverview(targetSchoolId);
  }

  async function handleUserStatusChange(userId: string, status: string) {
    const targetSchoolId = activeUserManagementSchoolId;
    if (!targetSchoolId) return;
    try {
      await updateUserStatus(userId, { schoolId: targetSchoolId, status });
      loadSchoolUsers(targetSchoolId);
      loadTenantOverview(targetSchoolId);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update user status');
    }
  }

  function handleEditUser(user: AuthProfile) {
    setEditingUserId(user.userId);
    setUserForm({
      firstName: user.firstName || '',
      lastName: user.lastName || '',
      email: user.email || '',
      password: '',
      role: user.role || 'SCHOOL_ADMIN',
      additionalRoles: user.additionalRoles ?? []
    });
    setShowUserForm(true);
  }

  function resetUserForm() {
    setEditingUserId(null);
    setUserForm({ firstName: '', lastName: '', email: '', password: '', role: 'SCHOOL_ADMIN', additionalRoles: [] });
  }

  function handleInitiateEditSchool(schoolId: string) {
    setSelectedSchoolId(schoolId);
    setSchoolView('edit');
  }

  async function handleSuperAdminSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setIsSetupSubmitting(true);
    setSetupError(null);
    setSetupSuccess(null);

    try {
      const response = await registerSuperAdmin(setupForm);
      setSetupSuccess('Super admin account created successfully. Logging you in...');
      setSetupStatus({ hasSuperAdmin: true });
      
      // Auto-login
      saveSession(response);
      setAuthProfile(response.profile);
      setAccessToken(response.accessToken);
    } catch (err) {
      setSetupError(err instanceof Error ? err.message : 'Unable to create super admin');
    } finally {
      setIsSetupSubmitting(false);
    }
  }

  if (window.location.pathname === '/set-password') {
    return <SetPasswordPage />;
  }

  if (isSetupRoute) {
    return (
      <div className="auth-page">
        <main className="auth-main wide">
          <div className="auth-brand">
            <span className="brand-mark" aria-hidden>MG</span>
            <div>
              <strong>MGPS System Setup</strong>
              <span>{setupStatus?.hasSuperAdmin ? 'A super admin already exists' : 'Create the first super admin account'}</span>
            </div>
          </div>
          <section className="card form-panel">
            <div className="card-header">
              <div>
                <p className="section-label">Hidden setup route</p>
                <h3>/setup/superadmin</h3>
              </div>
              <span className="badge">Bootstrap</span>
            </div>

            {setupStatus?.hasSuperAdmin ? (
              <div className="empty-state">
                <strong>Super Admin already configured</strong>
                <p>The system is already initialized. Please use the login flow to continue.</p>
              </div>
            ) : (
              <form onSubmit={handleSuperAdminSubmit}>
                <div className="form-grid">
                  <label>
                    First name
                    <input
                      value={setupForm.firstName}
                      onChange={(event) => updateSetupField('firstName', event.target.value)}
                      placeholder="First name"
                    />
                  </label>

                  <label>
                    Last name
                    <input
                      value={setupForm.lastName}
                      onChange={(event) => updateSetupField('lastName', event.target.value)}
                      placeholder="Last name"
                    />
                  </label>

                  <label>
                    Email
                    <input
                      type="email"
                      value={setupForm.email}
                      onChange={(event) => updateSetupField('email', event.target.value)}
                      placeholder="superadmin@mgps.example"
                    />
                  </label>

                  <label>
                    Phone
                    <input
                      value={setupForm.phone}
                      onChange={(event) => updateSetupField('phone', event.target.value)}
                      placeholder="9876543210"
                    />
                  </label>

                  <label className="full">
                    Password
                    <input
                      type="password"
                      value={setupForm.password}
                      onChange={(event) => updateSetupField('password', event.target.value)}
                      placeholder="Strong password"
                    />
                  </label>

                  <label className="full">
                    Setup token
                    <input
                      type="password"
                      value={setupForm.setupToken ?? ''}
                      onChange={(event) => updateSetupField('setupToken', event.target.value)}
                      placeholder="SETUP_TOKEN from the server's .env"
                      autoComplete="off"
                    />
                  </label>
                </div>

                {setupError ? <p className="error">{setupError}</p> : null}
                {setupSuccess ? <p className="success">{setupSuccess}</p> : null}

                <div className="actions">
                  <button type="submit" className="primary" disabled={isSetupSubmitting}>
                    {isSetupSubmitting ? 'Creating...' : 'Create Super Admin'}
                  </button>
                  <p className="hint">This route is hidden and intended for the first-time bootstrap only. After creation, use the login screen.</p>
                </div>
              </form>
            )}
          </section>
        </main>
      </div>
    );
  }

  if (!authProfile) {
    return (
      <div className="auth-page">
        <main className="auth-main">
          <div className="auth-brand">
            <span className="brand-mark" aria-hidden>MG</span>
            <div>
              <strong>MGPS School Portal</strong>
              <span>Sign in to continue</span>
            </div>
          </div>
          <LoginModule
            loginForm={loginForm}
            updateLoginField={updateLoginField}
            handleLoginSubmit={handleLoginSubmit}
            isLoggingIn={isLoggingIn}
            loginError={loginError}
          />
        </main>
      </div>
    );
  }

  return (
    <AuthContext.Provider value={{ user: authProfile, token: accessToken }}>
      <div className={`app-shell ${navOpen ? 'nav-open' : ''}`}>
        <Sidebar
          modules={availableModules}
          badges={unreadCount ? { Communication: unreadCount } : undefined}
          selected={selectedModule}
          onSelect={(m) => { setSelectedModule(m); setNavOpen(false); window.scrollTo({ top: 0 }); }}
          brand={{
            name: authProfile.schoolId ? (tenantOverview?.school.schoolName ?? 'Loading school…') : 'MGPS Franchise',
            sub: authProfile.schoolId ? [tenantOverview?.school.city, 'School portal'].filter(Boolean).join(' · ') : 'Head office console',
            logo: authProfile.schoolId && tenantOverview?.school.logoUrl ? resolveLogoUrl(tenantOverview.school.logoUrl) : undefined
          }}
          user={{
            name: `${authProfile.firstName ?? ''} ${authProfile.lastName ?? ''}`.trim() || authProfile.email,
            roleLabel: rolesOf(authProfile).map(formatRole).join(', '),
            initials: initials(authProfile.firstName, authProfile.lastName)
          }}
          onLogout={logout}
          onChangePassword={() => setShowChangePassword(true)}
          onClose={() => setNavOpen(false)}
        />
        <div className="sidebar-backdrop" onClick={() => setNavOpen(false)} />
        {showChangePassword && <ChangePasswordDialog onClose={() => setShowChangePassword(false)} />}

        <div className="main-area">
          <header className="topbar">
            <div className="page-title">
              <button type="button" className="icon-button menu-toggle" onClick={() => setNavOpen(true)} aria-label="Open menu"><Menu size={20} /></button>
              <div>
                <h1>{selectedModule === 'Dashboard' ? `${greeting()}, ${authProfile.firstName ?? ''}`.trim() : selectedModule}</h1>
                <p className="page-sub">
                  {selectedModule === 'Dashboard'
                    ? new Date().toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })
                    : MODULE_SUBTITLES[selectedModule] ?? moduleDefinitions[selectedModule]?.description}
                </p>
              </div>
            </div>
            <div className="topbar-meta">
              {availableModules.includes('Communication') && (
                <button type="button" className="icon-button inbox-bell" onClick={openInbox}
                  aria-label={unreadCount ? `Inbox, ${unreadCount} unread` : 'Inbox'} title={unreadCount ? `${unreadCount} unread in your inbox` : 'Inbox'}>
                  <Bell size={19} aria-hidden />
                  {!!unreadCount && <span className="count-badge" aria-hidden>{unreadCount > 99 ? '99+' : unreadCount}</span>}
                </button>
              )}
              <span className="badge hide-sm">{rolesOf(authProfile).map(formatRole).join(' · ')}</span>
            </div>
          </header>

          <main className="module-shell">
            {renderModuleContent()}
          </main>
        </div>
      </div>
    </AuthContext.Provider>
  );
}

function TenantDashboardCards({ dashboard }: { dashboard?: TenantSchoolOverview['dashboard'] }) {
  if (!dashboard) {
    return (
      <div className="empty-state">
        <strong>Loading tenant dashboard</strong>
        <p>Counts will appear after the tenant database responds.</p>
      </div>
    );
  }

  const attendanceRecords = dashboard.studentAttendanceRecords + dashboard.staffAttendanceRecords;

  return (
    <>
      <div className="module-card-grid" style={{ marginTop: 18 }}>
        <article className="module-card">
          <h4>Students</h4>
          <p>{dashboard.students.toLocaleString('en-IN')} enrolled student records.</p>
        </article>
        <article className="module-card">
          <h4>Staff</h4>
          <p>{dashboard.staff.toLocaleString('en-IN')} staff profiles in this tenant.</p>
        </article>
        <article className="module-card">
          <h4>Users</h4>
          <p>{dashboard.users.toLocaleString('en-IN')} application user accounts.</p>
        </article>
        <article className="module-card">
          <h4>Attendance coverage</h4>
          <p>{dashboard.attendanceCoveragePercent.toFixed(2)}% with at least one attendance record.</p>
        </article>
      </div>
      <div className="module-card-grid" style={{ marginTop: 18 }}>
        <article className="module-card">
          <h4>Classes</h4>
          <p>{dashboard.classes.toLocaleString('en-IN')} configured class records.</p>
        </article>
        <article className="module-card">
          <h4>Sessions</h4>
          <p>{dashboard.sessions.toLocaleString('en-IN')} academic sessions available.</p>
        </article>
        <article className="module-card">
          <h4>Attendance records</h4>
          <p>{attendanceRecords.toLocaleString('en-IN')} student and staff entries.</p>
        </article>
      </div>
    </>
  );
}

function StudentManagementModule({ schoolId, school }: { schoolId: string; school?: TenantSchoolOverview['school'] | null }) {
  const [studentToDelete, setStudentToDelete] = useState<any | null>(null);
  const [studentsError, setStudentsError] = useState<string | null>(null);
  function loadStudents() {
    setLoading(true);
    setStudentsError(null);
    fetchStudents(schoolId)
      .then(setStudents)
      .catch((e) => setStudentsError(e instanceof Error ? e.message : 'Could not load students'))
      .finally(() => setLoading(false));
  }
  const [profileStudent, setProfileStudent] = useState<any | null>(null);
  const [students, setStudents] = useState<any[]>([]);
  const [classes, setClasses] = useState<any[]>([]);
  const [sections, setSections] = useState<any[]>([]);
  const [availableFees, setAvailableFees] = useState<any[]>([]);
  const [selectedFeeIds, setSelectedFeeIds] = useState<string[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [importing, setImporting] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [editingStudentId, setEditingStudentId] = useState<string | null>(null);
  const [form, setForm] = useState({
    firstName: '',
    lastName: '',
    email: '',
    phone: '',
    classId: '',
    sectionId: ''
  });

  useEffect(() => {
    loadStudents();
    fetchClasses(schoolId).then(setClasses);
  }, [schoolId]);

  useEffect(() => {
    if (form.classId) {
      fetchSections(form.classId).then(setSections);
      fetchAcademicYears(schoolId).then(years => {
        const activeYear = years.find(y => y.isActive);
        if (activeYear) {
          fetchFeeStructures(schoolId, activeYear.yearId).then(structures => {
            const classFees = structures.filter((s: any) => s.classId === null || s.classId === form.classId);
            setAvailableFees(classFees);
            setSelectedFeeIds(classFees.filter((s: any) => s.isDefault).map((s: any) => s.id));
          });
        } else {
          setAvailableFees([]);
          setSelectedFeeIds([]);
        }
      });
    } else {
      setSections([]);
      setAvailableFees([]);
      setSelectedFeeIds([]);
    }
  }, [form.classId, schoolId]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      if (editingStudentId) {
        await updateStudent(editingStudentId, {
          firstName: form.firstName,
          lastName: form.lastName,
          email: form.email,
          phone: form.phone
        });
      } else {
        await admitStudent({
          ...form,
          schoolId,
          feeStructureIds: selectedFeeIds
        });
      }

      setShowForm(false);
      resetStudentForm();
      setSelectedFeeIds([]);
      fetchStudents(schoolId).then(setStudents);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to save student');
    }
  }

  function resetStudentForm() {
    setEditingStudentId(null);
    setForm({ firstName: '', lastName: '', email: '', phone: '', classId: '', sectionId: '' });
  }

  function handleEditStudent(student: any) {
    setEditingStudentId(student.studentId);
    setShowForm(true);
    setForm({
      firstName: student.firstName || '',
      lastName: student.lastName || '',
      email: student.email || '',
      phone: student.phone || '',
      classId: student.classId || '',
      sectionId: student.sectionId || ''
    });

    if (student.classId) {
      fetchSections(student.classId).then(setSections);
    }
  }

  async function handleDeleteStudent(studentId: string) {
    await deleteStudent(studentId);
    fetchStudents(schoolId).then(setStudents);
  }

  const toggleFee = (id: string) => {
    setSelectedFeeIds(prev => prev.includes(id) ? prev.filter(fid => fid !== id) : [...prev, id]);
  };

  return (
    <section className="module-panel">
      {studentToDelete && (
        <ConfirmDeleteDialog title="Delete this child’s record?" name={`${studentToDelete.firstName} ${studentToDelete.lastName ?? ''}`.trim()}
          onConfirm={() => handleDeleteStudent(studentToDelete.studentId)} onClose={() => setStudentToDelete(null)}>
          <p style={{ margin: 0 }}>All of <strong>{studentToDelete.firstName} {studentToDelete.lastName}</strong>’s details will be removed. If the child has left the school, use <strong>Profile → Transfer / TC</strong> instead so their history is kept.</p>
        </ConfirmDeleteDialog>
      )}
      <div className="module-header">
        <div>
          <p className="section-label">Student Management</p>
          <h2>Student Directory</h2>
        </div>
        <div className="actions" style={{ margin: 0 }}>
          <button className="secondary small" type="button" onClick={() => setImporting(true)}>Import from spreadsheet</button>
          <button className="primary small" onClick={() => {
            if (showForm) {
              resetStudentForm();
              setShowForm(false);
            } else {
              setShowForm(true);
            }
          }}>{showForm ? 'Cancel' : 'New Admission'}</button>
        </div>
      </div>
      {notice && <p className="notice" role="status" style={{ marginBottom: 12 }}>{notice} <button type="button" className="link-button" onClick={() => setNotice(null)}>Dismiss</button></p>}
      {importing && (
        <ImportStudentsDialog schoolId={schoolId} onClose={() => setImporting(false)}
          onDone={(message) => { setImporting(false); setNotice(message); loadStudents(); }} />
      )}

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>First Name <input value={form.firstName} onChange={e => setForm({ ...form, firstName: e.target.value })} required /></label>
            <label>Last Name <input value={form.lastName} onChange={e => setForm({ ...form, lastName: e.target.value })} required /></label>
            <label>Email (optional) <input type="email" value={form.email} onChange={e => setForm({ ...form, email: e.target.value })} /></label>
            <label>Phone <input value={form.phone} onChange={e => setForm({ ...form, phone: e.target.value })} /></label>
            {!editingStudentId && (
              <label>Class
                <select value={form.classId} onChange={e => setForm({ ...form, classId: e.target.value })} required>
                  <option value="">Select Class</option>
                  {classes.map(c => <option key={c.classId} value={c.classId}>{c.name}</option>)}
                </select>
              </label>
            )}
            {!editingStudentId && (
              <label>Section
                <select value={form.sectionId} onChange={e => setForm({ ...form, sectionId: e.target.value })} required>
                  <option value="">Select Section</option>
                  {sections.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
                </select>
              </label>
            )}
            {editingStudentId && (
              <div style={{ gridColumn: '1 / -1', padding: '12px 14px', background: 'var(--surface-2)', borderRadius: 8 }}>
                <p className="hint">Admission number and class/section cannot be changed from this quick edit form.</p>
              </div>
            )}
          </div>

          {form.classId && availableFees.length > 0 && !editingStudentId && (
            <div style={{ marginTop: 16 }}>
              <p className="section-label">Applicable Fees</p>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(200px, 1fr))', gap: 10, marginTop: 8 }}>
                {availableFees.map(fee => (
                  <label key={fee.id} style={{ display: 'flex', alignItems: 'center', gap: 8, padding: 8, background: 'var(--surface-2)', borderRadius: 4, cursor: 'pointer' }}>
                    <input type="checkbox" checked={selectedFeeIds.includes(fee.id)} onChange={() => toggleFee(fee.id)} />
                    <div>
                      <strong style={{ display: 'block', fontSize: '0.9rem' }}>{fee.feeCategoryName}</strong>
                      <span className="hint">₹{fee.amount.toLocaleString()}</span>
                    </div>
                  </label>
                ))}
              </div>
              <p className="hint" style={{ marginTop: 8 }}>Selected fees will be assigned to the student upon admission. Default fees are pre-selected.</p>
            </div>
          )}

          {form.classId && availableFees.length === 0 && (
              <div style={{ marginTop: 16, padding: 12, background: 'rgba(255,165,0,0.1)', borderRadius: 4, border: '1px solid rgba(255,165,0,0.2)' }}>
                  <p className="hint" style={{ color: 'var(--gold)' }}>
                      <strong>Note:</strong> No fee structures found for the selected class in the current active session. 
                      Please ensure a session is <strong>Activated</strong> in the 'Academic Session' module and fees are defined in 'Fees' &rarr; 'Structure'.
                  </p>
              </div>
          )}

          <button type="submit" className="primary" style={{ marginTop: 24 }}>
            {editingStudentId ? 'Update Student' : 'Confirm Admission'}
          </button>
        </form>
      )}

      <StudentDirectory schoolId={schoolId} students={students} loading={loading} error={studentsError} classes={classes}
        onRetry={loadStudents} onProfile={setProfileStudent} onEdit={handleEditStudent} onDelete={setStudentToDelete}
        onChanged={(message) => { if (message) setNotice(message); fetchStudents(schoolId).then(setStudents); }} />
      {profileStudent && (
        <StudentProfilePanel
          schoolId={schoolId}
          student={profileStudent}
          school={school}
          onClose={() => setProfileStudent(null)}
          onChanged={() => fetchStudents(schoolId).then((list) => {
            setStudents(list);
            const fresh = list.find((x: any) => x.studentId === profileStudent.studentId);
            if (fresh) setProfileStudent(fresh);
          })}
        />
      )}
    </section>
  );
}

function StaffWorkspace({ schoolId, approverName }: { schoolId: string; approverName: string }) {
  const [tab, setTab] = useState<'directory' | 'attendance' | 'leave'>('directory');
  return (
    <>
      <div className="cur-tabs" role="tablist" style={{ marginBottom: 16 }}>
        {([['directory', 'Directory'], ['attendance', 'Staff attendance'], ['leave', 'Leave requests']] as const).map(([id, label]) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} className={`cur-tab ${tab === id ? 'active' : ''}`} onClick={() => setTab(id)}>{label}</button>
        ))}
      </div>
      {tab === 'directory' && <StaffManagementModule schoolId={schoolId} />}
      {tab === 'attendance' && (
        <section className="module-panel">
          <div className="module-header"><div><p className="section-label">Staff</p><h2>Daily staff attendance</h2></div></div>
          <StaffAttendanceRegister schoolId={schoolId} />
        </section>
      )}
      {tab === 'leave' && (
        <section className="module-panel">
          <div className="module-header"><div><p className="section-label">Staff</p><h2>Leave requests</h2></div></div>
          <StaffLeavePanel schoolId={schoolId} approverName={approverName || 'School admin'} />
        </section>
      )}
    </>
  );
}

function StaffManagementModule({ schoolId }: { schoolId: string }) {
  const [staffToDelete, setStaffToDelete] = useState<any | null>(null);
  const [staff, setStaff] = useState<any[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [editingStaffId, setEditingStaffId] = useState<string | null>(null);
  const [form, setForm] = useState({
    firstName: '',
    lastName: '',
    email: '',
    phone: '',
    payrollEmployeeId: '',
    designation: 'TEACHER',
    joiningDate: new Date().toISOString().split('T')[0]
  });

  const [staffError, setStaffError] = useState<string | null>(null);
  function loadStaff() {
    setLoading(true);
    setStaffError(null);
    fetchStaff(schoolId)
      .then(setStaff)
      .catch((e) => setStaffError(e instanceof Error ? e.message : 'Could not load staff'))
      .finally(() => setLoading(false));
  }
  useEffect(loadStaff, [schoolId]); // eslint-disable-line react-hooks/exhaustive-deps

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      if (editingStaffId) {
        await updateStaff(editingStaffId, {
          firstName: form.firstName,
          lastName: form.lastName,
          email: form.email,
          phone: form.phone,
          designation: form.designation,
          payrollEmployeeId: form.payrollEmployeeId
        });
      } else {
        await onboardStaff({
          ...form,
          schoolId
        });
      }
      setShowForm(false);
      resetStaffForm();
      fetchStaff(schoolId).then(setStaff);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to save staff');
    }
  }

  function resetStaffForm() {
    setEditingStaffId(null);
    setForm({ firstName: '', lastName: '', email: '', phone: '', payrollEmployeeId: '', designation: 'TEACHER', joiningDate: new Date().toISOString().split('T')[0] });
  }

  function handleEditStaff(member: any) {
    setEditingStaffId(member.staffId);
    setShowForm(true);
    setForm({
      firstName: member.firstName || '',
      lastName: member.lastName || '',
      email: member.email || '',
      phone: member.phone || '',
      payrollEmployeeId: member.payrollEmployeeId || '',
      designation: member.designation || 'TEACHER',
      joiningDate: member.joiningDate ? new Date(member.joiningDate).toISOString().split('T')[0] : new Date().toISOString().split('T')[0]
    });
  }

  async function handleDeleteStaff(staffId: string) {
    await deleteStaff(staffId);
    fetchStaff(schoolId).then(setStaff);
  }

  return (
    <section className="module-panel">
      {staffToDelete && (
        <ConfirmDeleteDialog title="Delete this staff record?" name={`${staffToDelete.firstName} ${staffToDelete.lastName ?? ''}`.trim()}
          onConfirm={() => handleDeleteStaff(staffToDelete.staffId)} onClose={() => setStaffToDelete(null)}>
          <p style={{ margin: 0 }}>The staff record for <strong>{staffToDelete.firstName} {staffToDelete.lastName}</strong> will be removed. Their login, if they have one, stays until you delete it in User Management.</p>
        </ConfirmDeleteDialog>
      )}
      <div className="module-header">
        <div>
          <p className="section-label">Staff Management</p>
          <h2>Staff Directory</h2>
        </div>
        <button className="primary small" onClick={() => {
          if (showForm) {
            resetStaffForm();
            setShowForm(false);
          } else {
            setShowForm(true);
          }
        }}>{showForm ? 'Cancel' : 'Onboard Staff'}</button>
      </div>

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>First Name <input value={form.firstName} onChange={e => setForm({ ...form, firstName: e.target.value })} required /></label>
            <label>Last Name <input value={form.lastName} onChange={e => setForm({ ...form, lastName: e.target.value })} required /></label>
            <label>Email <input type="email" value={form.email} onChange={e => setForm({ ...form, email: e.target.value })} required /></label>
            <label>Phone <input value={form.phone} onChange={e => setForm({ ...form, phone: e.target.value })} /></label>
            <label>Payroll ID (optional) <input value={form.payrollEmployeeId} onChange={e => setForm({ ...form, payrollEmployeeId: e.target.value })} /></label>
            <label>Designation
              <select value={form.designation} onChange={e => setForm({ ...form, designation: e.target.value })} required>
                <option value="TEACHER">TEACHER</option>
                <option value="PRINCIPAL">PRINCIPAL</option>
                <option value="STAFF">STAFF</option>
                <option value="ACCOUNTANT">ACCOUNTANT</option>
              </select>
            </label>
            <label>Joining Date <input type="date" value={form.joiningDate} onChange={e => setForm({ ...form, joiningDate: e.target.value })} required /></label>
          </div>
          {editingStaffId && (
            <div style={{ marginTop: 12, padding: 12, background: 'var(--surface-2)', borderRadius: 8 }}>
              <p className="hint">Employee code is generated automatically by the backend and cannot be changed here.</p>
            </div>
          )}
          <button type="submit" className="primary" style={{ marginTop: 12 }}>
            {editingStaffId ? 'Update Staff' : 'Complete Onboarding'}
          </button>
        </form>
      )}

      <DataDirectory
        rows={staff}
        rowKey={(s: any) => s.staffId}
        loading={loading}
        error={staffError}
        onRetry={loadStaff}
        noun={['staff member', 'staff']}
        emptyText="No staff added yet. Use “Onboard Staff” to add the first person."
        searchPlaceholder="Name, employee ID, designation or email"
        matches={(s: any, q) => [`${s.firstName ?? ''} ${s.lastName ?? ''}`, s.employeeCode, s.designation, s.email, s.departmentName]
          .some((v) => (v ?? '').toLowerCase().includes(q))}
        defaultSort={{ key: 'name', dir: 'asc' }}
        filters={[
          { label: 'Designation', options: [{ value: '', label: 'All designations' }, ...Array.from(new Set(staff.map((s: any) => s.designation).filter(Boolean))).sort().map((d: any) => ({ value: d, label: d }))], test: (s: any, v) => s.designation === v },
          { label: 'Status', options: [{ value: 'current', label: 'Current staff' }, { value: '', label: 'Everyone' }, { value: 'left', label: 'Inactive or resigned' }],
            test: (s: any, v) => v === 'current' ? !['INACTIVE', 'RESIGNED'].includes(s.status) : ['INACTIVE', 'RESIGNED'].includes(s.status) }
        ]}
        columns={[
          { key: 'name', label: 'Name', sortValue: (s: any) => `${s.firstName ?? ''} ${s.lastName ?? ''}`, render: (s: any) => <strong>{s.firstName} {s.lastName}</strong> },
          { key: 'code', label: 'Emp ID', sortValue: (s: any) => s.employeeCode, render: (s: any) => s.employeeCode || '—' },
          { key: 'designation', label: 'Designation', sortValue: (s: any) => s.designation, render: (s: any) => <span className="badge">{s.designation || 'Staff'}</span> },
          { key: 'email', label: 'Email', render: (s: any) => s.email || '—' },
          { key: 'joined', label: 'Joined', sortValue: (s: any) => s.joiningDate, render: (s: any) => s.joiningDate ? formatDate(s.joiningDate) : '—' },
          { key: 'status', label: 'Status', sortValue: (s: any) => s.status, render: (s: any) => <span className={`status-pill ${['INACTIVE', 'RESIGNED'].includes(s.status) ? 'inactive' : 'active'}`}>{(s.status || 'ACTIVE').replace('_', ' ').toLowerCase()}</span> }
        ]}
        actions={(s: any) => <>
          <button className="secondary small" type="button" onClick={() => handleEditStaff(s)}>Edit</button>
          <button className="secondary small error-text" type="button" onClick={() => setStaffToDelete(s)}>Delete</button>
        </>}
      />
    </section>
  );
}

// --- SUB-MODULE COMPONENTS (Phase 2) ---

function AcademicSessionModule({ schoolId }: { schoolId: string }) {
  const [sessions, setSessions] = useState<any[]>([]);
  const [sessionOptions, setSessionOptions] = useState<any[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ name: '', startDate: '', endDate: '' });

  useEffect(() => {
    fetchAcademicYears(schoolId).then(setSessions).finally(() => setLoading(false));
    fetchAcademicYearOptions().then(setSessionOptions).catch(() => setSessionOptions([]));
  }, [schoolId]);

  function applySessionOption(optionName: string) {
    const option = sessionOptions.find(item => item.name === optionName);
    if (!option) {
      setForm({ name: '', startDate: '', endDate: '' });
      return;
    }
    setForm({ name: option.name, startDate: option.startDate, endDate: option.endDate });
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      await createAcademicYear({ ...form, schoolId });
      setShowForm(false);
      setForm({ name: '', startDate: '', endDate: '' });
      fetchAcademicYears(schoolId).then(setSessions);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to create session');
    }
  }

  async function handleActivate(yearId: string) {
    try {
      await activateAcademicYear(yearId, schoolId);
      fetchAcademicYears(schoolId).then(setSessions);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to activate session');
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Academic Session</p>
          <h2>Manage sessions</h2>
        </div>
        <button className="primary small" onClick={() => setShowForm(!showForm)}>{showForm ? 'Cancel' : 'Create Session'}</button>
      </div>

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>Default Session
              <select value={sessionOptions.some(option => option.name === form.name) ? form.name : ''} onChange={e => applySessionOption(e.target.value)}>
                <option value="">Custom Session</option>
                {sessionOptions.map(option => <option key={option.name} value={option.name}>{option.name}</option>)}
              </select>
            </label>
            <label>Session Name <input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="2026-27" required /></label>
            <label>Start Date <input type="date" value={form.startDate} onChange={e => setForm({ ...form, startDate: e.target.value })} required /></label>
            <label>End Date <input type="date" value={form.endDate} onChange={e => setForm({ ...form, endDate: e.target.value })} required /></label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 12 }}>Save Session</button>
        </form>
      )}

      <div className="table-wrap">
        <table className="module-table">
          <thead>
            <tr><th>Name</th><th>Start Date</th><th>End Date</th><th>Status</th><th>Actions</th></tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={5}><SkeletonRows rows={3} /></td></tr>
            ) : sessions.length === 0 ? (
              <tr><td colSpan={5}>No sessions found.</td></tr>
            ) : (
              sessions.map(s => (
                <tr key={s.yearId}>
                  <td>{s.name}</td>
                  <td>{s.startDate}</td>
                  <td>{s.endDate}</td>
                  <td><span className={`status-pill ${s.isActive ? 'active' : 'inactive'}`}>{s.isActive ? 'Active' : 'Inactive'}</span></td>
                  <td>
                    {!s.isActive && <button className="secondary small" onClick={() => handleActivate(s.yearId)}>Activate</button>}
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function ClassManagementModule({ schoolId }: { schoolId: string }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [classOptions, setClassOptions] = useState<any[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ name: '', code: '', gradeLevel: '' });

  useEffect(() => {
    fetchClasses(schoolId).then(setClasses).finally(() => setLoading(false));
    fetchClassOptions().then(setClassOptions).catch(() => setClassOptions([]));
  }, [schoolId]);

  function applyClassOption(code: string) {
    const option = classOptions.find(item => item.code === code);
    if (!option) {
      setForm({ name: '', code: '', gradeLevel: '' });
      return;
    }
    setForm({ name: option.name, code: option.code, gradeLevel: option.gradeLevel });
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      await createClass({ ...form, schoolId });
      setShowForm(false);
      setForm({ name: '', code: '', gradeLevel: '' });
      fetchClasses(schoolId).then(setClasses);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to create class');
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Class Management</p>
          <h2>School classes</h2>
        </div>
        <button className="primary small" onClick={() => setShowForm(!showForm)}>{showForm ? 'Cancel' : 'Create Class'}</button>
      </div>

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>Class Preset
              <select value={classOptions.some(option => option.code === form.code) ? form.code : ''} onChange={e => applyClassOption(e.target.value)}>
                <option value="">Custom Class</option>
                {classOptions.map(option => <option key={option.code} value={option.code}>{option.name}</option>)}
              </select>
            </label>
            <label>Class Name <input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="Class 10" required /></label>
            <label>Class Code <input value={form.code} onChange={e => setForm({ ...form, code: e.target.value })} placeholder="G10" required /></label>
            <label>Grade Level <input value={form.gradeLevel} onChange={e => setForm({ ...form, gradeLevel: e.target.value })} placeholder="10" /></label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 12 }}>Save Class</button>
        </form>
      )}

      <div className="table-wrap">
        <table className="module-table">
          <thead>
            <tr><th>Name</th><th>Code</th><th>Sections</th></tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={3}><SkeletonRows rows={3} /></td></tr>
            ) : classes.length === 0 ? (
              <tr><td colSpan={3}>No classes found.</td></tr>
            ) : (
              classes.map(c => (
                <tr key={c.classId}>
                  <td>{c.name}</td>
                  <td>{c.code}</td>
                  <td>{c.sectionCount ?? 0} sections</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function SectionManagementModule({ schoolId }: { schoolId: string }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [sections, setSections] = useState<any[]>([]);
  const [selectedClassId, setSelectedClassId] = useState('');
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ name: 'A', capacity: 40 });

  useEffect(() => {
    fetchClasses(schoolId).then(setClasses);
  }, [schoolId]);

  useEffect(() => {
    if (selectedClassId) {
      fetchSections(selectedClassId).then(setSections);
    } else {
      setSections([]);
    }
  }, [selectedClassId]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      await createSection({ ...form, classId: selectedClassId, schoolId });
      setShowForm(false);
      setForm({ name: 'A', capacity: 40 });
      fetchSections(selectedClassId).then(setSections);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to create section');
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Section Management</p>
          <h2>Class sections</h2>
        </div>
        <div style={{ display: 'flex', gap: 12 }}>
          <select className="secondary" value={selectedClassId} onChange={e => setSelectedClassId(e.target.value)}>
            <option value="">Select Class</option>
            {classes.map(c => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
          {selectedClassId && (
            <button className="primary small" onClick={() => setShowForm(!showForm)}>{showForm ? 'Cancel' : 'Create Section'}</button>
          )}
        </div>
      </div>

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>Section Name <input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="Section A" required /></label>
            <label>Capacity <input type="number" value={form.capacity} onChange={e => setForm({ ...form, capacity: parseInt(e.target.value) })} required /></label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 12 }}>Save Section</button>
        </form>
      )}

      <div className="table-wrap">
        <table className="module-table">
          <thead>
            <tr><th>Section Name</th><th>Capacity</th></tr>
          </thead>
          <tbody>
            {!selectedClassId ? (
              <tr><td colSpan={2}>Please select a class.</td></tr>
            ) : sections.length === 0 ? (
              <tr><td colSpan={2}>No sections found for this class.</td></tr>
            ) : (
              sections.map(s => (
                <tr key={s.id}>
                  <td>{s.name}</td>
                  <td>{s.capacity ?? 0}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function SubjectManagementModule({ schoolId }: { schoolId: string }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [subjects, setSubjects] = useState<any[]>([]);
  const [subjectOptions, setSubjectOptions] = useState<any[]>([]);
  const [selectedClassId, setSelectedClassId] = useState('');
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ name: '', code: '', subjectType: 'CORE' });

  useEffect(() => {
    fetchClasses(schoolId).then(setClasses);
    fetchSubjectOptions().then(setSubjectOptions).catch(() => setSubjectOptions([]));
  }, [schoolId]);

  useEffect(() => {
    if (selectedClassId) {
      fetchSubjects(selectedClassId).then(setSubjects);
    } else {
      setSubjects([]);
    }
  }, [selectedClassId]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    try {
      await createSubject({ ...form, classId: selectedClassId, schoolId });
      setShowForm(false);
      setForm({ name: '', code: '', subjectType: 'CORE' });
      fetchSubjects(selectedClassId).then(setSubjects);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to create subject');
    }
  }

  function applySubjectOption(code: string) {
    const option = subjectOptions.find(item => item.code === code);
    if (!option) {
      setForm({ name: '', code: '', subjectType: 'CORE' });
      return;
    }
    setForm({ name: option.name, code: option.code, subjectType: option.subjectType || 'CORE' });
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Subject Management</p>
          <h2>Class subjects</h2>
        </div>
        <div style={{ display: 'flex', gap: 12 }}>
          <select className="secondary" value={selectedClassId} onChange={e => setSelectedClassId(e.target.value)}>
            <option value="">Select Class</option>
            {classes.map(c => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
          {selectedClassId && (
            <button className="primary small" onClick={() => setShowForm(!showForm)}>{showForm ? 'Cancel' : 'Create Subject'}</button>
          )}
        </div>
      </div>

      {showForm && (
        <form onSubmit={handleSubmit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label>Subject Preset
              <select value={subjectOptions.some(option => option.code === form.code) ? form.code : ''} onChange={e => applySubjectOption(e.target.value)}>
                <option value="">Custom Subject</option>
                {subjectOptions.map(option => <option key={option.code} value={option.code}>{option.name}</option>)}
              </select>
            </label>
            <label>Subject Name <input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="Mathematics" required /></label>
            <label>Subject Code <input value={form.code} onChange={e => setForm({ ...form, code: e.target.value })} placeholder="MATH10" required /></label>
            <label>Type 
              <select value={form.subjectType} onChange={e => setForm({ ...form, subjectType: e.target.value })}>
                <option value="CORE">CORE</option>
                <option value="ELECTIVE">ELECTIVE</option>
                <option value="PRACTICAL">PRACTICAL</option>
              </select>
            </label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 12 }}>Save Subject</button>
        </form>
      )}

      <div className="table-wrap">
        <table className="module-table">
          <thead>
            <tr><th>Name</th><th>Code</th><th>Type</th></tr>
          </thead>
          <tbody>
            {!selectedClassId ? (
              <tr><td colSpan={3}>Please select a class.</td></tr>
            ) : subjects.length === 0 ? (
              <tr><td colSpan={3}>No subjects found for this class.</td></tr>
            ) : (
              subjects.map(s => (
                <tr key={s.id}>
                  <td>{s.name}</td>
                  <td>{s.code}</td>
                  <td>{s.subjectType}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}
