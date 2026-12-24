import type { LucideIcon } from 'lucide-react';
import { BRAND_MARK } from '../brand';
import {
  LayoutDashboard, Building2, Users, CreditCard, Inbox, ScrollText, BarChart3, CalendarRange, Layers, Rows3,
  BookOpen, Flag, GraduationCap, BriefcaseBusiness, Wallet, Clock, NotebookPen, CalendarCheck, ClipboardList,
  Megaphone, Baby, LogOut, X, KeyRound, CalendarDays, ShieldCheck, Settings2,
  ListChecks, Sun, Send
} from 'lucide-react';

export const MODULE_ICONS: Record<string, LucideIcon> = {
  Dashboard: LayoutDashboard,
  'My Child': Baby,
  Reports: BarChart3,
  'School Management': Building2,
  Enquiries: Inbox,
  'Subscription Management': CreditCard,
  'Audit Logs': ScrollText,
  Settings: Settings2,
  'Branch Communication': Send,
  'Student Management': GraduationCap,
  'Staff Management': BriefcaseBusiness,
  'User Management': Users,
  Attendance: CalendarCheck,
  'Daily Diary': Sun,
  Fees: Wallet,
  'Setup Guide': ListChecks,
  'Academic Session': CalendarRange,
  'School Calendar': CalendarDays,
  'Class Management': Layers,
  'Section Management': Rows3,
  'Subject Management': BookOpen,
  'Houses & Departments': Flag,
  Timetable: Clock,
  Curriculum: NotebookPen,
  Examination: ClipboardList,
  Communication: Megaphone
};

/** Sidebar groups, in display order. A module appears only if the user's roles allow it. */
const NAV_GROUPS: { label: string; modules: string[] }[] = [
  { label: 'Overview', modules: ['Dashboard', 'My Child', 'Reports'] },
  { label: 'Franchise', modules: ['School Management', 'Branch Communication', 'Enquiries', 'Subscription Management', 'Audit Logs', 'Settings'] },
  { label: 'Daily work', modules: ['Attendance', 'Daily Diary', 'Fees', 'Examination', 'Communication'] },
  { label: 'People', modules: ['Enquiries', 'Student Management', 'Staff Management', 'User Management'] },
  { label: 'Teaching', modules: ['Curriculum', 'Timetable', 'School Calendar'] },
  { label: 'School setup', modules: ['Setup Guide', 'Academic Session', 'Class Management', 'Section Management', 'Subject Management', 'Houses & Departments'] }
];

/** Short, friendly page subtitles shown under the page title. */
export const MODULE_SUBTITLES: Record<string, string> = {
  'My Account': 'Your details, password, alerts and help.',
  Reports: 'Fees, attendance and franchise reports, ready to download.',
  'School Management': 'All franchise branches and their details.',
  Enquiries: 'Every family who asked about admission. Call back, follow up, and admit from here.',
  'Subscription Management': 'Plans, invoices and payments for each branch.',
  'Audit Logs': 'Who changed what, and when.',
  Settings: 'Franchise-wide details and the defaults branches inherit.',
  'Branch Communication': 'Circulars to branches, and their requests for help.',
  'Student Management': 'Admissions, student profiles and class placement.',
  'Staff Management': 'Staff profiles, attendance and leave.',
  'User Management': 'Logins and roles for staff and parents.',
  Attendance: 'Mark and review daily class attendance.',
  'Daily Diary': 'Each child\'s day for parents: mood, meals, nap, health, photos, homework and pickup.',
  Fees: 'Fee plans, collection, receipts and dues.',
  'Setup Guide': 'Set up the school step by step. Everything else uses this.',
  'Academic Session': 'Academic years and the active session.',
  'School Calendar': 'Weekly days off, holidays, breaks and terms. Attendance and lesson plans follow it.',
  'Class Management': 'Classes offered in this school.',
  'Section Management': 'Sections within each class.',
  'Subject Management': 'Subjects taught in each class.',
  'Houses & Departments': 'Student houses and staff departments.',
  Timetable: 'Build class weeks, catch teacher clashes and arrange cover for leave.',
  Curriculum: 'Week-by-week lesson plans for every class.',
  Examination: 'Assessments, marks and report cards.',
  Communication: 'Notices for parents, teachers and staff.',
  'My Child': 'Attendance, fees and progress for your child.'
};

