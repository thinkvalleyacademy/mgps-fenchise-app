import { useEffect, useState } from 'react';
import { Bell, HelpCircle, KeyRound, Languages, Phone, Plug, ShieldCheck, UserRound, Users } from 'lucide-react';
import {
  fetchAccount, fetchMyChildContacts, requestContactChange, saveAccountPreferences, saveAccountProfile,
  hoSettingsApi, connectApi, type ConnectedApp, type Account, type AccountPreferences, type ChildContacts, type ParentContactView, type HoSettings
} from '../api';
import { ROLE_HELP } from '../roles';
import { ErrorState, SkeletonRows } from './ui/States';

const RELATIONS = ['Mother', 'Father', 'Grandparent', 'Uncle', 'Aunt', 'Sibling', 'Guardian', 'Neighbour', 'Driver', 'Other'];

const ROLE_NAMES: Record<string, string> = {
  SUPER_ADMIN: 'Super admin', HO_READONLY: 'Head office (read only)', HO_FINANCE: 'Head office finance', HO_REGIONAL: 'Regional manager',
  SCHOOL_ADMIN: 'School admin', PRINCIPAL: 'Principal', TEACHER: 'Teacher', ACCOUNTANT: 'Accountant', STAFF: 'Staff', PARENT: 'Parent', STUDENT: 'Student'
};

/** Short how-tos per role, for the Help section. */
export const HOW_TO: Record<string, string[]> = {
  PARENT: [
    'My Child shows attendance, fees and progress reports for each of your children.',
    'Communication has the school’s notices and your inbox; the bell shows anything unread.',
    'Keep emergency contacts and the pickup list below up to date. The school checks each change before it applies.',
  ],
  TEACHER: [
    'Attendance → Register: mark your class each morning; holidays are blocked automatically.',
    'Examination → Marks: enter marks and progress remarks for your classes.',
    'Curriculum → Today: tick off each lesson period as you teach it.',
  ],
  SCHOOL_ADMIN: [
    'Setup Guide shows what is still missing for the session; everything else depends on it.',
    'Student Management: admissions, imports, bulk moves, and parents’ contact change requests.',
    'Fees → Collect: take a payment; Dues lists who still owes and for what.',
  ],
  ACCOUNTANT: ['Fees → Collect takes a payment and prints the receipt; Dues lists what is outstanding.', 'Reports → Fees exports collection by class and month.'],
  SUPER_ADMIN: ['School Management lists every branch; open one to see its users, plan and activity.', 'Reports compares branches on fees and attendance.', 'User Management → Head office adds read-only, finance and regional logins.'],
};
HOW_TO.PRINCIPAL = HOW_TO.SCHOOL_ADMIN;
HOW_TO.HO_READONLY = HOW_TO.HO_FINANCE = HOW_TO.HO_REGIONAL = ['School Management and Reports show the branches you look after.', 'You can look at everything here but not change it; ask the super admin for changes.'];

function when(iso?: string | null) {
  return iso ? new Date(iso).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' }) : '—';
}

/**
 * "My account" for every role: your details, sign-in security, alerts and language, help,
 * and for parents the emergency contacts and pickup list for each child.
 */
