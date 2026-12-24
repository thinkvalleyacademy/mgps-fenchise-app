import { useEffect, useMemo, useState } from 'react';
import { BellRing, Copy, Mail, MessageCircle, Send, Smartphone, UserPlus } from 'lucide-react';
import { createPasswordLink, emailEnabled, emailPasswordLink, familyCoverage, fetchUsers, passwordLinkUrl, type FamilyCoverage } from '../api';
import type { AuthProfile } from '../types';
import Dialog from './ui/Dialog';
import { Meter } from './ui/charts';
import { PRODUCT_NAME } from '../brand';

const DAY = 86400000;
const STAFF_ROLES = ['SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER', 'ACCOUNTANT', 'RECEPTIONIST', 'STAFF'];
const rolesOf = (u: AuthProfile) => (u.roles?.length ? u.roles : [u.role]);
const isParent = (u: AuthProfile) => rolesOf(u).includes('PARENT') && !rolesOf(u).some((r) => STAFF_ROLES.includes(r));
const fullName = (u: AuthProfile) => `${u.firstName} ${u.lastName ?? ''}`.trim();
const waNumber = (phone?: string | null) => { const d = (phone ?? '').replace(/\D/g, ''); return d.length === 10 ? `91${d}` : d; };
const portalUrl = () => window.location.origin;

type Group = { label: string; users: AuthProfile[] };

/** Who is on the app: staff and parent logins that have signed in, and families with no login at all (#66). */
export default function SignInCoverage({ schoolId, users, compact = false, onOpenUsers }: {
  schoolId: string; users: AuthProfile[]; compact?: boolean; onOpenUsers?: () => void;
}) {
  const [families, setFamilies] = useState<FamilyCoverage | null>(null);
  const [invite, setInvite] = useState<AuthProfile[] | null>(null);
  const [remind, setRemind] = useState<AuthProfile[] | null>(null);
  const [showChildren, setShowChildren] = useState(false);

  useEffect(() => { familyCoverage(schoolId).then(setFamilies).catch(() => setFamilies(null)); }, [schoolId]);

  const active = users.filter((u) => u.status === 'ACTIVE' && !rolesOf(u).includes('SUPER_ADMIN'));
  const groups: Group[] = [
    { label: 'Staff', users: active.filter((u) => !isParent(u)) },
    { label: 'Parents', users: active.filter(isParent) }
  ];
  const never = active.filter((u) => !u.lastLoginAt);
  const stale = active.filter((u) => u.lastLoginAt && Date.now() - new Date(u.lastLoginAt).getTime() > 30 * DAY);
  const signedIn = active.length - never.length;

  if (compact) {
    return (
      <section className="card coverage-card">
        <div className="coverage-head">
          <h3><Smartphone size={17} aria-hidden /> On the app</h3>
          {onOpenUsers && <button type="button" className="link-button" onClick={onOpenUsers}>Invite people</button>}
        </div>
        <div className="coverage-rows">
          {groups.map((g) => <CoverageRow key={g.label} label={g.label} users={g.users} />)}
          {families && families.children > 0 && (
            <div className="coverage-row">
              <span>Families</span>
              <Meter value={families.parentSignedIn} max={families.children} status={families.parentSignedIn === families.children ? 'good' : undefined} label="Families signed in" />
              <span className="nowrap"><strong>{families.parentSignedIn}</strong> of {families.children} children</span>
            </div>
          )}
        </div>
        {never.length > 0 && <p className="muted" style={{ margin: 0, fontSize: '0.84rem' }}>{never.length} {never.length === 1 ? 'person has' : 'people have'} never signed in.</p>}
      </section>
    );
  }

  return (
    <section className="card coverage-card">
      <div className="coverage-head">
        <div>
          <h3><Smartphone size={17} aria-hidden /> Who is on the app</h3>
          <p className="muted" style={{ margin: 0, fontSize: '0.86rem' }}>{signedIn} of {active.length} logins have signed in at least once.</p>
        </div>
        <div className="actions" style={{ margin: 0 }}>
          <button type="button" className="primary small" disabled={never.length === 0} onClick={() => setInvite(never)}
            title={never.length === 0 ? 'Everyone has signed in' : undefined}><UserPlus size={15} aria-hidden /> Invite {never.length || ''} not signed in</button>
          <button type="button" className="secondary small" disabled={stale.length === 0} onClick={() => setRemind(stale)}
            title={stale.length === 0 ? 'Nobody has been away for 30 days' : undefined}><BellRing size={15} aria-hidden /> Remind {stale.length || ''} away 30+ days</button>
        </div>
      </div>
      <div className="coverage-rows">
        {groups.map((g) => <CoverageRow key={g.label} label={g.label} users={g.users} />)}
        {families && families.children > 0 && (
          <div className="coverage-row">
            <span>Families</span>
            <Meter value={families.parentSignedIn} max={families.children} status={families.parentSignedIn === families.children ? 'good' : undefined} label="Families signed in" />
            <span className="nowrap"><strong>{families.parentSignedIn}</strong> of {families.children} children have a parent who signed in</span>
          </div>
        )}
      </div>
      {families && families.withoutParentLogin.length > 0 && (
        <details className="coverage-missing" open={showChildren} onToggle={(e) => setShowChildren((e.target as HTMLDetailsElement).open)}>
          <summary>{families.withoutParentLogin.length} {families.withoutParentLogin.length === 1 ? 'child has' : 'children have'} no parent login yet</summary>
          <p className="muted" style={{ margin: '6px 0' }}>Add the parent with <strong>Add user</strong> (role Parent), link the child, then send them an invite.</p>
          <ul>{families.withoutParentLogin.map((c) => <li key={c.studentId}>{c.studentName}{c.className ? <span className="muted"> · {c.className}</span> : null}</li>)}</ul>
        </details>
      )}
      {invite && <InviteDialog schoolId={schoolId} users={invite} onClose={() => setInvite(null)} />}
      {remind && <RemindDialog users={remind} onClose={() => setRemind(null)} />}
    </section>
  );
}

