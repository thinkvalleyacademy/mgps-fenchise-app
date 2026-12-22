import { useEffect, useMemo, useState } from 'react';
import { Download, ExternalLink, FileWarning, FileText } from 'lucide-react';
import {
  deleteTimetableDocument,
  fetchTimetableDocuments,
  fetchVisibleClasses,
  resolveLogoUrl,
  uploadTimetableDocument,
  type TimetableDocument
} from '../api';

const MAX_BYTES = 10 * 1024 * 1024;
const ACCEPT = 'image/png,image/jpeg,image/webp,application/pdf';

function readAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(new Error('Could not read the file'));
    reader.readAsDataURL(file);
  });
}

/**
 * Simple timetable: the school uploads a picture or PDF of the timetable per class
 * (or one for the whole school); teachers, parents and students just view it.
 */
/**
 * A PDF or picture with a way out. Phones and browsers without a PDF viewer get Open and Download
 * instead of a blank frame (#72), and a file that has gone missing says so.
 */
export function DocPreview({ url, title, contentType, fileName, open: startOpen = true }: { url: string; title: string; contentType?: string | null; fileName?: string | null; open?: boolean }) {
  const [open, setOpen] = useState(startOpen);
  const isImage = (contentType ?? '').startsWith('image/');
  const [state, setState] = useState<'checking' | 'ok' | 'missing'>('checking');
  const inline = typeof navigator !== 'undefined' && (navigator as any).pdfViewerEnabled === true
    && typeof window !== 'undefined' && !window.matchMedia('(max-width: 700px)').matches;

  useEffect(() => {
    let live = true;
    setState('checking');
    // Ask for one byte: only "not found" counts as missing. Edges may refuse probes the browser itself would be served.
    fetch(url, { headers: { Range: 'bytes=0-0' } })
      .then((r) => { if (live) setState(r.status === 404 || r.status === 410 ? 'missing' : 'ok'); })
      .catch(() => { if (live) setState('ok'); });
    return () => { live = false; };
  }, [url]);

  const links = (
    <div className="doc-preview-links">
      <a className="secondary small button-link" href={url} target="_blank" rel="noreferrer"><ExternalLink size={14} aria-hidden /> Open</a>
      <a className="secondary small button-link" href={url} download={fileName || `${title}.pdf`}><Download size={14} aria-hidden /> Download</a>
    </div>
  );

  if (state === 'missing') {
    return (
      <div className="doc-preview doc-preview-error" role="alert">
        <FileWarning size={22} aria-hidden />
        <div><strong>This file can't be found</strong><p className="muted small">It may have been removed. Ask the school office to upload it again.</p></div>
      </div>
    );
  }
  if (isImage) {
    return (
      <a href={url} target="_blank" rel="noreferrer">
        <img src={url} alt={title} className="timetable-doc-image" onError={() => setState('missing')} />
      </a>
    );
  }
  const card = (
    <div className="doc-preview doc-preview-card">
      <FileText size={22} aria-hidden />
      <div><strong>{title}</strong><p className="muted small">PDF · open it in your phone's viewer or save a copy.</p></div>
      {links}
    </div>
  );
  if (!inline || state === 'checking') return card;
  if (!open) {
    return (
      <div className="doc-preview doc-preview-card">
        <FileText size={22} aria-hidden />
        <div><strong>{title}</strong><p className="muted small">PDF</p></div>
        <div className="doc-preview-links">
          <button type="button" className="secondary small" onClick={() => setOpen(true)}>Preview here</button>
          {links}
        </div>
      </div>
    );
  }
  return (
    <object data={`${url}#toolbar=0&navpanes=0`} type="application/pdf" className="timetable-doc-pdf" aria-label={title}>
      {card}
    </object>
  );
}

