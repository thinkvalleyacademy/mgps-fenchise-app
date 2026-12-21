import { navigate, pathFor } from './routes';
/**
 * The signed-in user's unread inbox count, shared by the nav badge, the topbar bell, the
 * home screens and Communication, so every place shows the same number.
 */
import { useEffect, useSyncExternalStore } from 'react';
import { fetchMyNotifications, type InboxNotification } from './api';

let unread: number | null = null;
const listeners = new Set<() => void>();

function emit(n: number | null) {
  if (n === unread) return;
  unread = n;
  listeners.forEach((l) => l());
}

/** Unread items in a list: the one definition of "new" for the inbox. */
export const countUnread = (list: Pick<InboxNotification, 'read'>[]) => list.filter((n) => !n.read).length;

/** Communication already has the full list: report its count instead of fetching again. */
export function publishInbox(list: Pick<InboxNotification, 'read'>[]) {
  emit(countUnread(list));
}

export async function refreshUnread(): Promise<void> {
  try {
    emit(countUnread(await fetchMyNotifications()));
  } catch {
    // Leave the last known count; a failed poll should not blank the badge.
  }
}

export function resetUnread() {
  emit(null);
}

const POLL_MS = 60_000;
let pollers = 0;
let timer: ReturnType<typeof setInterval> | null = null;

/**
 * The unread count (null until first loaded). The first component that uses it starts a
 * once-a-minute refresh, also run when the tab comes back into view.
 */
export function useUnreadCount(enabled = true): number | null {
  const value = useSyncExternalStore(
    (l) => { listeners.add(l); return () => listeners.delete(l); },
    () => unread
  );
  useEffect(() => {
    if (!enabled) return;
    pollers += 1;
    if (pollers === 1) {
      refreshUnread();
      timer = setInterval(refreshUnread, POLL_MS);
    }
    const onVisible = () => { if (document.visibilityState === 'visible') refreshUnread(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      pollers -= 1;
      if (pollers === 0 && timer) { clearInterval(timer); timer = null; }
    };
  }, [enabled]);
  return enabled ? value : null;
}

/** Go to Communication with the inbox tab open, from anywhere in the app. */
export function openInbox() {
  navigate(pathFor('Communication', 'inbox'));
  window.dispatchEvent(new Event('mgps-open-inbox'));
}