function CoverageRow({ label, users }: { label: string; users: AuthProfile[] }) {
  const done = users.filter((u) => u.lastLoginAt).length;
  return (
    <div className="coverage-row">
      <span>{label}</span>
      <Meter value={done} max={users.length || 1} status={users.length > 0 && done === users.length ? 'good' : undefined} label={`${label} signed in`} />
      <span className="nowrap"><strong>{done}</strong> of {users.length} signed in</span>
    </div>
  );
}

/** One-time set-password links for everyone picked, each ready to copy or send on WhatsApp. */
function InviteDialog({ schoolId, users, onClose }: { schoolId: string; users: AuthProfile[]; onClose: () => void }) {
  const [picked, setPicked] = useState<Set<string>>(() => new Set(users.map((u) => u.userId)));
  const [links, setLinks] = useState<Record<string, { url: string; expires: string } | { error: string } | { emailed: string }>>({});
  const [busy, setBusy] = useState(false);
  const [canEmail, setCanEmail] = useState(false);
  useEffect(() => { emailEnabled().then(setCanEmail); }, []);
  const made = Object.keys(links).length > 0;

  // Email each person their own link: nobody else ever sees it.
  async function emailAll() {
    setBusy(true);
    const out: typeof links = {};
    for (const u of users.filter((x) => picked.has(x.userId))) {
      try {
        const r = await emailPasswordLink(u.userId, schoolId, true);
        out[u.userId] = { emailed: r.sentTo };
      } catch (e: any) {
        out[u.userId] = { error: e.message || 'Could not send' };
      }
      setLinks({ ...out });
    }
    setBusy(false);
  }

  async function create() {
    setBusy(true);
    const out: typeof links = {};
    for (const u of users.filter((x) => picked.has(x.userId))) {
      try {
        const link = await createPasswordLink(u.userId, schoolId);
        out[u.userId] = { url: passwordLinkUrl(link.token), expires: new Date(link.expiresAt).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) };
      } catch (e: any) {
        out[u.userId] = { error: e.message || 'Could not create a link' };
      }
      setLinks({ ...out });
    }
    setBusy(false);
  }

  const message = (u: AuthProfile, url: string, expires: string) =>
    `Hello ${u.firstName}, please open this link to set your password for the ${PRODUCT_NAME}: ${url}\nSign in with ${u.email}. The link works once and expires on ${expires}.`;

  return (
    <Dialog title="Invite people who haven’t signed in" subtitle={`${users.length} ${users.length === 1 ? 'login' : 'logins'} never used`} size="lg" onClose={onClose}
      footer={made ? <button type="button" className="primary" onClick={onClose}>Done</button> : <>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        {canEmail && <button type="button" className="primary" disabled={busy || picked.size === 0} onClick={emailAll}><Mail size={15} aria-hidden /> {busy ? 'Sending…' : `Email ${picked.size} invite${picked.size === 1 ? '' : 's'}`}</button>}
        <button type="button" className={canEmail ? 'secondary' : 'primary'} disabled={busy || picked.size === 0} onClick={create}><Send size={15} aria-hidden /> {busy && !canEmail ? 'Creating links…' : `Create ${picked.size} link${picked.size === 1 ? '' : 's'} to share`}</button>
      </>}>
      <p style={{ marginTop: 0 }}>Each person gets a one-time link to choose their own password. Send each link only to that person, never in a group.</p>
      <ul className="invite-list">
        {users.map((u) => {
          const l = links[u.userId];
          return (
            <li key={u.userId}>
              {!made ? (
                <label className="check"><input type="checkbox" checked={picked.has(u.userId)}
                  onChange={(e) => setPicked((s) => { const n = new Set(s); e.target.checked ? n.add(u.userId) : n.delete(u.userId); return n; })} />
                  <span><strong>{fullName(u)}</strong> <span className="muted">· {roleWord(u)}</span></span></label>
              ) : <span><strong>{fullName(u)}</strong> <span className="muted">· {roleWord(u)}</span></span>}
              {l && ('error' in l ? <span className="error">{l.error}</span> : 'emailed' in l ? <span className="muted"><Mail size={14} aria-hidden /> Emailed to {l.emailed}</span> : (
                <span className="invite-actions">
                  <button type="button" className="secondary small" onClick={() => navigator.clipboard?.writeText(message(u, l.url, l.expires))}><Copy size={14} aria-hidden /> Copy message</button>
                  {waNumber(u.phone) && <a className="button secondary small" target="_blank" rel="noopener noreferrer"
                    href={`https://wa.me/${waNumber(u.phone)}?text=${encodeURIComponent(message(u, l.url, l.expires))}`}><MessageCircle size={14} aria-hidden /> WhatsApp</a>}
                </span>
              ))}
            </li>
          );
        })}
      </ul>
    </Dialog>
  );
}