export default function AccountPage({ onChangePassword, onTwoFactor }: { onChangePassword: () => void; onTwoFactor: () => void }) {
  const [account, setAccount] = useState<Account | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setError(null);
    fetchAccount().then(setAccount).catch((e) => setError(e instanceof Error ? e.message : 'Could not load your account'));
  }, [attempt]);
  // Branch staff can reach head office (#45); parents go to their school.
  const [ho, setHo] = useState<HoSettings | null>(null);
  useEffect(() => { hoSettingsApi.publicView().then(setHo).catch(() => setHo(null)); }, []);

  if (error) return <section className="module-panel"><ErrorState message={error} onRetry={() => setAttempt((a) => a + 1)} /></section>;
  if (!account) return <section className="module-panel"><SkeletonRows rows={5} /></section>;

  const isParent = account.roles.includes('PARENT');
  const mainRole = account.roles.find((r) => HOW_TO[r]) ?? account.roles[0];

  return (
    <div className="account-grid">
      <ProfileCard account={account} onSaved={setAccount} />
      <section className="module-panel">
        <h3 className="acct-h"><ShieldCheck size={18} aria-hidden /> Sign-in and security</h3>
        <div className="acct-rows">
          <div className="acct-row">
            <div><strong>Password</strong><p className="hint">Change it if someone else may know it.</p></div>
            <button type="button" className="secondary small" onClick={onChangePassword}><KeyRound size={15} aria-hidden /> Change password</button>
          </div>
          <div className="acct-row">
            <div><strong>Two-step sign-in</strong><p className="hint">A code from your phone as well as your password.</p></div>
            <button type="button" className="secondary small" onClick={onTwoFactor}><ShieldCheck size={15} aria-hidden /> Set up or change</button>
          </div>
          <div className="acct-row">
            <div><strong>Last sign-in</strong><p className="hint">{when(account.lastLoginAt)}</p></div>
          </div>
        </div>
      </section>
      <PreferencesCard account={account} isParent={isParent} onSaved={(preferences) => setAccount({ ...account, preferences })} />
      {isParent && <ParentContacts />}
      {!isParent && <ConnectedApps />}
      <section className="module-panel">
        <h3 className="acct-h"><HelpCircle size={18} aria-hidden /> Help</h3>
        {account.roles.map((r) => ROLE_HELP[r] && (
          <div key={r} className="acct-help">
            <strong>{ROLE_NAMES[r] ?? r}</strong>
            <p>{ROLE_HELP[r].can}</p>
            {ROLE_HELP[r].cannot && <p className="hint">{ROLE_HELP[r].cannot}</p>}
          </div>
        ))}
        {HOW_TO[mainRole] && <ul className="acct-howto">{HOW_TO[mainRole].map((t) => <li key={t}>{t}</li>)}</ul>}
        <p className="hint hide-narrow">Tip: press <kbd>Ctrl</kbd> <kbd>K</kbd> (<kbd>⌘</kbd> <kbd>K</kbd> on a Mac) to search for any screen{isParent ? '' : ', child or staff member'}.</p>
        {account.school ? (
          <>
          <div className="acct-contact">
            <Phone size={16} aria-hidden />
            <div>
              <strong>Need help? Contact {account.school.name}</strong>
              <p className="hint">
                {[account.school.phone, account.school.email].filter(Boolean).join(' · ') || 'Ask at the school office.'}
                {account.school.address ? <><br />{account.school.address}</> : null}
              </p>
            </div>
          </div>
          {!isParent && ho && (ho.supportPhone || ho.supportEmail) && (
            <div className="acct-contact">
              <Phone size={16} aria-hidden />
              <div>
                <strong>Head office{ho.organisationName ? ` · ${ho.organisationName}` : ''}</strong>
                <p className="hint">{[ho.supportPhone, ho.supportEmail].filter(Boolean).join(' · ')}</p>
              </div>
            </div>
          )}
          </>
        ) : (
          <p className="hint">For anything you can’t do here, ask your super admin.</p>
        )}
      </section>
    </div>
  );
}

function ProfileCard({ account, onSaved }: { account: Account; onSaved: (a: Account) => void }) {
  const [form, setForm] = useState({ firstName: account.firstName ?? '', lastName: account.lastName ?? '', phone: account.phone ?? '' });
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const dirty = form.firstName !== (account.firstName ?? '') || form.lastName !== (account.lastName ?? '') || form.phone !== (account.phone ?? '');

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setMessage(null);
    try {
      const fresh = await saveAccountProfile(form);
      onSaved(fresh);
      setForm({ firstName: fresh.firstName ?? '', lastName: fresh.lastName ?? '', phone: fresh.phone ?? '' });
      setMessage({ ok: true, text: 'Your details are saved.' });
    } catch (err) {
      setMessage({ ok: false, text: err instanceof Error ? err.message : 'Could not save' });
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="module-panel">
      <h3 className="acct-h"><UserRound size={18} aria-hidden /> Your details</h3>
      <form onSubmit={save} className="acct-form">
        <div className="form-grid">
          <label>First name<input value={form.firstName} onChange={(e) => setForm({ ...form, firstName: e.target.value })} required maxLength={100} autoComplete="given-name" /></label>
          <label>Last name<input value={form.lastName} onChange={(e) => setForm({ ...form, lastName: e.target.value })} maxLength={100} autoComplete="family-name" /></label>
          <label>Mobile<input value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} inputMode="tel" placeholder="10-digit number" autoComplete="tel" /></label>
          <label>Email (sign-in)<input value={account.email} disabled /></label>
        </div>
        <p className="hint" style={{ margin: 0 }}>
          {account.roles.map((r) => ROLE_NAMES[r] ?? r).join(' · ')}
          {account.school ? ` at ${account.school.name}` : ' · Head office'}
          {account.memberSince ? ` · since ${new Date(account.memberSince).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })}` : ''}.
          {' '}To change your email, ask {account.school ? 'the school office' : 'the super admin'}.
        </p>
        {message && <p className={message.ok ? 'acct-ok' : 'error'} role="status" style={{ margin: 0 }}>{message.text}</p>}
        <div><button type="submit" className="primary small" disabled={!dirty || saving}>{saving ? 'Saving…' : 'Save details'}</button></div>
      </form>
    </section>
  );
}

