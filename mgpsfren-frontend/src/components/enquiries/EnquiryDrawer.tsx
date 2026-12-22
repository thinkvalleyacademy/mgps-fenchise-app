import { useEffect, useState } from 'react';
import { Phone, MessageCircle, Mail, UserPlus, Repeat, AlarmClock, CalendarClock, Trash2 } from 'lucide-react';
import { enquiryApi, fetchClasses, type EnquiryAccess, type EnquiryDetail, type EnquiryUpdate } from '../../api';
import type { EnquirySource, EnquiryStatus } from '../../types';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';
import StudentForm from '../students/StudentForm';
import { SOURCE, SOURCE_ORDER, STAGE, shortBranch, addDays, ageLabel, dateTime, dayLabel, isoToday, phoneLabel, splitName, stageOf, whatsappLink } from './shared';

const WORK_STAGES: EnquiryStatus[] = ['NEW', 'CONTACTED', 'VISIT_SCHEDULED', 'VISITED'];

/** One enquiry: call or message the family, move it along, log what was said, and admit the child without retyping. */
export default function EnquiryDrawer({ id, meta, onClose, onChanged, onOpen }: {
  id: string; meta: EnquiryAccess; onClose: () => void; onChanged: () => void; onOpen: (id: string) => void;
}) {
  const [d, setD] = useState<EnquiryDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [note, setNote] = useState('');
  const [closing, setClosing] = useState(false);
  const [lost, setLost] = useState('');
  const [lostOther, setLostOther] = useState('');
  const [owners, setOwners] = useState<{ userId: string; name: string }[]>([]);
  const [details, setDetails] = useState({ childName: '', childDob: '', studentClass: '', source: 'WEBSITE' as EnquirySource });
  const [admitting, setAdmitting] = useState<any[] | null>(null);
  const today = isoToday();

  function load() {
    setError(null);
    enquiryApi.detail(id).then((x) => { setD(x); fill(x); }).catch((e) => setError(e.message || 'Could not load the enquiry'));
  }
  function fill(x: EnquiryDetail) {
    const e = x.enquiry;
    setDetails({ childName: e.childName ?? '', childDob: e.childDob ?? '', studentClass: e.studentClass ?? '', source: (e.source ?? 'WEBSITE') as EnquirySource });
  }
  useEffect(load, [id]);
  useEffect(() => {
    const school = d?.enquiry.schoolId;
    if (!school || !d?.canEdit) { setOwners([]); return; }
    enquiryApi.owners(school).then(setOwners).catch(() => setOwners([]));
  }, [d?.enquiry.schoolId, d?.canEdit]);

  async function save(body: EnquiryUpdate, done?: string) {
    setSaving(true); setError(null); setMessage(null);
    try {
      const x = await enquiryApi.update(id, body);
      setD(x); fill(x); onChanged();
      if (done) setMessage(done);
      return true;
    } catch (e: any) { setError(e.message || 'Could not save'); return false; } finally { setSaving(false); }
  }

  async function startAdmission() {
    if (!meta.access.schoolId) return;
    try { setAdmitting(await fetchClasses(meta.access.schoolId)); } catch { setAdmitting([]); }
  }

  if (!d) {
    return (
      <Dialog variant="drawer" size="md" title="Enquiry" onClose={onClose}>
        {error ? <ErrorState message={error} onRetry={load} /> : <SkeletonRows rows={6} label="Loading the enquiry" />}
      </Dialog>
    );
  }

  const e = d.enquiry;
  const stage = stageOf(e);
  const open = stage !== 'ADMITTED' && stage !== 'CLOSED';
  const canAdmit = d.canEdit && open && !meta.access.headOffice && e.schoolId === meta.access.schoolId;
  const detailsChanged = details.childName !== (e.childName ?? '') || details.childDob !== (e.childDob ?? '')
    || details.studentClass !== (e.studentClass ?? '') || details.source !== (e.source ?? 'WEBSITE');

  return (
    <>
    {!admitting && <Dialog variant="drawer" size="md" title={e.fullName}
      subtitle={`${dayLabel(e.createdAt)} · ${SOURCE[(e.source ?? 'WEBSITE') as EnquirySource]}${e.branchName ? ` · ${shortBranch(e.branchName)}` : ' · not routed yet'}`}
      onClose={onClose}
      footer={canAdmit ? (
        <button type="button" className="primary" onClick={startAdmission}><UserPlus size={16} aria-hidden /> Admit {e.childName ? splitName(e.childName).firstName : 'the child'}</button>
      ) : undefined}>
      <div className="layout enq-drawer" style={{ gap: 16 }}>
        <div className="enq-flags">
          <span className={`status-pill ${STAGE[stage].pill}`}>{STAGE[stage].label}</span>
          {e.firstResponseOverdue && <span className="badge critical"><AlarmClock size={13} aria-hidden /> Not called back · {ageLabel(e.ageDays)}</span>}
          {e.followUpDue && <span className="badge warning"><CalendarClock size={13} aria-hidden /> Follow-up due {dayLabel(e.nextFollowUp)}</span>}
          {e.duplicateOf && <span className="badge"><Repeat size={13} aria-hidden /> Repeat enquiry</span>}
        </div>

        <div className="enq-contact">
          <a className="secondary small" href={`tel:+91${e.mobileNumber}`}><Phone size={15} aria-hidden /> {phoneLabel(e.mobileNumber)}</a>
          <a className="secondary small" href={whatsappLink(e.mobileNumber)} target="_blank" rel="noreferrer"><MessageCircle size={15} aria-hidden /> WhatsApp</a>
          {e.email && <a className="secondary small" href={`mailto:${e.email}`}><Mail size={15} aria-hidden /> Email</a>}
        </div>

        <div className="enq-facts">
          <div><span>Child</span><strong>{e.childName || '—'}{e.childDob ? ` · born ${dayLabel(e.childDob)} ${e.childDob.slice(0, 4)}` : ''}</strong></div>
          <div><span>Class</span><strong>{e.studentClass || 'Not decided'}</strong></div>
          <div><span>Following up</span><strong>{e.ownerName || 'No one yet'}</strong></div>
          <div><span>Next call</span><strong>{e.nextFollowUp ? dayLabel(e.nextFollowUp) : '—'}</strong></div>
        </div>
        {e.query && <p className="enq-question">“{e.query}”</p>}
        {stage === 'CLOSED' && e.lostReason && <p className="muted" style={{ margin: 0 }}>Closed: {e.lostReason}</p>}
        {stage === 'ADMITTED' && <p className="notice" style={{ margin: 0 }}>Admitted{e.convertedAt ? ` on ${dayLabel(e.convertedAt)}` : ''}. The child’s record is in Student Management.</p>}
        {message && <p className="notice" role="status" style={{ margin: 0 }}>{message}</p>}
        {error && <p className="error" role="alert" style={{ margin: 0 }}>{error}</p>}

        {d.canEdit && open && (
          <section className="enq-section">
            <h4>Stage</h4>
            <div className="chips" role="radiogroup" aria-label="Stage">
              {WORK_STAGES.map((s) => (
                <button key={s} type="button" role="radio" aria-checked={stage === s} disabled={saving} className={`chip ${stage === s ? 'on' : ''}`}
                  onClick={() => stage !== s && save({ status: s }, `Moved to ${STAGE[s].label}.`)}>{STAGE[s].label}</button>
              ))}
              <button type="button" className={`chip ${closing ? 'on' : ''}`} onClick={() => setClosing((c) => !c)}>Not joining…</button>
            </div>
            {closing && (
              <div className="enq-close">
                <div className="chips" role="radiogroup" aria-label="Why not">
                  {meta.lostReasons.map((r) => (
                    <button key={r} type="button" role="radio" aria-checked={lost === r} className={`chip small ${lost === r ? 'on' : ''}`} onClick={() => setLost(r)}>{r}</button>
                  ))}
                </div>
                {lost === 'Other' && <input value={lostOther} onChange={(x) => setLostOther(x.target.value)} placeholder="What happened?" maxLength={250} />}
                <button type="button" className="danger-button small" disabled={saving || !lost || (lost === 'Other' && !lostOther.trim())}
                  onClick={async () => { if (await save({ status: 'CLOSED', lostReason: lost === 'Other' ? lostOther.trim() : lost }, 'Closed.')) setClosing(false); }}>
                  Close as not joining
                </button>
              </div>
            )}

            <h4>Next call</h4>
            <div className="enq-row">
              <input type="date" min={today} value={e.nextFollowUp ?? ''} onChange={(x) => save({ nextFollowUp: x.target.value }, 'Follow-up date saved.')} aria-label="Next follow-up date" />
              {[['Tomorrow', 1], ['In 3 days', 3], ['Next week', 7]].map(([l, n]) => (
                <button key={l} type="button" className="chip small" disabled={saving} onClick={() => save({ nextFollowUp: addDays(today, n as number) }, 'Follow-up date saved.')}>{l}</button>
              ))}
            </div>

            {e.schoolId && (
              <>
                <h4>Who follows up</h4>
                <select value={e.ownerUserId ?? ''} disabled={saving} onChange={(x) => save({ ownerUserId: x.target.value }, 'Saved.')} aria-label="Who follows up">
                  <option value="">No one yet</option>
                  {owners.map((o) => <option key={o.userId} value={o.userId}>{o.name}</option>)}
                </select>
              </>
            )}

            <h4>Log a call or note</h4>
            <textarea rows={2} maxLength={1000} value={note} onChange={(x) => setNote(x.target.value)} placeholder="e.g. Spoke to mother, visiting Saturday 10 am with grandfather" />
            <div><button type="button" className="secondary small" disabled={saving || !note.trim()} onClick={async () => { if (await save({ note }, 'Note saved.')) setNote(''); }}>Save note</button></div>
          </section>
        )}

        {d.canEdit && open && (
          <details className="enq-section">
            <summary>Child and class details</summary>
            <div className="form-grid" style={{ marginTop: 10 }}>
              <label className="field">Child’s name<input value={details.childName} onChange={(x) => setDetails({ ...details, childName: x.target.value })} /></label>
              <label className="field">Date of birth<input type="date" max={today} value={details.childDob} onChange={(x) => setDetails({ ...details, childDob: x.target.value })} /></label>
              <label className="field">Class
                <select value={details.studentClass} onChange={(x) => setDetails({ ...details, studentClass: x.target.value })}>
                  <option value="">Not decided</option>
                  {meta.classes.map((c) => <option key={c} value={c}>{c}</option>)}
                </select>
              </label>
              <label className="field">How they heard / came
                <select value={details.source} onChange={(x) => setDetails({ ...details, source: x.target.value as EnquirySource })}>
                  {SOURCE_ORDER.map((s) => <option key={s} value={s}>{SOURCE[s]}</option>)}
                </select>
              </label>
            </div>
            <button type="button" className="secondary small" disabled={saving || !detailsChanged} style={{ marginTop: 10 }}
              onClick={() => save({ childName: details.childName, childDob: details.childDob, studentClass: details.studentClass, source: details.source }, 'Details saved.')}>Save details</button>
          </details>
        )}

        {d.canAssignBranch && open && (
          <section className="enq-section">
            <h4>Branch</h4>
            <select value={e.schoolId ?? ''} disabled={saving} aria-label="Branch"
              onChange={(x) => x.target.value && save({ schoolId: x.target.value }, 'Sent to the branch. Its office has been told.')}>
              {!e.schoolId && <option value="">Choose the branch…</option>}
              {meta.access.branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </section>
        )}

        {d.repeats.length > 0 && (
          <section className="enq-section">
            <h4>Same number</h4>
            <div className="list-rows">
              {d.repeats.map((r) => (
                <div key={r.id}>
                  <span>{dayLabel(r.createdAt)} · {r.fullName}{r.branchName ? ` · ${shortBranch(r.branchName)}` : ''}</span>
                  <button type="button" className="link-button small" onClick={() => onOpen(r.id)}>{STAGE[stageOf(r)].label}</button>
                </div>
              ))}
            </div>
          </section>
        )}

        <section className="enq-section">
          <h4>History</h4>
          <ol className="enq-history">
            {d.history.map((h, i) => (
              <li key={i}>
                <span className="muted small">{dateTime(h.at)}{h.byName ? ` · ${h.byName}` : ''}</span>
                <span>{h.text}</span>
              </li>
            ))}
            {d.history.length === 0 && <li><span className="muted small">{dateTime(e.createdAt)}</span><span>Enquiry received</span></li>}
          </ol>
        </section>

        {d.canAssignBranch && (
          <div>
            <button type="button" className="link-button small" style={{ color: 'var(--critical-text)' }}
              onClick={async () => {
                if (!window.confirm(`Delete the enquiry from ${e.fullName}? Only for spam or test entries.`)) return;
                try { await enquiryApi.remove(e.id); onChanged(); onClose(); } catch (x: any) { setError(x.message); }
              }}><Trash2 size={13} aria-hidden /> Delete (spam or test)</button>
          </div>
        )}
      </div>
    </Dialog>}

      {admitting && meta.access.schoolId && (
        <StudentForm schoolId={meta.access.schoolId} classes={admitting} enquiryId={e.id} title={`Admit from enquiry · ${e.fullName}`}
          initial={{
            ...splitName(e.childName),
            dateOfBirth: e.childDob ?? '',
            classId: admitting.find((c: any) => (c.name ?? '').toLowerCase() === (e.studentClass ?? '').toLowerCase())?.classId ?? '',
            parentName: e.fullName, parentPhone: e.mobileNumber, email: e.email ?? ''
          }}
          onClose={() => setAdmitting(null)}
          onSaved={(m) => { setAdmitting(null); setMessage(`${m} The enquiry is marked admitted.`); load(); onChanged(); }} />
      )}
    </>
  );
}