export function initials(first?: string, last?: string) {
  return `${(first ?? '').trim()[0] ?? ''}${(last ?? '').trim()[0] ?? ''}`.toUpperCase() || 'U';
}

export function Sidebar({ modules, badges, selected, onSelect, brand, user, onLogout, onChangePassword, onTwoFactor, onClose }: {
  modules: string[];
  /** Unread or waiting items per module, shown as a count beside its name. */
  badges?: Record<string, number>;
  selected: string;
  onSelect: (m: string) => void;
  brand: { name: string; sub: string; logo?: string };
  user: { name: string; roleLabel: string; initials: string };
  onLogout: () => void;
  onChangePassword?: () => void;
  onTwoFactor?: () => void;
  onClose: () => void;
}) {
  const allowed = new Set(modules);
  // Branch staff have Enquiries but no franchise screens: it sits with People for them, with Franchise for head office.
  const seen = new Set<string>();
  // Parents get one plain list in the order they use it, without the staff group headings (#87).
  const familyOnly = allowed.has('My Child') && !allowed.has('Student Management') && !allowed.has('Attendance');
  const groups = familyOnly
    ? [{ label: 'For your family', modules: ['My Child', 'Communication', 'Daily Diary', 'Curriculum', 'Timetable', 'School Calendar'] }]
    : NAV_GROUPS;
  const grouped = groups
    .filter((g) => g.label !== 'Franchise' || allowed.has('School Management'))
    .map((g) => ({ ...g, modules: g.modules.filter((m) => allowed.has(m) && !seen.has(m) && (seen.add(m), true)) }))
    .filter((g) => g.modules.length > 0);
  const placed = new Set(grouped.flatMap((g) => g.modules));
  // My Account is reached from your name at the foot of the menu, not listed with the screens.
  const rest = modules.filter((m) => !placed.has(m) && m !== 'My Account');
  if (rest.length) grouped.push({ label: 'More', modules: rest });

  return (
    <aside className="sidebar" aria-label="Main navigation">
      <div className="sidebar-brand">
        {brand.logo ? <img src={brand.logo} alt="" className="school-logo" /> : <span className="brand-mark" aria-hidden>{BRAND_MARK}</span>}
        <div style={{ minWidth: 0, flex: 1 }}>
          <strong>{brand.name}</strong>
          <span>{brand.sub}</span>
        </div>
        <button type="button" className="icon-button menu-toggle" onClick={onClose} aria-label="Close menu"><X size={18} /></button>
      </div>
      <nav className="sidebar-nav">
        {grouped.map((g, gi) => (
          <div className="nav-group" key={g.label} style={gi === 0 ? { marginTop: 0 } : undefined}>
            {grouped.length > 1 && <p className="nav-group-label">{g.label}</p>}
            <div className="nav-list">
              {g.modules.map((m) => {
                const Icon = MODULE_ICONS[m] ?? LayoutDashboard;
                return (
                  <button key={m} type="button" className={`nav-item ${m === selected ? 'active' : ''}`}
                    aria-current={m === selected ? 'page' : undefined} onClick={() => onSelect(m)}>
                    <Icon size={18} aria-hidden />
                    <span>{m}</span>
                    {!!badges?.[m] && <span className="count-badge" aria-label={`${badges[m]} unread`}>{badges[m] > 99 ? '99+' : badges[m]}</span>}
                  </button>
                );
              })}
            </div>
          </div>
        ))}
      </nav>
      <div className="sidebar-user">
        <button type="button" className={`sidebar-me ${selected === 'My Account' ? 'active' : ''}`} onClick={() => onSelect('My Account')}
          aria-current={selected === 'My Account' ? 'page' : undefined} title="My account: details, password, alerts and help">
          <span className="avatar" aria-hidden>{user.initials}</span>
          <span className="who"><strong>{user.name}</strong><span>{user.roleLabel}</span></span>
        </button>
        {onChangePassword && <button type="button" className="icon-button hide-narrow" onClick={onChangePassword} aria-label="Change password" title="Change password"><KeyRound size={17} /></button>}
        {onTwoFactor && <button type="button" className="icon-button hide-narrow" onClick={onTwoFactor} aria-label="Two-step sign-in" title="Two-step sign-in"><ShieldCheck size={17} /></button>}
        <button type="button" className="icon-button" onClick={onLogout} aria-label="Log out" title="Log out"><LogOut size={17} /></button>
      </div>
    </aside>
  );
}
