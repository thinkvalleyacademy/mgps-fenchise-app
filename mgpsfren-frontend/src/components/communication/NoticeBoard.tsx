import { useEffect, useMemo, useState } from 'react';
import { Archive, ArchiveRestore, CalendarClock, Eye, Languages, Paperclip, Pencil, Pin, PinOff, Trash2 } from 'lucide-react';
import {
  deleteAnnouncement,
  fetchAnnouncementReaders,
  fetchAnnouncements,
  markAnnouncementRead,
  openPrivateFile,
  setAnnouncementStatus,
  type Announcement,
  type AnnouncementView,
  type NoticeReader
} from '../../api';
import { refreshUnread } from '../../inbox';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import ComposeNotice from './ComposeNotice';
import { when } from './templates';

export const AUDIENCES: { value: string; label: string }[] = [
  { value: '', label: 'Everyone in the school' },
  { value: 'PARENT', label: 'Parents' },
  { value: 'TEACHER', label: 'Teachers' },
  { value: 'STAFF', label: 'Staff' },
  { value: 'ACCOUNTANT', label: 'Accountants' },
  { value: 'PRINCIPAL', label: 'Principal' }
];

const VIEWS: { id: AnnouncementView; label: string }[] = [
  { id: 'current', label: 'On the board' },
  { id: 'scheduled', label: 'Scheduled' },
  { id: 'archived', label: 'Archived' }
];

