import { useEffect, useState } from 'react';
import { Trash2, Pencil, Paperclip, X } from 'lucide-react';
import { dailyApi, openPrivateFile, type ClassUpdate, type FileUpload, type HomeworkItem } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { readAttachment } from '../communication/templates';
import { PhotoPicker } from './DiarySheet';
import { PhotoViewer, PrivateImage, clock, downsizePhoto, isoToday, shortDate } from './shared';

const MAX_PHOTOS = 6;

/** Photos and a line about what the class did; every parent in the class is told. */
export function ClassUpdates({ classId, canWrite }: { classId: string; canWrite: boolean }) {
  const [list, setList] = useState<ClassUpdate[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [photos, setPhotos] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [viewing, setViewing] = useState<{ path: string; alt: string } | null>(null);

  useEffect(() => {
    setList(null);
    setError('');
    dailyApi.updates(classId).then(setList).catch((e) => setError(e.message || 'Could not load updates'));
  }, [classId, attempt]);

  async function pick(files: File[] = []) {
    setError('');
    const room = MAX_PHOTOS - photos.length;
    if (files.length > room) setError(`Add at most ${MAX_PHOTOS} photos to one update.`);
    try {
      const shrunk = await Promise.all(files.slice(0, room).map((f) => downsizePhoto(f)));
      setPhotos((p) => [...p, ...shrunk]);
    } catch (e: any) {
      setError(e.message || 'Could not read the photo');
    }
  }

  async function post(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const u = await dailyApi.postUpdate({ classId, date: isoToday(), title, body: body || undefined, photos });
      setList((l) => [u, ...(l ?? [])]);
      setTitle(''); setBody(''); setPhotos([]);
    } catch (err: any) {
      setError(err.message || 'Could not post the update');
    } finally {
      setBusy(false);
    }
  }

  async function remove(u: ClassUpdate) {
    if (!confirm(`Delete “${u.title}” and its photos? Parents will no longer see it.`)) return;
    try {
      await dailyApi.deleteUpdate(u.updateId);
      setList((l) => (l ?? []).filter((x) => x.updateId !== u.updateId));
    } catch (err: any) {
      setError(err.message || 'Could not delete');
    }
  }

  return (
    <div className="layout" style={{ gap: 12 }}>
      {canWrite && (
        <form className="card layout" style={{ gap: 10 }} onSubmit={post}>
          <h3 style={{ margin: 0 }}>Share what the class did today</h3>
          <label className="field">Title<input required maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} placeholder="e.g. Colour day: everything yellow" /></label>
          <label className="field">A few words (optional)<textarea rows={2} maxLength={2000} value={body} onChange={(e) => setBody(e.target.value)} /></label>
          {photos.length > 0 && (
            <div className="photo-grid">
              {photos.map((p, i) => (
                <span key={i} className="photo-draft">
                  <img src={p} alt={`New photo ${i + 1}`} className="daily-photo" />
                  <button type="button" className="icon-button" aria-label={`Remove photo ${i + 1}`} onClick={() => setPhotos((x) => x.filter((_, j) => j !== i))}><X size={14} /></button>
                </span>
              ))}
            </div>
          )}
          <div className="actions" style={{ justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
            {photos.length < MAX_PHOTOS ? <PhotoPicker multiple label={`Add photos (${photos.length}/${MAX_PHOTOS})`} onPick={(_, all) => pick(all)} /> : <span className="muted small">{MAX_PHOTOS} photos added</span>}
            <button type="submit" className="primary" disabled={busy || !title.trim()}>{busy ? 'Posting…' : 'Post to parents'}</button>
          </div>
          <p className="muted small" style={{ margin: 0 }}>Only parents of this class see these photos. Avoid photos where other children’s faces are the focus unless the school has consent.</p>
        </form>
      )}
      {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      {list === null ? (error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : <SkeletonRows rows={3} height={60} label="Loading updates" />)
        : list.length === 0 ? <div className="empty-state"><strong>No updates in the last 30 days</strong>{canWrite ? 'Post one above, with up to six photos.' : ''}</div>
        : list.map((u) => (
          <article key={u.updateId} className="card class-update">
            <div className="class-update-head">
              <h4 style={{ margin: 0 }}>{u.title}</h4>
              {u.canDelete && <button type="button" className="icon-button" aria-label={`Delete ${u.title}`} onClick={() => remove(u)}><Trash2 size={16} /></button>}
            </div>
            {u.body && <p>{u.body}</p>}
            {u.photoIds.length > 0 && (
              <div className="photo-grid">
                {u.photoIds.map((p, i) => (
                  <PrivateImage key={p} path={dailyApi.updatePhotoPath(u.updateId, p)} alt={`${u.title}, photo ${i + 1}`}
                    onClick={() => setViewing({ path: dailyApi.updatePhotoPath(u.updateId, p), alt: `${u.title}, photo ${i + 1}` })} />
                ))}
              </div>
            )}
            <p className="muted small" style={{ margin: 0 }}>{shortDate(u.date)} · {u.createdByName} · {clock(u.createdAt)}</p>
          </article>
        ))}
      {viewing && <PhotoViewer path={viewing.path} alt={viewing.alt} onClose={() => setViewing(null)} />}
    </div>
  );
}

type HwForm = { title: string; details: string; assignedOn: string; dueOn: string; attachment: FileUpload | null; removeAttachment: boolean; existingFile?: string | null };
const emptyForm = (): HwForm => ({ title: '', details: '', assignedOn: isoToday(), dueOn: '', attachment: null, removeAttachment: false });

/** Homework for the class: set, edit or delete it, and see how many parents have ticked it done. */
export function HomeworkPanel({ classId, canWrite }: { classId: string; canWrite: boolean }) {
  const [list, setList] = useState<HomeworkItem[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [form, setForm] = useState<HwForm>(emptyForm());
  const [editing, setEditing] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setList(null);
    setError('');
    dailyApi.homework(classId).then(setList).catch((e) => setError(e.message || 'Could not load homework'));
  }, [classId, attempt]);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    const body = { classId, title: form.title, details: form.details || undefined, assignedOn: form.assignedOn, dueOn: form.dueOn || null,
      attachment: form.attachment, removeAttachment: form.removeAttachment };
    try {
      const saved = editing ? await dailyApi.updateHomework(editing, body) : await dailyApi.createHomework(body);
      setList((l) => editing ? (l ?? []).map((x) => x.homeworkId === editing ? saved : x) : [saved, ...(l ?? [])]);
      setForm(emptyForm());
      setEditing(null);
    } catch (err: any) {
      setError(err.message || 'Could not save the homework');
    } finally {
      setBusy(false);
    }
  }

  function edit(h: HomeworkItem) {
    setEditing(h.homeworkId);
    setForm({ title: h.title, details: h.details ?? '', assignedOn: h.assignedOn, dueOn: h.dueOn ?? '', attachment: null, removeAttachment: false, existingFile: h.attachmentName });
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  async function remove(h: HomeworkItem) {
    if (!confirm(`Delete the homework “${h.title}”?`)) return;
    try {
      await dailyApi.deleteHomework(h.homeworkId);
      setList((l) => (l ?? []).filter((x) => x.homeworkId !== h.homeworkId));
    } catch (err: any) {
      setError(err.message || 'Could not delete');
    }
  }

  return (
    <div className="layout" style={{ gap: 12 }}>
      {canWrite && (
        <form className="card layout" style={{ gap: 10 }} onSubmit={submit}>
          <h3 style={{ margin: 0 }}>{editing ? 'Edit homework' : 'Set homework'}</h3>
          <label className="field">What to do<input required maxLength={200} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} placeholder="e.g. Bring three yellow things" /></label>
          <label className="field">Details for parents (optional)<textarea rows={2} maxLength={4000} value={form.details} onChange={(e) => setForm({ ...form, details: e.target.value })} /></label>
          <div className="form-row-2">
            <label className="field">Set on<input type="date" value={form.assignedOn} max={isoToday()} onChange={(e) => setForm({ ...form, assignedOn: e.target.value })} /></label>
            <label className="field">Bring by (optional)<input type="date" value={form.dueOn} min={form.assignedOn} onChange={(e) => setForm({ ...form, dueOn: e.target.value })} /></label>
          </div>
          <div className="actions" style={{ justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
            <span>
              {form.attachment ? <span className="chip on">{form.attachment.name} <button type="button" className="link-button" onClick={() => setForm({ ...form, attachment: null })}>Remove</button></span>
                : form.existingFile && !form.removeAttachment ? <span className="chip">{form.existingFile} <button type="button" className="link-button" onClick={() => setForm({ ...form, removeAttachment: true })}>Remove</button></span>
                : (
                  <label className="secondary small file-label"><Paperclip size={14} aria-hidden /> Attach a worksheet
                    <input type="file" accept="image/png,image/jpeg,application/pdf" hidden onChange={(e) => {
                      const f = e.target.files?.[0];
                      e.target.value = '';
                      if (f) readAttachment(f).then((a) => setForm((x) => ({ ...x, attachment: a }))).catch((err) => setError(err.message));
                    }} />
                  </label>
                )}
            </span>
            <span style={{ display: 'flex', gap: 8 }}>
              {editing && <button type="button" className="secondary" onClick={() => { setEditing(null); setForm(emptyForm()); }}>Cancel</button>}
              <button type="submit" className="primary" disabled={busy || !form.title.trim()}>{busy ? 'Saving…' : editing ? 'Save changes' : 'Set homework'}</button>
            </span>
          </div>
        </form>
      )}
      {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      {list === null ? (error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : <SkeletonRows rows={3} height={44} label="Loading homework" />)
        : list.length === 0 ? <div className="empty-state"><strong>No homework set in the last 45 days</strong></div>
        : (
          <div className="card layout" style={{ gap: 8 }}>
            {list.map((h) => (
              <div key={h.homeworkId} className="homework-item">
                <div className="homework-row">
                  <div style={{ minWidth: 0 }}>
                    <strong>{h.title}</strong>
                    <div className="muted small">Set {shortDate(h.assignedOn)}{h.dueOn ? ` · due ${shortDate(h.dueOn)}` : ''} · done {h.doneCount} of {h.classSize}</div>
                  </div>
                  {h.canEdit && (
                    <span style={{ display: 'flex', gap: 4 }}>
                      <button type="button" className="icon-button" aria-label={`Edit ${h.title}`} onClick={() => edit(h)}><Pencil size={16} /></button>
                      <button type="button" className="icon-button" aria-label={`Delete ${h.title}`} onClick={() => remove(h)}><Trash2 size={16} /></button>
                    </span>
                  )}
                </div>
                {h.details && <p className="homework-details">{h.details}</p>}
                {h.attachmentName && <button type="button" className="link-button" onClick={() => openPrivateFile(dailyApi.homeworkFilePath(h.homeworkId)).catch((e) => setError(e.message))}>{h.attachmentName}</button>}
              </div>
            ))}
          </div>
        )}
    </div>
  );
}