function Toggle({ label, help, checked, onChange }: { label: string; help: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="acct-row acct-toggle">
      <div><strong>{label}</strong><p className="hint">{help}</p></div>
      <input type="checkbox" role="switch" checked={checked} onChange={(e) => onChange(e.target.checked)} aria-label={label} />
    </label>
  );
}

function PreferencesCard({ account, isParent, onSaved }: { account: Account; isParent: boolean; onSaved: (p: AccountPreferences) => void }) {
  const [saving, setSaving] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const p = account.preferences;

  async function set(change: Partial<AccountPreferences>, key: string) {
    setSaving(key);
    setError(null);
    try {
      onSaved(await saveAccountPreferences(change));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save');
    } finally {
      setSaving(null);
    }
  }

  return (
    <section className="module-panel">
      <h3 className="acct-h"><Bell size={18} aria-hidden /> Alerts and language</h3>
      <div className="acct-rows" aria-busy={!!saving}>
        {isParent && <>
          <Toggle label="Absence alerts" help="When your child is marked absent." checked={p.attendanceAlerts} onChange={(v) => set({ attendanceAlerts: v }, 'att')} />
          <Toggle label="Fee reminders" help="Before a fee is due and when it is overdue." checked={p.feeReminders} onChange={(v) => set({ feeReminders: v }, 'fee')} />
        </>}
        <Toggle label="Messages" help={isParent ? 'Replies from teachers and the office.' : 'Messages and queries sent to you.'}
          checked={p.messageAlerts} onChange={(v) => set({ messageAlerts: v }, 'msg')} />
        <p className="hint" style={{ margin: '4px 0 0' }}>Notices from the school always reach your inbox.</p>
        <label className="acct-row">
          <div><strong><Languages size={15} aria-hidden style={{ verticalAlign: '-2px' }} /> Language</strong>
            <p className="hint">For messages and notices from the school, when they have written them in this language.</p></div>
          <select value={p.language} onChange={(e) => set({ language: e.target.value as 'en' | 'hi' }, 'lang')} aria-label="Language">
            <option value="en">English</option>
            <option value="hi">हिंदी (Hindi)</option>
          </select>
        </label>
      </div>
      {saving && <p className="hint" role="status">Saving…</p>}
      {error && <p className="error">{error}</p>}
    </section>
  );
}

const EMPTY: Required<{ [K in keyof ChildContacts]: string }> = {
  emergencyName: '', emergencyPhone: '', emergencyRelation: '', guardian2Name: '', guardian2Phone: '', guardian2Relation: '', pickupPeople: ''
};
const asForm = (c?: ChildContacts | null) => Object.fromEntries(Object.keys(EMPTY).map((k) => [k, (c as any)?.[k] ?? ''])) as typeof EMPTY;

function ParentContacts() {
  const [children, setChildren] = useState<ParentContactView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);

  function load() {
    setError(null);
    fetchMyChildContacts().then(setChildren).catch((e) => setError(e instanceof Error ? e.message : 'Could not load contacts'));
  }
  useEffect(load, []);

  return (
    <section className="module-panel">
      <h3 className="acct-h"><Users size={18} aria-hidden /> Emergency contacts and pickup</h3>
      <p className="hint" style={{ marginTop: 0 }}>The school calls these people if they can’t reach you, and lets only the people listed collect your child. Changes apply once the school checks them.</p>
      {error ? <ErrorState message={error} onRetry={load} /> : !children ? <SkeletonRows rows={2} /> : children.length === 0 ? (
        <p className="hint">No child is linked to your login yet. Ask the school office to link your child.</p>
      ) : children.map((c) => (
        <div key={c.studentId} className="acct-child">
          <div className="acct-row">
            <strong>{c.studentName}</strong>
            {editing !== c.studentId && <button type="button" className="secondary small" onClick={() => setEditing(c.studentId)}>Request a change</button>}
          </div>
          {c.latest?.status === 'PENDING' && <p className="notice" style={{ margin: '6px 0' }}>Waiting for the school to check your change sent on {when(c.latest.createdAt)}. Sending another replaces it.</p>}
          {c.latest?.status === 'REJECTED' && <p className="error" style={{ margin: '6px 0' }}>The school did not make your last change: {c.latest.decisionNote}</p>}
          {c.latest?.status === 'APPROVED' && c.latest.decidedAt && <p className="hint" style={{ margin: '6px 0' }}>Last updated by the school on {when(c.latest.decidedAt)}.</p>}
          {editing === c.studentId
            ? <ContactForm child={c} onDone={() => { setEditing(null); load(); }} onCancel={() => setEditing(null)} />
            : <ContactSummary c={c.onFile} />}
        </div>
      ))}
    </section>
  );
}