/** A nudge for people who signed in before but not for a month: no new password, just the address. */
function RemindDialog({ users, onClose }: { users: AuthProfile[]; onClose: () => void }) {
  const message = (u: AuthProfile) =>
    `Hello ${u.firstName}, a reminder from school: updates, attendance and notices are on the school app at ${portalUrl()}. Sign in with ${u.email}. If you have forgotten your password, use “Forgot password?” on the sign-in page or ask the school office for a new link.`;
  const sorted = useMemo(() => [...users].sort((a, b) => (a.lastLoginAt ?? '').localeCompare(b.lastLoginAt ?? '')), [users]);
  return (
    <Dialog title="Remind people who have been away" subtitle="Signed in before, but not in the last 30 days" size="lg" onClose={onClose}
      footer={<button type="button" className="primary" onClick={onClose}>Done</button>}>
      <ul className="invite-list">
        {sorted.map((u) => (
          <li key={u.userId}>
            <span><strong>{fullName(u)}</strong> <span className="muted">· {roleWord(u)} · last signed in {new Date(u.lastLoginAt!).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })}</span></span>
            <span className="invite-actions">
              <button type="button" className="secondary small" onClick={() => navigator.clipboard?.writeText(message(u))}><Copy size={14} aria-hidden /> Copy message</button>
              {waNumber(u.phone) && <a className="button secondary small" target="_blank" rel="noopener noreferrer"
                href={`https://wa.me/${waNumber(u.phone)}?text=${encodeURIComponent(message(u))}`}><MessageCircle size={14} aria-hidden /> WhatsApp</a>}
            </span>
          </li>
        ))}
      </ul>
    </Dialog>
  );
}

function roleWord(u: AuthProfile) {
  const r = rolesOf(u)[0] ?? '';
  return r.charAt(0) + r.slice(1).toLowerCase().replace(/_/g, ' ');
}

/** The dashboard's compact card: loads the school's logins itself. */
export function DashboardCoverage({ schoolId, onOpenUsers }: { schoolId: string; onOpenUsers?: () => void }) {
  const [users, setUsers] = useState<AuthProfile[] | null>(null);
  useEffect(() => { fetchUsers(schoolId).then(setUsers).catch(() => setUsers(null)); }, [schoolId]);
  if (!users) return null;
  return <SignInCoverage schoolId={schoolId} users={users} compact onOpenUsers={onOpenUsers} />;
}
