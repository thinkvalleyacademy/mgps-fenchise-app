import { useEffect, useState } from 'react';
import type { AuthProfile, SchoolSummary } from '../types';
import { branchAccessApi, deleteUser, fetchRegionalBranches, fetchUsers, registerUser, saveRegionalBranches, updateUserStatus } from '../api';
import { ROLE_HELP } from '../roles';
import { PasswordLinkDialog } from './PasswordDialogs';
import ConfirmDeleteDialog from './ui/ConfirmDeleteDialog';
import { ResetTwoFactorDialog } from './TwoFactorDialog';
import Dialog from './ui/Dialog';
import { ErrorState, SkeletonRows } from './ui/States';

const HO_ROLES = ['HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL'];
const LABEL: Record<string, string> = {
  SUPER_ADMIN: 'Super admin', HO_READONLY: 'Head office (read only)', HO_FINANCE: 'Head office finance', HO_REGIONAL: 'Regional manager'
};

/** Head-office logins: the super admin adds read-only, finance and regional-manager logins. */
export default function HeadOfficeUsers({ schools, currentUserId }: { schools: SchoolSummary[]; currentUserId?: string }) {
  const [users, setUsers] = useState<AuthProfile[] | null>(null);
  const [owners, setOwners] = useState<AuthProfile[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [adding, setAdding] = useState(false);
  const [branchesFor, setBranchesFor] = useState<AuthProfile | null>(null);
  const [linkFor, setLinkFor] = useState<{ user: AuthProfile; isNew: boolean } | null>(null);
  const [deleting, setDeleting] = useState<AuthProfile | null>(null);
  const [branchCounts, setBranchCounts] = useState<Record<string, number>>({});
  const [resetFor, setResetFor] = useState<AuthProfile | null>(null);

  useEffect(() => {
    setError(null);
    fetchUsers()
      .then((all) => {
        const mine = all.filter((u) => !u.schoolId && (u.role === 'SUPER_ADMIN' || HO_ROLES.includes(u.role)));
        setOwners(all.filter((u) => u.schoolId && (u.role === 'SCHOOL_ADMIN' || u.role === 'PRINCIPAL')));
        setUsers(mine);
        mine.filter((u) => u.role === 'HO_REGIONAL').forEach((u) =>
          fetchRegionalBranches(u.userId).then((ids) => setBranchCounts((c) => ({ ...c, [u.userId]: ids.length }))).catch(() => undefined));
      })
      .catch((e) => setError(e.message || 'Could not load head-office logins.'));
  }, [attempt]);
  const reload = () => setAttempt((n) => n + 1);

  return (
    <div className="ho-users">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12, gap: 12, flexWrap: 'wrap' }}>
        <div>
          <h3 style={{ margin: 0 }}>Head-office logins</h3>
          <p className="hint" style={{ margin: 0 }}>Read-only, finance and regional-manager logins. They can look, but only the super admin changes anything.</p>
        </div>
        <button type="button" className="primary small" onClick={() => setAdding(true)}>Add head-office login</button>
      </div>
      {error ? <ErrorState message={error} onRetry={reload} /> : !users ? <SkeletonRows rows={3} /> : (
        <div className="table-wrap">
          <table className="module-table">
            <thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Branches</th><th>Status</th><th /></tr></thead>
            <tbody>
              {users.map((u) => (
                <tr key={u.userId}>
                  <td>{u.firstName} {u.lastName}</td>
                  <td>{u.email}</td>
                  <td>{LABEL[u.role] ?? u.role}</td>
                  <td>{u.role === 'HO_REGIONAL' ? `${branchCounts[u.userId] ?? '…'} assigned` : 'All'}</td>
                  <td><span className={`status-pill ${String(u.status).toLowerCase()}`}>{u.status === 'INACTIVE' ? 'Suspended' : String(u.status).charAt(0) + String(u.status).slice(1).toLowerCase()}</span></td>
                  <td>
                    {u.role !== 'SUPER_ADMIN' && u.userId !== currentUserId && (
                      <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
                        {u.role === 'HO_REGIONAL' && <button type="button" className="secondary small" onClick={() => setBranchesFor(u)}>Branches</button>}
                        <button type="button" className="secondary small" onClick={() => setLinkFor({ user: u, isNew: false })}>Password link</button>
                        <button type="button" className="secondary small" onClick={() => setResetFor(u)}>Reset two-step</button>
                        <button type="button" className="secondary small" onClick={() =>
                          updateUserStatus(u.userId, { status: u.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE' }).then(reload).catch((e) => setError(e.message))}>
                          {u.status === 'ACTIVE' ? 'Suspend' : 'Reactivate'}
                        </button>
                        <button type="button" className="secondary small error-text" onClick={() => setDeleting(u)}>Delete</button>
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {owners && owners.length > 0 && <BranchOwners owners={owners} schools={schools} canEdit={!!currentUserId && users?.some((u) => u.userId === currentUserId && u.role === 'SUPER_ADMIN') === true} />}
      {adding && <AddHeadOfficeUser schools={schools} onClose={() => setAdding(false)}
        onCreated={(u) => { setAdding(false); reload(); setLinkFor({ user: u, isNew: true }); }} />}
      {branchesFor && <BranchesDialog user={branchesFor} schools={schools} onClose={() => setBranchesFor(null)} onSaved={() => { setBranchesFor(null); reload(); }} />}
      {resetFor && <ResetTwoFactorDialog user={resetFor} schoolId={null} onClose={() => setResetFor(null)} />}
      {linkFor && <PasswordLinkDialog user={linkFor.user} schoolId={null} isNewUser={linkFor.isNew} onClose={() => setLinkFor(null)} />}
      {deleting && (
        <ConfirmDeleteDialog title="Delete head-office login" name={`${deleting.firstName} ${deleting.lastName}`.trim()}
          onConfirm={async () => { await deleteUser(deleting.userId); reload(); }} onClose={() => setDeleting(null)}>
          <p style={{ margin: 0 }}>They can no longer sign in. This is recorded in the audit log.</p>
        </ConfirmDeleteDialog>
      )}
    </div>
  );
}

function BranchPicker({ schools, value, onChange }: { schools: SchoolSummary[]; value: string[]; onChange: (ids: string[]) => void }) {
  return (
    <fieldset className="role-picker">
      <legend>Branches they look after</legend>
      {schools.map((s) => (
        <label key={s.schoolId} className="role-option">
          <input type="checkbox" checked={value.includes(s.schoolId)}
            onChange={(e) => onChange(e.target.checked ? [...value, s.schoolId] : value.filter((x) => x !== s.schoolId))} />
          {s.name}{s.city ? `, ${s.city}` : ''}
        </label>
      ))}
    </fieldset>
  );
}

function AddHeadOfficeUser({ schools, onClose, onCreated }: { schools: SchoolSummary[]; onClose: () => void; onCreated: (u: AuthProfile) => void }) {
  const [form, setForm] = useState({ firstName: '', lastName: '', email: '', role: 'HO_READONLY' });
  const [branches, setBranches] = useState<string[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit() {
    if (!form.firstName.trim() || !form.email.trim()) { setError('Enter a name and an email.'); return; }
    if (form.role === 'HO_REGIONAL' && branches.length === 0) { setError('Pick at least one branch for a regional manager.'); return; }
    setSaving(true); setError(null);
    try {
      const created = await registerUser({ ...form, password: '', additionalRoles: [] });
      const user = (created as any).profile ?? created;
      if (form.role === 'HO_REGIONAL') await saveRegionalBranches(user.userId, branches);
      onCreated(user);
    } catch (e: any) { setError(e.message || 'Could not add the login.'); }
    finally { setSaving(false); }
  }

  return (
    <Dialog title="Add head-office login" size="md" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={saving} onClick={submit}>{saving ? 'Adding…' : 'Add and get link'}</button></>}>
      <div className="form-grid">
        <label>First name<input value={form.firstName} onChange={(e) => setForm({ ...form, firstName: e.target.value })} /></label>
        <label>Last name<input value={form.lastName} onChange={(e) => setForm({ ...form, lastName: e.target.value })} /></label>
        <label>Email<input type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} /></label>
        <label>Role
          <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
            {HO_ROLES.map((r) => <option key={r} value={r}>{LABEL[r]}</option>)}
          </select>
          {ROLE_HELP[form.role] && (
            <span className="role-help"><strong>Can:</strong> {ROLE_HELP[form.role].can}
              {ROLE_HELP[form.role].cannot && <><br /><strong>Cannot:</strong> {ROLE_HELP[form.role].cannot}</>}</span>
          )}
        </label>
      </div>
      {form.role === 'HO_REGIONAL' && <BranchPicker schools={schools} value={branches} onChange={setBranches} />}
      <p className="hint">No password is typed in. You get a one-time link to send them, and they choose their own.</p>
      {error && <p className="error">{error}</p>}
    </Dialog>
  );
}

function BranchesDialog({ user, schools, onClose, onSaved }: { user: AuthProfile; schools: SchoolSummary[]; onClose: () => void; onSaved: () => void }) {
  const [value, setValue] = useState<string[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  useEffect(() => { fetchRegionalBranches(user.userId).then(setValue).catch((e) => setError(e.message)); }, [user.userId]);
  return (
    <Dialog title={`Branches for ${user.firstName} ${user.lastName}`.trim()} size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={saving || !value} onClick={async () => {
          setSaving(true); setError(null);
          try { await saveRegionalBranches(user.userId, value ?? []); onSaved(); }
          catch (e: any) { setError(e.message || 'Could not save.'); }
          finally { setSaving(false); }
        }}>{saving ? 'Saving…' : 'Save branches'}</button></>}>
      {!value ? (error ? <p className="error">{error}</p> : <SkeletonRows rows={3} />) : <BranchPicker schools={schools} value={value} onChange={setValue} />}
      {value && error && <p className="error">{error}</p>}
    </Dialog>
  );
}

/**
 * Branch admins and principals, and the other branches each one also runs (#63). Someone who runs more than one
 * branch switches between them from the top bar and gets a report across them.
 */
function BranchOwners({ owners, schools, canEdit }: { owners: AuthProfile[]; schools: SchoolSummary[]; canEdit: boolean }) {
  const [grants, setGrants] = useState<Record<string, string[]>>({});
  const [editing, setEditing] = useState<AuthProfile | null>(null);
  const nameOf = (id?: string | null) => schools.find((s) => s.schoolId === id)?.name ?? 'Unknown branch';

  useEffect(() => {
    owners.forEach((u) => branchAccessApi.grants(u.userId).then((g) => setGrants((m) => ({ ...m, [u.userId]: g.schoolIds }))).catch(() => undefined));
  }, [owners]);

  return (
    <section style={{ marginTop: 28 }}>
      <h3 style={{ margin: 0 }}>Branch owners</h3>
      <p className="hint" style={{ margin: '0 0 12px' }}>A branch admin or principal who also runs other branches switches between them from the top bar, without signing in again.</p>
      <div className="table-wrap">
        <table className="module-table">
          <thead><tr><th>Name</th><th>Email</th><th>Own branch</th><th>Also runs</th><th /></tr></thead>
          <tbody>
            {owners.map((u) => {
              const extra = grants[u.userId];
              return (
                <tr key={u.userId}>
                  <td data-label="Name">{u.firstName} {u.lastName}</td>
                  <td data-label="Email">{u.email}</td>
                  <td data-label="Own branch">{nameOf(u.schoolId)}</td>
                  <td data-label="Also runs">{!extra ? '…' : extra.length === 0 ? <span className="hint">Only their own</span> : extra.map(nameOf).join(', ')}</td>
                  <td>{canEdit && u.status === 'ACTIVE' && <button type="button" className="secondary small" onClick={() => setEditing(u)}>Branches</button>}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {editing && (
        <OwnerBranchesDialog user={editing} schools={schools.filter((s) => s.schoolId !== editing.schoolId && s.status === 'ACTIVE')}
          home={nameOf(editing.schoolId)} initial={grants[editing.userId] ?? []}
          onClose={() => setEditing(null)}
          onSaved={(ids) => { setGrants((m) => ({ ...m, [editing.userId]: ids })); setEditing(null); }} />
      )}
    </section>
  );
}

function OwnerBranchesDialog({ user, schools, home, initial, onClose, onSaved }: {
  user: AuthProfile; schools: SchoolSummary[]; home: string; initial: string[]; onClose: () => void; onSaved: (ids: string[]) => void;
}) {
  const [value, setValue] = useState<string[]>(initial);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  return (
    <Dialog title={`Branches ${user.firstName} runs`} subtitle={`Their own branch: ${home}`} size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={saving} onClick={async () => {
          setSaving(true); setError(null);
          try { onSaved((await branchAccessApi.setGrants(user.userId, value)).schoolIds); }
          catch (e: any) { setError(e.message || 'Could not save.'); setSaving(false); }
        }}>{saving ? 'Saving…' : 'Save branches'}</button></>}>
      <fieldset className="role-picker">
        <legend>Also runs</legend>
        {schools.length === 0 && <p className="hint">There are no other open branches.</p>}
        {schools.map((s) => (
          <label key={s.schoolId} className="role-option">
            <input type="checkbox" checked={value.includes(s.schoolId)}
              onChange={(e) => setValue(e.target.checked ? [...value, s.schoolId] : value.filter((x) => x !== s.schoolId))} />
            {s.name}{s.city ? `, ${s.city}` : ''}
          </label>
        ))}
      </fieldset>
      <p className="hint">They get the same admin access there as in their own branch. Removing a branch stops their access to it at once.</p>
      {error && <p className="error">{error}</p>}
    </Dialog>
  );
}
