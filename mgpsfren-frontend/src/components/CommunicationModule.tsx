import { useEffect, useState } from 'react';
import {
  deleteAnnouncement,
  fetchAnnouncements,
  fetchVisibleClasses,
  fetchMyNotifications,
  markNotificationRead,
  postAnnouncement,
  runParentAlerts,
  type Announcement,
  type InboxNotification
} from '../api';
import { countUnread, publishInbox } from '../inbox';

const AUDIENCES: { value: string; label: string }[] = [
  { value: '', label: 'Everyone in the school' },
  { value: 'PARENT', label: 'Parents' },
  { value: 'TEACHER', label: 'Teachers' },
  { value: 'STAFF', label: 'Staff' },
  { value: 'ACCOUNTANT', label: 'Accountants' },
  { value: 'PRINCIPAL', label: 'Principal' }
];

function formatDate(iso?: string | null): string {
  if (!iso) return '';
  const d = new Date(iso);
  return d.toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
}

/** Teachers post to the parents of their own classes; admins and principals can post school-wide. */
const CLASS_AUDIENCES = [
  { value: 'PARENT', label: 'Parents of the class' },
  { value: '', label: 'Everyone in the class' }
];

export default function CommunicationModule({ schoolId, canPost, canRunAlerts = false, schoolWide = false, currentUserId }: {
  schoolId: string; canPost: boolean; canRunAlerts?: boolean; schoolWide?: boolean; currentUserId?: string;
}) {
  const [alertSummary, setAlertSummary] = useState<string | null>(null);
  const [runningAlerts, setRunningAlerts] = useState(false);

  async function sendParentNotices() {
    setRunningAlerts(true);
    setAlertSummary(null);
    try {
      const r = await runParentAlerts(schoolId);
      const sent = r.absenceNotices + r.feeDueSoonNotices + r.feeReminderNotices;
      setAlertSummary(
        (sent === 0 ? 'No new notices to send.' : `Sent ${r.absenceNotices} absence, ${r.feeDueSoonNotices} fee-due and ${r.feeReminderNotices} fees-pending notices.`)
        + (r.childrenWithoutLinkedParent > 0 ? ` ${r.childrenWithoutLinkedParent} child(ren) have no parent login linked, so their parents were not notified.` : '')
      );
    } catch (err) {
      setAlertSummary(err instanceof Error ? err.message : 'Could not send notices');
    } finally {
      setRunningAlerts(false);
    }
  }
  const [tab, setTab] = useState<'board' | 'inbox'>(() => {
    const wanted = sessionStorage.getItem('mgps-comm-tab');
    sessionStorage.removeItem('mgps-comm-tab');
    return wanted === 'inbox' ? 'inbox' : 'board';
  });
  useEffect(() => {
    const open = () => { sessionStorage.removeItem('mgps-comm-tab'); setTab('inbox'); };
    window.addEventListener('mgps-open-inbox', open);
    return () => window.removeEventListener('mgps-open-inbox', open);
  }, []);
  const [announcements, setAnnouncements] = useState<Announcement[]>([]);
  const [inbox, setInbox] = useState<InboxNotification[]>([]);
  const [classes, setClasses] = useState<any[]>([]);
  const [form, setForm] = useState({ title: '', body: '', audienceRole: '', classId: '', expiresOn: '' });
  const [showForm, setShowForm] = useState(false);
  const [posting, setPosting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchAnnouncements(schoolId).then(setAnnouncements).catch((e) => setError(e.message));
    fetchMyNotifications().then((list) => { setInbox(list); publishInbox(list); }).catch(() => setInbox([]));
    if (canPost) fetchVisibleClasses(schoolId).then((list) => {
      setClasses(list);
      if (!schoolWide) setForm((f) => (f.classId ? f : { ...f, audienceRole: 'PARENT', classId: list[0]?.classId ?? '' }));
    }).catch(() => setClasses([]));
  }, [schoolId, canPost]);

  const className = (id?: string | null) => classes.find((c) => c.classId === id)?.name;
  const audienceLabel = (a: Announcement) => {
    const role = AUDIENCES.find((x) => x.value === (a.audienceRole ?? ''))?.label ?? a.audienceRole;
    const cls = className(a.classId);
    return cls ? `${role} · ${cls}` : role;
  };
  const unread = countUnread(inbox);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setPosting(true);
    setError(null);
    try {
      const created = await postAnnouncement({
        schoolId,
        title: form.title.trim(),
        body: form.body.trim(),
        audienceRole: form.audienceRole || undefined,
        classId: form.classId || undefined,
        expiresAt: form.expiresOn ? `${form.expiresOn}T23:59:59` : undefined
      });
      setAnnouncements((list) => [created, ...list]);
      setForm((f) => ({ title: '', body: '', expiresOn: '', audienceRole: schoolWide ? '' : f.audienceRole, classId: schoolWide ? '' : f.classId }));
      setShowForm(false);
    } catch (err: any) {
      setError(err.message || 'Could not post announcement');
    } finally {
      setPosting(false);
    }
  }

  async function remove(id: string) {
    const title = announcements.find((a) => a.announcementId === id)?.title;
    if (!window.confirm(`Delete the notice${title ? ` “${title}”` : ''}? Parents and staff will no longer see it.`)) return;
    try {
      await deleteAnnouncement(id);
      setAnnouncements((list) => list.filter((a) => a.announcementId !== id));
    } catch (err: any) {
      setError(err.message || 'Could not delete announcement');
    }
  }

  async function read(n: InboxNotification) {
    if (n.read) return;
    try {
      const updated = await markNotificationRead(n.notificationId);
      setInbox((list) => {
        const next = list.map((x) => (x.notificationId === updated.notificationId ? updated : x));
        publishInbox(next);
        return next;
      });
    } catch (err: any) {
      setError(err.message);
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Communication</p>
          <h2>Announcements and inbox</h2>
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          {canRunAlerts && (
            <button className="secondary small" disabled={runningAlerts} onClick={sendParentNotices}
              title="Absence and fee notices go out automatically at 11:00 every day. Use this to send today's now.">
              {runningAlerts ? 'Sending…' : "Send today's parent notices"}
            </button>
          )}
          {canPost && tab === 'board' && (
            <button className="primary small" onClick={() => setShowForm((v) => !v)}>{showForm ? 'Cancel' : 'New announcement'}</button>
          )}
        </div>
      </div>

      {alertSummary && <p className="muted" style={{ marginBottom: 12 }}>{alertSummary}</p>}

      <div className="actions" style={{ marginBottom: 16 }}>
        <button className={tab === 'board' ? 'primary small' : 'secondary'} onClick={() => setTab('board')}>Notice board</button>
        <button className={tab === 'inbox' ? 'primary small' : 'secondary'} onClick={() => setTab('inbox')}>
          My inbox{unread > 0 ? ` (${unread} new)` : ''}
        </button>
      </div>

      {error && <p className="error-text">{error}</p>}

      {tab === 'board' && showForm && canPost && (
        <form onSubmit={submit} className="card-form-wrap" style={{ marginBottom: 20 }}>
          <div className="form-grid">
            <label className="full">Title <input value={form.title} maxLength={200} onChange={(e) => setForm({ ...form, title: e.target.value })} required /></label>
            <label className="full">Message <textarea rows={4} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} required /></label>
            <label>Send to
              <select value={form.audienceRole} onChange={(e) => setForm({ ...form, audienceRole: e.target.value })}>
                {(schoolWide ? AUDIENCES : CLASS_AUDIENCES).map((a) => <option key={a.value} value={a.value}>{a.label}</option>)}
              </select>
            </label>
            <label>{schoolWide ? 'Class (optional)' : 'Class'}
              <select value={form.classId} onChange={(e) => setForm({ ...form, classId: e.target.value })} required={!schoolWide}>
                {schoolWide && <option value="">All classes</option>}
                {!schoolWide && classes.length === 0 && <option value="">No classes assigned to you</option>}
                {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
              </select>
            </label>
            <label>Show until (optional) <input type="date" value={form.expiresOn} onChange={(e) => setForm({ ...form, expiresOn: e.target.value })} /></label>
          </div>
          <button type="submit" className="primary" style={{ marginTop: 16 }} disabled={posting}>{posting ? 'Posting…' : 'Post announcement'}</button>
        </form>
      )}

      {tab === 'board' && (
        announcements.length === 0 ? (
          <div className="empty-state"><strong>No announcements yet.</strong>{canPost && <p>Post the first one with “New announcement”.</p>}</div>
        ) : (
          <div className="announcement-list">
            {announcements.map((a) => (
              <article key={a.announcementId} className="card announcement">
                <div className="announcement-head">
                  <h4>{a.title}</h4>
                  <span className="hint">{formatDate(a.createdAt)}</span>
                </div>
                <p className="announcement-body">{a.body}</p>
                <div className="announcement-foot">
                  <span className="badge">{audienceLabel(a)}</span>
                  {a.expiresAt && <span className="hint">Until {formatDate(a.expiresAt)}</span>}
                  {canPost && (schoolWide || (currentUserId && a.createdBy === currentUserId)) && <button className="secondary" onClick={() => remove(a.announcementId)}>Delete</button>}
                </div>
              </article>
            ))}
          </div>
        )
      )}

      {tab === 'inbox' && (
        inbox.length === 0 ? (
          <div className="empty-state"><strong>Your inbox is empty.</strong><p>Announcements sent to you appear here.</p></div>
        ) : (
          <div className="announcement-list">
            {inbox.map((n) => (
              <article key={n.notificationId} className={`card announcement ${n.read ? '' : 'unread'}`} onClick={() => read(n)}>
                <div className="announcement-head">
                  <h4>{n.title}</h4>
                  <span className="hint">{formatDate(n.createdAt)}</span>
                </div>
                <p className="announcement-body">{n.body}</p>
                {!n.read && <span className="status-pill active">New · tap to mark read</span>}
              </article>
            ))}
          </div>
        )
      )}
    </section>
  );
}
