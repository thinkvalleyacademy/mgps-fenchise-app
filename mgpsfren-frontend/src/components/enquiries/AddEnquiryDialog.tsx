import { useState } from 'react';
import { enquiryApi, type EnquiryAccess } from '../../api';
import type { Enquiry, EnquirySource } from '../../types';
import Dialog from '../ui/Dialog';
import { SOURCE, SOURCE_ORDER, STAGE, addDays, dayLabel, isoToday, shortBranch, stageOf } from './shared';

/** A walk-in, phone call or WhatsApp message, entered by the office. Warns when the number has asked before. */
export default function AddEnquiryDialog({ meta, onClose, onAdded, onOpenExisting }: {
  meta: EnquiryAccess; onClose: () => void; onAdded: (e: Enquiry) => void; onOpenExisting: (id: string) => void;
}) {
  const { access } = meta;
  const today = isoToday();
  const [f, setF] = useState({
    fullName: '', mobileNumber: '', email: '', childName: '', childDob: '', studentClass: '', source: 'WALK_IN' as EnquirySource,
    query: '', schoolId: access.headOffice ? '' : access.schoolId ?? '', nextFollowUp: addDays(today, 1)
  });
  const [same, setSame] = useState<Enquiry[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const set = (patch: Partial<typeof f>) => setF((x) => ({ ...x, ...patch }));

  function checkNumber() {
    const d = f.mobileNumber.replace(/\D/g, '');
    if (d.length < 10) { setSame([]); return; }
    enquiryApi.sameNumber(f.mobileNumber).then(setSame).catch(() => setSame([]));
  }

  async function save() {
    if (!f.fullName.trim()) { setError('Enter the parent’s name'); return; }
    if (f.mobileNumber.replace(/\D/g, '').length < 10) { setError('Enter a 10-digit mobile number'); return; }
    setBusy(true); setError(null);
    try {
      const e = await enquiryApi.create({
        fullName: f.fullName, mobileNumber: f.mobileNumber, email: f.email || undefined, childName: f.childName || undefined,
        childDob: f.childDob || undefined, studentClass: f.studentClass || undefined, source: f.source, query: f.query || undefined,
        schoolId: f.schoolId || undefined, nextFollowUp: f.nextFollowUp || undefined
      });
      onAdded(e);
    } catch (e: any) { setError(e.message || 'Could not save'); } finally { setBusy(false); }
  }

  return (
    <Dialog title="Add an enquiry" subtitle="A family who walked in, called or sent a WhatsApp message." onClose={onClose} size="md"
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="button" className="primary" disabled={busy} onClick={save}>{busy ? 'Saving…' : 'Add enquiry'}</button></>}>
      <div className="layout" style={{ gap: 14 }}>
        <div className="form-grid">
          <label className="field">Parent’s name *<input value={f.fullName} onChange={(e) => set({ fullName: e.target.value })} autoComplete="off" /></label>
          <label className="field">Mobile *<input type="tel" inputMode="numeric" value={f.mobileNumber} onChange={(e) => set({ mobileNumber: e.target.value })} onBlur={checkNumber} placeholder="98765 43210" /></label>
        </div>
        {same.length > 0 && (
          <div className="notice" role="status">
            <strong>This number has asked before.</strong>
            {same.slice(0, 3).map((x) => (
              <div key={x.id} className="enq-same">
                {dayLabel(x.createdAt)} · {x.fullName}{x.branchName ? ` · ${shortBranch(x.branchName)}` : ''} · {STAGE[stageOf(x)].label}
                <button type="button" className="link-button small" onClick={() => onOpenExisting(x.id)}>Open it</button>
              </div>
            ))}
            <span className="muted small">You can still add this one; it will be marked as a repeat.</span>
          </div>
        )}
        <div className="form-grid">
          <label className="field">Child’s name<input value={f.childName} onChange={(e) => set({ childName: e.target.value })} /></label>
          <label className="field">Child’s date of birth<input type="date" max={today} value={f.childDob} onChange={(e) => set({ childDob: e.target.value })} /></label>
        </div>
        <div className="field">Class
          <div className="chips" role="radiogroup" aria-label="Class">
            {meta.classes.map((c) => (
              <button key={c} type="button" role="radio" aria-checked={f.studentClass === c} className={`chip ${f.studentClass === c ? 'on' : ''}`}
                onClick={() => set({ studentClass: f.studentClass === c ? '' : c })}>{c}</button>
            ))}
          </div>
        </div>
        <div className="form-grid">
          <label className="field">How they heard / came
            <select value={f.source} onChange={(e) => set({ source: e.target.value as EnquirySource })}>
              {SOURCE_ORDER.map((s) => <option key={s} value={s}>{SOURCE[s]}</option>)}
            </select>
          </label>
          {access.headOffice ? (
            <label className="field">Branch
              <select value={f.schoolId} onChange={(e) => set({ schoolId: e.target.value })}>
                <option value="">Decide later</option>
                {access.branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </select>
            </label>
          ) : (
            <label className="field">Call back on
              <input type="date" min={today} value={f.nextFollowUp} onChange={(e) => set({ nextFollowUp: e.target.value })} />
            </label>
          )}
        </div>
        <label className="field">Email <span className="help">optional</span><input type="email" value={f.email} onChange={(e) => set({ email: e.target.value })} /></label>
        <label className="field">What they asked <span className="help">optional</span>
          <textarea rows={3} value={f.query} onChange={(e) => set({ query: e.target.value })} placeholder="e.g. Fees for Nursery, van from Robertsganj" />
        </label>
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}
      </div>
    </Dialog>
  );
}
