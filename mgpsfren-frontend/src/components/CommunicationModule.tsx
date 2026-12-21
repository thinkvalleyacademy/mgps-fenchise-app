import { useCallback, useEffect, useState } from 'react';
import { Megaphone, Plus } from 'lucide-react';
import { useRouteRest, useRouteTab } from '../routes';
import {
  fetchAccount,
  fetchMyNotifications,
  fetchVisibleClasses,
  queryApi,
  runParentAlerts,
  type InboxNotification
} from '../api';
import { publishInbox } from '../inbox';
import NoticeBoard from './communication/NoticeBoard';
import InboxList from './communication/InboxList';
import QueriesPanel from './communication/QueriesPanel';

type Tab = 'board' | 'inbox' | 'queries';

/**
 * Notice board (school notices, read status for whoever posted), Messages (alerts meant for
 * this person, each with a link to act on) and Questions (parents ask, the school answers).
 * A notice appears only on the board, never again in Messages.
 */
export default function CommunicationModule({ schoolId, canPost, canRunAlerts = false, schoolWide = false, isParent = false, canQueries = false }: {
  schoolId: string; canPost: boolean; canRunAlerts?: boolean; schoolWide?: boolean; currentUserId?: string;
  isParent?: boolean; canQueries?: boolean;
}) {
  const tabs: Tab[] = canQueries ? ['board', 'inbox', 'queries'] : ['board', 'inbox'];
  // /communication/inbox opens Messages (the bell links there); /communication/queries/<id> opens a question.
  const [tab, setTab] = useRouteTab<Tab>(tabs, 'board');
  const [rest, setRest] = useRouteRest();
  const openQueryId = tab === 'queries' ? rest[1] : undefined;

  const [inbox, setInbox] = useState<InboxNotification[]>([]);
  const [queryCounts, setQueryCounts] = useState<{ open: number; unread: number }>({ open: 0, unread: 0 });
  const [classes, setClasses] = useState<{ classId: string; name: string }[]>([]);
  const [lang, setLang] = useState<'en' | 'hi'>('en');
  const [composeOpen, setComposeOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [alertSummary, setAlertSummary] = useState<string | null>(null);
  const [runningAlerts, setRunningAlerts] = useState(false);

  const loadInbox = useCallback(() => {
    fetchMyNotifications().then((list) => { setInbox(list); publishInbox(list); }).catch(() => setInbox([]));
  }, []);
  const loadQueryCounts = useCallback(() => {
    if (canQueries) queryApi.counts(isParent ? undefined : schoolId).then(setQueryCounts).catch(() => undefined);
  }, [canQueries, isParent, schoolId]);

  useEffect(() => {
    loadInbox();
    loadQueryCounts();
    fetchAccount().then((a) => setLang(a.preferences?.language === 'hi' ? 'hi' : 'en')).catch(() => undefined);
    if (canPost) fetchVisibleClasses(schoolId).then((list) => setClasses(list.map((c: any) => ({ classId: c.classId, name: c.name })))).catch(() => setClasses([]));
  }, [schoolId, canPost, loadInbox, loadQueryCounts]);

  // Back on the board or Messages: refresh the counts the tabs show.
  useEffect(() => { if (tab !== 'queries') loadInbox(); }, [tab, loadInbox]);

  const personal = inbox.filter((n) => n.category !== 'ANNOUNCEMENT');
  const personalUnread = personal.filter((n) => !n.read).length;
  const noticesUnread = inbox.filter((n) => n.category === 'ANNOUNCEMENT' && !n.read).length;

  async function sendParentNotices() {
    setRunningAlerts(true);
    setAlertSummary(null);
    try {
      const r = await runParentAlerts(schoolId);
      const sent = r.absenceNotices + r.feeDueSoonNotices + r.feeReminderNotices;
      setAlertSummary(
        (sent === 0 ? 'No new alerts to send.' : `Sent ${r.absenceNotices} absence, ${r.feeDueSoonNotices} fee-due and ${r.feeReminderNotices} fees-pending alerts.`)
        + (r.childrenWithoutLinkedParent > 0 ? ` ${r.childrenWithoutLinkedParent} child(ren) have no parent login linked, so their parents were not told.` : '')
      );
    } catch (err) {
      setAlertSummary(err instanceof Error ? err.message : 'Could not send alerts');
    } finally {
      setRunningAlerts(false);
    }
  }

  const label: Record<Tab, string> = {
    board: 'Notice board',
    inbox: 'Messages',
    queries: isParent ? 'Ask the school' : 'Parent questions'
  };
  const badge: Record<Tab, number> = {
    board: tab === 'board' ? 0 : noticesUnread,
    inbox: personalUnread,
    queries: isParent ? queryCounts.unread : queryCounts.unread || queryCounts.open
  };

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Communication</p>
          <h2>Notices, messages and questions</h2>
        </div>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          {canRunAlerts && (
            <button className="secondary small" disabled={runningAlerts} onClick={sendParentNotices}
              title="Absence and fee alerts go to parents automatically at 11:00 every day. Use this to send today's now.">
              {runningAlerts ? 'Sending…' : "Send today's parent alerts"}
            </button>
          )}
          {canPost && tab === 'board' && (
            <button className="primary small" onClick={() => setComposeOpen(true)}><Plus size={15} aria-hidden /> New notice</button>
          )}
        </div>
      </div>

      {alertSummary && <p className="muted" style={{ marginBottom: 12 }}>{alertSummary}</p>}

      <div className="tabs comm-tabs" role="tablist" style={{ marginBottom: 16 }}>
        {tabs.map((t) => (
          <button key={t} type="button" role="tab" aria-selected={tab === t} className={`tab ${tab === t ? 'active' : ''}`} onClick={() => { setTab(t); }}>
            {label[t]}{badge[t] > 0 && <span className="tab-count" aria-label={`${badge[t]} new`}>{badge[t]}</span>}
          </button>
        ))}
      </div>

      {error && <p className="error" style={{ marginTop: 0 }}>{error}</p>}

      {tab === 'board' && (
        <NoticeBoard schoolId={schoolId} canPost={canPost} schoolWide={schoolWide} lang={lang} classes={classes}
          composeOpen={composeOpen} onCloseCompose={() => setComposeOpen(false)} onRead={loadInbox} />
      )}

      {tab === 'inbox' && (
        <>
          {noticesUnread > 0 && (
            <div className="notice inbox-prompt" role="status" style={{ marginBottom: 12 }}>
              <Megaphone size={18} aria-hidden />
              <span><strong>{noticesUnread} new notice{noticesUnread === 1 ? '' : 's'}</strong> on the notice board.</span>
              <button type="button" className="link-button" onClick={() => setTab('board')}>Read now</button>
            </div>
          )}
          <InboxList items={personal} onError={setError}
            onChange={(next) => { const all = [...inbox.filter((n) => n.category === 'ANNOUNCEMENT'), ...next]; setInbox(all); publishInbox(all); }} />
        </>
      )}

      {tab === 'queries' && canQueries && (
        <QueriesPanel schoolId={schoolId} isParent={isParent} openId={openQueryId}
          onOpen={(id) => setRest(id ? ['queries', id] : ['queries'])} onCountsChanged={loadQueryCounts} />
      )}
    </section>
  );
}