/** The school's notices: pinned first, in the reader's language, with read counts for whoever posted them. */
export default function NoticeBoard({ schoolId, canPost, schoolWide, lang, classes, composeOpen, onCloseCompose, onRead }: {
  schoolId: string; canPost: boolean; schoolWide: boolean; lang: 'en' | 'hi';
  classes: { classId: string; name: string }[];
  composeOpen: boolean; onCloseCompose: () => void; onRead?: () => void;
}) {
  const [view, setView] = useState<AnnouncementView>('current');
  const [list, setList] = useState<Announcement[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [editing, setEditing] = useState<Announcement | null>(null);
  const [readersOf, setReadersOf] = useState<Announcement | null>(null);
  /** Notices new to this reader when the board opened: they keep the "New" mark until the page is left. */
  const [fresh, setFresh] = useState<Set<string>>(new Set());

  function load() {
    setError(null);
    setList(null);
    fetchAnnouncements(schoolId, view).then((rows) => {
      setList(rows);
      const unread = rows.filter((a) => a.read === false);
      if (unread.length > 0) {
        setFresh((prev) => new Set([...prev, ...unread.map((a) => a.announcementId)]));
        // Seeing the board counts as reading them.
        Promise.all(unread.map((a) => markAnnouncementRead(a.announcementId).catch(() => undefined))).then(() => { refreshUnread(); onRead?.(); });
      }
    }).catch((e) => setError(e instanceof Error ? e.message : 'Could not load notices'));
  }
  useEffect(load, [schoolId, view]); // eslint-disable-line react-hooks/exhaustive-deps

  const className = (id?: string | null) => classes.find((c) => c.classId === id)?.name;
  const audienceLabel = (a: Announcement) => {
    const role = AUDIENCES.find((x) => x.value === (a.audienceRole ?? ''))?.label ?? a.audienceRole;
    const cls = className(a.classId);
    return cls ? `${role} · ${cls}` : role;
  };

  async function act(a: Announcement, change: { pinned?: boolean; archived?: boolean }) {
    setActionError(null);
    try {
      const updated = await setAnnouncementStatus(a.announcementId, change);
      if (change.archived !== undefined) setList((l) => (l ?? []).filter((x) => x.announcementId !== a.announcementId));
      else setList((l) => sortBoard((l ?? []).map((x) => (x.announcementId === updated.announcementId ? updated : x))));
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not update the notice');
    }
  }

  async function remove(a: Announcement) {
    if (!window.confirm(`Delete the notice “${a.title}” for everyone? This cannot be undone. Archive keeps a copy instead.`)) return;
    setActionError(null);
    try {
      await deleteAnnouncement(a.announcementId);
      setList((l) => (l ?? []).filter((x) => x.announcementId !== a.announcementId));
      refreshUnread();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not delete the notice');
    }
  }

  function saved(a: Announcement) {
    const goesTo: AnnouncementView = a.published === false ? 'scheduled' : 'current';
    if (goesTo !== view) setView(goesTo);
    else setList((l) => sortBoard([a, ...(l ?? []).filter((x) => x.announcementId !== a.announcementId)]));
    setEditing(null);
    onCloseCompose();
  }

  return (
    <div className="layout" style={{ gap: 12 }}>
      {canPost && (
        <div className="chips" role="tablist" aria-label="Which notices">
          {VIEWS.map((v) => (
            <button key={v.id} type="button" role="tab" aria-selected={view === v.id} className={`chip ${view === v.id ? 'on' : ''}`} onClick={() => setView(v.id)}>{v.label}</button>
          ))}
        </div>
      )}
      {actionError && <p className="error" style={{ margin: 0 }}>{actionError}</p>}
      {error ? <ErrorState message={error} onRetry={load} /> : list === null ? <div className="card"><SkeletonRows rows={3} /></div>
        : list.length === 0 ? (
          <div className="empty-state">
            <strong>{view === 'scheduled' ? 'Nothing scheduled' : view === 'archived' ? 'Nothing archived' : 'No notices right now'}</strong>
            {view === 'current' && (canPost ? 'Post one with “New notice”.' : 'Notices from the school appear here.')}
          </div>
        ) : (
          <div className="announcement-list">
            {list.map((a) => (
              <NoticeCard key={a.announcementId} a={a} lang={lang} isNew={fresh.has(a.announcementId)} audience={audienceLabel(a) ?? undefined}
                onEdit={() => setEditing(a)} onPin={() => act(a, { pinned: !a.pinned })}
                onArchive={() => act(a, { archived: !a.archived })} onDelete={() => remove(a)} onReaders={() => setReadersOf(a)}
                onError={setActionError} />
            ))}
          </div>
        )}

      {(composeOpen || editing) && (
        <ComposeNotice schoolId={schoolId} schoolWide={schoolWide} classes={classes} editing={editing}
          onClose={() => { setEditing(null); onCloseCompose(); }} onSaved={saved} />
      )}
      {readersOf && <ReadersDialog notice={readersOf} onClose={() => setReadersOf(null)} />}
    </div>
  );
}

function sortBoard(list: Announcement[]): Announcement[] {
  return [...list].sort((a, b) => Number(!!b.pinned) - Number(!!a.pinned)
    || (b.publishAt ?? b.createdAt).localeCompare(a.publishAt ?? a.createdAt));
}

function NoticeCard({ a, lang, isNew, audience, onEdit, onPin, onArchive, onDelete, onReaders, onError }: {
  a: Announcement; lang: 'en' | 'hi'; isNew: boolean; audience?: string;
  onEdit: () => void; onPin: () => void; onArchive: () => void; onDelete: () => void; onReaders: () => void; onError: (m: string) => void;
}) {
  const hasHindi = !!(a.titleHi || a.bodyHi);
  const [showHindi, setShowHindi] = useState(lang === 'hi' && hasHindi);
  const title = showHindi && a.titleHi ? a.titleHi : a.title;
  const body = showHindi && a.bodyHi ? a.bodyHi : a.body;
  const scheduled = a.published === false;

  return (
    <article className={`card announcement notice-card ${a.pinned ? 'pinned' : ''} ${isNew ? 'is-new' : ''}`} lang={showHindi ? 'hi' : 'en'}>
      <div className="announcement-head">
        <h4>
          {a.pinned && <Pin size={15} className="notice-pin" aria-label="Pinned" />}
          {title}
          {isNew && <span className="status-pill active notice-new">New</span>}
        </h4>
        <span className="hint nowrap">{scheduled ? '' : when(a.createdAt)}</span>
      </div>
      <p className="announcement-body">{body}</p>
      {a.attachmentName && (
        <button type="button" className="secondary small notice-file"
          onClick={() => openPrivateFile(`/announcements/${a.announcementId}/attachment`).catch((e) => onError(e.message))}>
          <Paperclip size={14} aria-hidden /> {a.attachmentName}
        </button>
      )}
      <div className="announcement-foot">
        {a.fromHeadOffice && <span className="status-pill active">Head office</span>}
        {audience && <span className="badge">{audience}</span>}
        {a.createdByName && !a.fromHeadOffice && <span>{a.createdByName}</span>}
        {scheduled && a.publishAt && <span className="status-pill pending"><CalendarClock size={12} aria-hidden /> Sends {when(a.publishAt)}</span>}
        {a.editedAt && <span className="hint">Edited {when(a.editedAt)}</span>}
        {a.expiresAt && <span className="hint">Until {new Date(a.expiresAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}</span>}
        {hasHindi && (
          <button type="button" className="link-button" onClick={() => setShowHindi((v) => !v)}>
            <Languages size={14} aria-hidden /> {showHindi ? 'English' : 'हिंदी'}
          </button>
        )}
        {a.canManage && !scheduled && a.recipients != null && (
          <button type="button" className="link-button" onClick={onReaders} title="Who has opened it">
            <Eye size={14} aria-hidden /> Read by {a.readCount ?? 0} of {a.recipients}
          </button>
        )}
      </div>
      {a.canManage && (
        <div className="notice-actions">
          {!a.archived && <button type="button" className="secondary small" onClick={onEdit}><Pencil size={14} aria-hidden /> Edit</button>}
          {!a.archived && !scheduled && (
            <button type="button" className="secondary small" onClick={onPin}>{a.pinned ? <><PinOff size={14} aria-hidden /> Unpin</> : <><Pin size={14} aria-hidden /> Pin</>}</button>
          )}
          <button type="button" className="secondary small" onClick={onArchive}>
            {a.archived ? <><ArchiveRestore size={14} aria-hidden /> Put back</> : <><Archive size={14} aria-hidden /> Archive</>}
          </button>
          <button type="button" className="secondary small danger-text" onClick={onDelete}><Trash2 size={14} aria-hidden /> Delete</button>
        </div>
      )}
    </article>
  );
}

function ReadersDialog({ notice, onClose }: { notice: Announcement; onClose: () => void }) {
  const [rows, setRows] = useState<NoticeReader[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [show, setShow] = useState<'unread' | 'read'>('unread');
  useEffect(() => {
    fetchAnnouncementReaders(notice.announcementId).then(setRows).catch((e) => setError(e instanceof Error ? e.message : 'Could not load'));
  }, [notice.announcementId]);
  const unread = useMemo(() => (rows ?? []).filter((r) => !r.read), [rows]);
  const read = useMemo(() => (rows ?? []).filter((r) => r.read), [rows]);
  const shown = show === 'unread' ? unread : read;
  return (
    <Dialog title="Who has read it" subtitle={notice.title} onClose={onClose}>
      {error ? <p className="error">{error}</p> : !rows ? <SkeletonRows rows={4} /> : (
        <>
          <div className="chips" style={{ marginBottom: 12 }}>
            <button type="button" className={`chip ${show === 'unread' ? 'on' : ''}`} onClick={() => setShow('unread')}>Not yet ({unread.length})</button>
            <button type="button" className={`chip ${show === 'read' ? 'on' : ''}`} onClick={() => setShow('read')}>Read ({read.length})</button>
          </div>
          {shown.length === 0 ? <p className="hint">{show === 'unread' ? 'Everyone has opened it.' : 'Nobody has opened it yet.'}</p> : (
            <ul className="reader-list">
              {shown.map((r) => <li key={r.userId}><span>{r.name}</span><span className="hint">{roleLabel(r.role)}</span></li>)}
            </ul>
          )}
        </>
      )}
    </Dialog>
  );
}

const roleLabel = (r?: string | null) => (r ? r.charAt(0) + r.slice(1).toLowerCase().replace(/_/g, ' ') : '');
