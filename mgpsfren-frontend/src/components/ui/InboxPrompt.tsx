import { Mail } from 'lucide-react';
import { openInbox, useUnreadCount } from '../../inbox';

/** "3 new messages" on a home screen, so unread items are never missed. Hidden when there are none. */
export default function InboxPrompt() {
  const unread = useUnreadCount();
  if (!unread) return null;
  return (
    <div className="notice inbox-prompt" role="status">
      <Mail size={18} aria-hidden />
      <span><strong>{unread} new message{unread === 1 ? '' : 's'}</strong> in your inbox.</span>
      <button type="button" className="link-button" onClick={openInbox}>Open inbox</button>
    </div>
  );
}
