import { useEffect, useState } from 'react';
import { Paperclip, X } from 'lucide-react';
import {
  postAnnouncement,
  templateApi,
  updateAnnouncement,
  type Announcement,
  type AnnouncementInput,
  type FileUpload,
  type MessageTemplate
} from '../../api';
import Dialog from '../ui/Dialog';
import { AUDIENCES } from './NoticeBoard';
import { MAX_FILE_MB, STARTER_TEMPLATES, readAttachment, unfilled } from './templates';

/** Teachers post to the parents of their own classes; admins and principals can post school-wide. */
const CLASS_AUDIENCES = [
  { value: 'PARENT', label: 'Parents of the class' },
  { value: '', label: 'Everyone in the class' }
];

type Form = {
  title: string; body: string; titleHi: string; bodyHi: string; hindi: boolean;
  audienceRole: string; classId: string; later: boolean; publishAt: string; expiresOn: string; pinned: boolean;
};

function localNow(offsetMinutes = 0): string {
  const d = new Date(Date.now() + offsetMinutes * 60000);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}

const DRAFT_KEY = 'mgps.noticeDraft';

/** The assistant hands a draft over here; the next new notice form opens with it filled in. */
export function stashNoticeDraft(d: { audience: string; title: string; body: string; titleHi?: string; bodyHi?: string }) {
  try { sessionStorage.setItem(DRAFT_KEY, JSON.stringify(d)); } catch { /* private mode: the form just opens empty */ }
}

export function hasNoticeDraft(): boolean {
  try { return !!sessionStorage.getItem(DRAFT_KEY); } catch { return false; }
}

