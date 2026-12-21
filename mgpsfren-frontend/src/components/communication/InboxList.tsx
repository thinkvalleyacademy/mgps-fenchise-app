import { ArrowRight, BellRing, CalendarCheck, CheckCheck, IndianRupee, MessageSquare, UserCog } from 'lucide-react';
import { markAllNotificationsRead, markNotificationRead, type InboxNotification } from '../../api';
import { navigate } from '../../routes';
import { when } from './templates';

const KIND: Record<string, { label: string; icon: JSX.Element; action: string }> = {
  FEES: { label: 'Fees', icon: <IndianRupee size={16} aria-hidden />, action: 'View fees' },
  ATTENDANCE: { label: 'Attendance', icon: <CalendarCheck size={16} aria-hidden />, action: 'View attendance' },
  MESSAGE: { label: 'Question', icon: <MessageSquare size={16} aria-hidden />, action: 'Open the conversation' },
  ACCOUNT: { label: 'Account', icon: <UserCog size={16} aria-hidden />, action: 'Open' }
};
const OTHER = { label: 'Message', icon: <BellRing size={16} aria-hidden />, action: 'Open' };

/** Messages for this person (fees, attendance, replies, account), each with a link to act on. Notices live on the board. */
export default function InboxList({ items, onChange, onError }: {
  items: InboxNotification[]; onChange: (next: InboxNotification[]) => void; onError: (m: string) => void;
}) {
  const unread = items.filter((n) => !n.read).length;

  async function read(n: InboxNotification) {
    if (n.read) return;
    try {
      const updated = await markNotificationRead(n.notificationId);
      onChange(items.map((x) => (x.notificationId === updated.notificationId ? { ...x, read: true } : x)));
    } catch (e) {
      onError(e instanceof Error ? e.message : 'Could not mark it read');
    }
  }

  async function readAll() {
    try {
      await markAllNotificationsRead();
      onChange(items.map((x) => ({ ...x, read: true })));
    } catch (e) {
      onError(e instanceof Error ? e.message : 'Could not mark them read');
    }
  }

  if (items.length === 0) {
    return <div className="empty-state"><strong>No messages</strong>Fee reminders, attendance alerts and replies from the school appear here.</div>;
  }
  return (
    <div className="layout" style={{ gap: 10 }}>
      {unread > 0 && (
        <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
          <button type="button" className="link-button" onClick={readAll}><CheckCheck size={15} aria-hidden /> Mark all {unread} as read</button>
        </div>
      )}
      <ul className="inbox-list">
        {items.map((n) => {
          const kind = KIND[n.category] ?? OTHER;
          return (
            <li key={n.notificationId} className={`inbox-item ${n.read ? '' : 'unread'}`}>
              <span className="inbox-icon" aria-hidden>{kind.icon}</span>
              <div className="inbox-main" onClick={() => read(n)}>
                <div className="inbox-head">
                  <strong>{n.title}</strong>
                  <span className="hint nowrap">{when(n.createdAt)}</span>
                </div>
                <p className="inbox-body">{n.body}</p>
                <div className="inbox-foot">
                  <span className="badge">{kind.label}</span>
                  {!n.read && <span className="status-pill active">New</span>}
                  {n.link && (
                    <button type="button" className="secondary small" onClick={(e) => { e.stopPropagation(); void read(n); navigate(n.link!); }}>
                      {kind.action} <ArrowRight size={14} aria-hidden />
                    </button>
                  )}
                  {!n.read && !n.link && <button type="button" className="link-button" onClick={(e) => { e.stopPropagation(); void read(n); }}>Mark read</button>}
                </div>
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