export default function TimetableUploadsModule({ schoolId, canManage, embedded }: { schoolId: string; canManage: boolean; embedded?: boolean }) {
  const [classes, setClasses] = useState<any[]>([]);
  const [docs, setDocs] = useState<TimetableDocument[]>([]);
  const [filterClassId, setFilterClassId] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const [title, setTitle] = useState('');
  const [classId, setClassId] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [uploading, setUploading] = useState(false);
  const [fileInputKey, setFileInputKey] = useState(0);

  const classNames = useMemo(() => {
    const map: Record<string, string> = {};
    classes.forEach((c) => { map[c.classId] = c.name; });
    return map;
  }, [classes]);

  function load() {
    setLoading(true);
    setError(null);
    fetchTimetableDocuments(schoolId, filterClassId || undefined)
      .then(setDocs)
      .catch((err) => setError(err.message || 'Could not load timetables'))
      .finally(() => setLoading(false));
  }

  useEffect(() => {
    fetchVisibleClasses(schoolId).then(setClasses).catch(() => setClasses([]));
  }, [schoolId]);

  useEffect(load, [schoolId, filterClassId]);

  async function handleUpload(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setMessage(null);
    if (!file) { setError('Choose an image or PDF of the timetable.'); return; }
    if (file.size > MAX_BYTES) { setError('File is larger than 10 MB.'); return; }
    setUploading(true);
    try {
      const dataUrl = await readAsDataUrl(file);
      const fallbackTitle = classId ? `${classNames[classId] ?? 'Class'} timetable` : 'School timetable';
      await uploadTimetableDocument({
        schoolId,
        classId: classId || null,
        title: title.trim() || fallbackTitle,
        fileName: file.name,
        dataUrl
      });
      setTitle('');
      setFile(null);
      setFileInputKey((k) => k + 1);
      setMessage('Timetable uploaded.');
      load();
    } catch (err: any) {
      setError(err.message || 'Upload failed');
    } finally {
      setUploading(false);
    }
  }

  async function handleDelete(id: string) {
    if (!window.confirm('Remove this timetable?')) return;
    try {
      await deleteTimetableDocument(id);
      load();
    } catch (err: any) {
      setError(err.message || 'Could not delete');
    }
  }

  return (
    <section className={embedded ? 'card' : 'module-panel'}>
      <div className="module-header">
        <div>
          {!embedded && <p className="section-label">Timetable</p>}
          <h2>Timetable files</h2>
          {embedded && <p className="muted small">Photos or PDFs of printed timetables and date sheets, kept for reference.</p>}
        </div>
        <span className="badge">{docs.length} file{docs.length === 1 ? '' : 's'}</span>
      </div>

      {canManage && (
        <form onSubmit={handleUpload} className="card-form-wrap" style={{ marginBottom: 24 }}>
          <div className="form-grid">
            <label>Class
              <select value={classId} onChange={(e) => setClassId(e.target.value)}>
                <option value="">Whole school</option>
                {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
              </select>
            </label>
            <label>Title
              <input value={title} placeholder="e.g. LKG timetable 2026-27" onChange={(e) => setTitle(e.target.value)} />
            </label>
            <label>File (image or PDF, max 10 MB)
              <input key={fileInputKey} type="file" accept={ACCEPT} onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
            </label>
          </div>
          <div className="actions" style={{ marginTop: 12 }}>
            <button type="submit" className="primary" disabled={uploading}>{uploading ? 'Uploading…' : 'Upload timetable'}</button>
          </div>
        </form>
      )}

      <div className="form-grid" style={{ marginBottom: 16 }}>
        <label>Show
          <select value={filterClassId} onChange={(e) => setFilterClassId(e.target.value)}>
            <option value="">All my timetables</option>
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
        </label>
      </div>

      {error && <p className="error-text">{error}</p>}
      {message && <p className="hint">{message}</p>}

      {loading ? (
        <p className="hint">Loading timetables…</p>
      ) : docs.length === 0 ? (
        <div className="empty-state">
          <strong>No timetable uploaded yet.</strong>
          <p>{canManage ? 'Upload a photo or PDF of the timetable above.' : 'Your school has not shared a timetable yet.'}</p>
        </div>
      ) : (
        <div className="timetable-docs">
          {docs.map((doc, i) => {
            const url = resolveLogoUrl(doc.fileUrl);
            return (
              <article key={doc.id} className="card timetable-doc">
                <div className="timetable-doc-head">
                  <div>
                    <strong>{doc.title}</strong>
                    <div className="hint">
                      {doc.classId ? classNames[doc.classId] ?? 'Class' : 'Whole school'}
                      {doc.createdAt ? ` · ${new Date(doc.createdAt).toLocaleDateString()}` : ''}
                    </div>
                  </div>
                  <div className="actions">
                    <a className="secondary small button-link" href={url} target="_blank" rel="noreferrer">Open</a>
                    {canManage && (
                      <button type="button" className="secondary small error-text" onClick={() => handleDelete(doc.id)}>Delete</button>
                    )}
                  </div>
                </div>
                <DocPreview url={url ?? doc.fileUrl} title={doc.title} contentType={doc.contentType} fileName={(doc as any).fileName} open={i === 0} />
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}