// Read here, cleared once the form is on screen (React may run a state initialiser twice).
function peekNoticeDraft(): { audience?: string; title?: string; body?: string; titleHi?: string; bodyHi?: string } | null {
  try {
    const raw = sessionStorage.getItem(DRAFT_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch { return null; }
}

/** Write or edit a notice: template, Hindi version, who it goes to, when, until when, pin and one file. */
export default function ComposeNotice({ schoolId, schoolWide, classes, editing, onClose, onSaved }: {
  schoolId: string; schoolWide: boolean; classes: { classId: string; name: string }[];
  editing: Announcement | null; onClose: () => void; onSaved: (a: Announcement) => void;
}) {
  const sent = !!editing && editing.published !== false;
  const [form, setForm] = useState<Form>(() => editing ? {
    title: editing.title, body: editing.body, titleHi: editing.titleHi ?? '', bodyHi: editing.bodyHi ?? '',
    hindi: !!(editing.titleHi || editing.bodyHi), audienceRole: editing.audienceRole ?? '', classId: editing.classId ?? '',
    later: editing.published === false, publishAt: editing.publishAt?.slice(0, 16) ?? '', expiresOn: editing.expiresAt?.slice(0, 10) ?? '',
    pinned: !!editing.pinned
  } : ((d) => ({
    title: d?.title ?? '', body: d?.body ?? '', titleHi: d?.titleHi ?? '', bodyHi: d?.bodyHi ?? '', hindi: !!(d?.titleHi || d?.bodyHi),
    // Teachers post to their class's parents; school-wide posters keep the audience the draft suggests.
    audienceRole: schoolWide ? (d?.audience ?? '') : 'PARENT', classId: schoolWide ? '' : classes[0]?.classId ?? '',
    later: false, publishAt: '', expiresOn: '', pinned: false
  }))(editing ? null : peekNoticeDraft()));
  const [fromAssistant] = useState(() => !editing && !!form.title);
  useEffect(() => { if (!editing) { try { sessionStorage.removeItem(DRAFT_KEY); } catch { /* nothing to clear */ } } }, [editing]);
  const [file, setFile] = useState<FileUpload | null>(null);
  const [dropFile, setDropFile] = useState(false);
  const [saved, setSaved] = useState<MessageTemplate[]>([]);
  const [templateName, setTemplateName] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { templateApi.list(schoolId).then(setSaved).catch(() => setSaved([])); }, [schoolId]);

  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));
  const blanks = unfilled(form.title, form.body, form.hindi ? form.titleHi : '', form.hindi ? form.bodyHi : '');

  function applyTemplate(id: string) {
    if (!id) return;
    const t = STARTER_TEMPLATES.find((x) => `starter:${x.id}` === id) ?? saved.find((x) => `saved:${x.templateId}` === id);
    if (!t) return;
    if ((form.title || form.body) && !window.confirm('Replace what you have written with this template?')) return;
    set({ title: t.title, body: t.body, titleHi: t.titleHi ?? '', bodyHi: t.bodyHi ?? '', hindi: !!(t.titleHi || t.bodyHi) });
    setNote(unfilled(t.title, t.body).length ? 'Replace the words in {braces} before sending.' : null);
  }

  async function pickFile(f: File | undefined) {
    setError(null);
    if (!f) return;
    try {
      setFile(await readAttachment(f));
      setDropFile(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not attach the file');
    }
  }

  async function saveTemplate() {
    if (!templateName?.trim()) return;
    setError(null);
    try {
      const t = await templateApi.create({ schoolId, name: templateName.trim(), title: form.title, body: form.body,
        titleHi: form.hindi ? form.titleHi : undefined, bodyHi: form.hindi ? form.bodyHi : undefined });
      setSaved((l) => [...l, t].sort((a, b) => a.name.localeCompare(b.name)));
      setTemplateName(null);
      setNote(`Saved as the template “${t.name}”.`);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save the template');
    }
  }

  async function removeTemplate(t: MessageTemplate) {
    if (!window.confirm(`Delete the template “${t.name}”?`)) return;
    try {
      await templateApi.remove(t.templateId);
      setSaved((l) => l.filter((x) => x.templateId !== t.templateId));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not delete the template');
    }
  }

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    if (blanks.length) { setError(`Fill in ${blanks.map((b) => `{${b}}`).join(', ')} first.`); return; }
    if (form.later && (!form.publishAt || form.publishAt <= localNow())) { setError('Pick a time in the future, or choose “Now”.'); return; }
    if (!schoolWide && !form.classId) { setError('Choose one of your classes.'); return; }
    const payload: AnnouncementInput = {
      schoolId,
      title: form.title.trim(),
      body: form.body.trim(),
      titleHi: form.hindi ? form.titleHi.trim() || undefined : undefined,
      bodyHi: form.hindi ? form.bodyHi.trim() || undefined : undefined,
      audienceRole: form.audienceRole || undefined,
      classId: form.classId || undefined,
      publishAt: form.later ? `${form.publishAt}:00` : undefined,
      expiresAt: form.expiresOn ? `${form.expiresOn}T23:59:59` : undefined,
      pinned: form.pinned,
      attachment: file ?? undefined,
      removeAttachment: dropFile || undefined
    };
    setBusy(true);
    try {
      onSaved(editing ? await updateAnnouncement(editing.announcementId, payload) : await postAnnouncement(payload));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save the notice');
    } finally {
      setBusy(false);
    }
  }

  const currentFile = file?.name ?? (!dropFile ? editing?.attachmentName : null);
  const minDate = localNow().slice(0, 10);

  return (
    <Dialog title={editing ? 'Edit notice' : 'New notice'} onClose={onClose} size="lg"
      subtitle={sent ? 'Changes show on the board and in everyone’s copy. Nobody is alerted again.'
        : fromAssistant ? 'Drafted by the assistant. Check every word, date and amount before you post.' : undefined}
      footer={(
        <>
          {templateName === null
            ? <button type="button" className="link-button" disabled={!form.title || !form.body} onClick={() => setTemplateName(form.title)}>Save as template</button>
            : (
              <span className="compose-save-template">
                <input value={templateName} onChange={(e) => setTemplateName(e.target.value)} maxLength={120} aria-label="Template name" placeholder="Template name" />
                <button type="button" className="secondary small" onClick={saveTemplate}>Save</button>
                <button type="button" className="link-button" onClick={() => setTemplateName(null)}>Cancel</button>
              </span>
            )}
          <span style={{ flex: 1 }} />
          <button type="button" className="secondary" onClick={onClose}>Cancel</button>
          <button type="submit" form="compose-notice" className="primary" disabled={busy}>
            {busy ? 'Saving…' : editing ? 'Save changes' : form.later ? 'Schedule' : 'Post notice'}
          </button>
        </>
      )}>
      <form id="compose-notice" className="compose" onSubmit={submit}>
        {!editing && (
          <label className="field">Start from a template
            <select value="" onChange={(e) => applyTemplate(e.target.value)}>
              <option value="">Choose…</option>
              <optgroup label="Ready-made">
                {STARTER_TEMPLATES.map((t) => <option key={t.id} value={`starter:${t.id}`}>{t.name}</option>)}
              </optgroup>
              {saved.length > 0 && (
                <optgroup label="Saved by your school">
                  {saved.map((t) => <option key={t.templateId} value={`saved:${t.templateId}`}>{t.name}</option>)}
                </optgroup>
              )}
            </select>
          </label>
        )}
        {!editing && saved.length > 0 && (
          <details className="compose-templates">
            <summary>Manage saved templates ({saved.length})</summary>
            <ul>{saved.map((t) => <li key={t.templateId}><span>{t.name}</span><button type="button" className="link-button danger-text" onClick={() => removeTemplate(t)}>Delete</button></li>)}</ul>
          </details>
        )}
        {note && <p className="hint" style={{ margin: 0 }}>{note}</p>}

        <label className="field">Title<input value={form.title} maxLength={200} onChange={(e) => set({ title: e.target.value })} required /></label>
        <label className="field">Message<textarea rows={5} value={form.body} onChange={(e) => set({ body: e.target.value })} required /></label>

        <label className="check"><input type="checkbox" checked={form.hindi} onChange={(e) => set({ hindi: e.target.checked })} /> Add a Hindi version (shown to parents who chose Hindi)</label>
        {form.hindi && (
          <div className="compose-hindi" lang="hi">
            <label className="field">शीर्षक (Hindi title)<input value={form.titleHi} maxLength={200} onChange={(e) => set({ titleHi: e.target.value })} /></label>
            <label className="field">संदेश (Hindi message)<textarea rows={4} value={form.bodyHi} onChange={(e) => set({ bodyHi: e.target.value })} /></label>
          </div>
        )}

        <div className="form-row-2">
          <label className="field">Send to
            <select value={form.audienceRole} disabled={sent} onChange={(e) => set({ audienceRole: e.target.value })}>
              {(schoolWide ? AUDIENCES : CLASS_AUDIENCES).map((a) => <option key={a.value} value={a.value}>{a.label}</option>)}
            </select>
          </label>
          <label className="field">{schoolWide ? 'Class (optional)' : 'Class'}
            <select value={form.classId} disabled={sent} onChange={(e) => set({ classId: e.target.value })} required={!schoolWide}>
              {schoolWide && <option value="">All classes</option>}
              {!schoolWide && classes.length === 0 && <option value="">No classes assigned to you</option>}
              {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
            </select>
          </label>
        </div>
        {sent && <p className="hint" style={{ margin: 0 }}>Already sent, so who it went to stays the same.</p>}

        <div className="form-row-2">
          {!sent ? (
            <div className="field">
              <span>When</span>
              <div className="chips">
                <button type="button" className={`chip ${!form.later ? 'on' : ''}`} onClick={() => set({ later: false })}>Now</button>
                <button type="button" className={`chip ${form.later ? 'on' : ''}`} onClick={() => set({ later: true, publishAt: form.publishAt || localNow(60).slice(0, 14) + '00' })}>Later</button>
              </div>
              {form.later && <input type="datetime-local" value={form.publishAt} min={localNow()} onChange={(e) => set({ publishAt: e.target.value })} aria-label="Send at" />}
            </div>
          ) : <span />}
          <label className="field">Show until (optional)
            <input type="date" value={form.expiresOn} min={form.later && form.publishAt ? form.publishAt.slice(0, 10) : minDate} onChange={(e) => set({ expiresOn: e.target.value })} />
          </label>
        </div>

        <label className="check"><input type="checkbox" checked={form.pinned} onChange={(e) => set({ pinned: e.target.checked })} /> Pin to the top of the board</label>

        <div className="field">
          <span>Attachment (photo or PDF, up to {MAX_FILE_MB} MB)</span>
          {currentFile ? (
            <span className="compose-file"><Paperclip size={14} aria-hidden /> {currentFile}
              <button type="button" className="icon-button" aria-label="Remove the attachment" onClick={() => { setFile(null); if (editing?.attachmentName) setDropFile(true); }}><X size={14} /></button>
            </span>
          ) : (
            <input type="file" accept="image/png,image/jpeg,image/gif,image/webp,application/pdf" onChange={(e) => pickFile(e.target.files?.[0])} />
          )}
        </div>

        {blanks.length > 0 && <p className="notice" style={{ margin: 0 }}>Still to fill in: {blanks.map((b) => `{${b}}`).join(', ')}</p>}
        {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      </form>
    </Dialog>
  );
}