function ContactSummary({ c }: { c: ChildContacts }) {
  const line = (name?: string | null, phone?: string | null, rel?: string | null) =>
    name ? `${name}${rel ? ` (${rel})` : ''}${phone ? ` · ${phone}` : ''}` : 'Not given';
  return (
    <dl className="acct-dl">
      <dt>Emergency contact</dt><dd>{line(c.emergencyName, c.emergencyPhone, c.emergencyRelation)}</dd>
      <dt>Second guardian</dt><dd>{line(c.guardian2Name, c.guardian2Phone, c.guardian2Relation)}</dd>
      <dt>May collect</dt><dd>{c.pickupPeople ? c.pickupPeople.split('\n').map((p) => <div key={p}>{p}</div>) : 'Only parents'}</dd>
    </dl>
  );
}

function ContactForm({ child, onDone, onCancel }: { child: ParentContactView; onDone: () => void; onCancel: () => void }) {
  const [form, setForm] = useState(asForm(child.latest?.status === 'PENDING' ? child.latest.proposed : child.onFile));
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const field = (k: keyof typeof EMPTY) => ({ value: form[k], onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setForm({ ...form, [k]: e.target.value }) });

  async function send(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await requestContactChange(child.studentId, form, note);
      onDone();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not send');
    } finally {
      setBusy(false);
    }
  }

  const relation = (k: 'emergencyRelation' | 'guardian2Relation') => (
    <select {...field(k)}><option value="">Relation…</option>{RELATIONS.map((r) => <option key={r}>{r}</option>)}</select>
  );

  return (
    <form onSubmit={send} className="acct-form">
      <fieldset className="acct-fieldset"><legend>Emergency contact (required)</legend>
        <div className="form-grid three">
          <label>Name<input {...field('emergencyName')} required maxLength={100} /></label>
          <label>Phone<input {...field('emergencyPhone')} required inputMode="tel" /></label>
          <label>Relation{relation('emergencyRelation')}</label>
        </div>
      </fieldset>
      <fieldset className="acct-fieldset"><legend>Second guardian (optional)</legend>
        <div className="form-grid three">
          <label>Name<input {...field('guardian2Name')} maxLength={100} /></label>
          <label>Phone<input {...field('guardian2Phone')} inputMode="tel" /></label>
          <label>Relation{relation('guardian2Relation')}</label>
        </div>
      </fieldset>
      <label className="field">People who may collect your child
        <span className="help">One per line, up to 6: name, relation and phone. Parents can always collect.</span>
        <textarea {...field('pickupPeople')} rows={3} placeholder={'Sita Devi (Grandmother) 98765 00000\nMohan (Van driver) 99887 66554'} />
      </label>
      <label className="field">Note for the school (optional)<input value={note} onChange={(e) => setNote(e.target.value)} maxLength={500} placeholder="e.g. Grandmother will collect on Fridays" /></label>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      <div className="actions" style={{ margin: 0 }}>
        <button type="button" className="secondary small" onClick={onCancel} disabled={busy}>Cancel</button>
        <button type="submit" className="primary small" disabled={busy}>{busy ? 'Sending…' : 'Send to school'}</button>
      </div>
    </form>
  );
}

/** Outside AI apps this person allowed to read through MCP (step 8), with a way to cut each one off. */
function ConnectedApps() {
  const [apps, setApps] = useState<ConnectedApp[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { connectApi.connections().then(setApps).catch(() => setApps([])); }, []);
  async function disconnect(id: string) {
    setError(null);
    try {
      await connectApi.disconnect(id);
      setApps((list) => (list ?? []).filter((a) => a.id !== id));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not disconnect it');
    }
  }
  if (!apps || apps.length === 0) return null;
  return (
    <section className="module-panel">
      <h3 className="acct-h"><Plug size={18} aria-hidden /> Connected AI apps</h3>
      <p className="muted" style={{ marginTop: 0 }}>These apps can read your school's figures (never children's names). Disconnect one and it stops at once.</p>
      {error && <p className="note error" role="alert">{error}</p>}
      <ul className="connected-apps">
        {apps.map((a) => (
          <li key={a.id}>
            <div>
              <strong>{a.app}</strong>
              <span className="muted"> · {a.returnsTo} · connected {when(a.connectedAt)}{a.lastUsedAt ? ` · last used ${when(a.lastUsedAt)}` : ''}</span>
            </div>
            <button type="button" className="secondary small" onClick={() => disconnect(a.id)}>Disconnect</button>
          </li>
        ))}
      </ul>
    </section>
  );
}
