import MaskedPhone from '../ui/MaskedPhone';
import { SkeletonRows } from '../ui/States';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Search, HandCoins, Plus, BadgePercent, Users } from 'lucide-react';
import {
  applyFeeDiscount, assignFeeToStudent, fetchClasses, fetchFeeReport, fetchFeeStructures, fetchStudentFees, fetchStudents, type FeeDueRow
} from '../../api';
import { Meter, inr, pct } from '../ui/charts';
import Dialog from '../ui/Dialog';
import BulkFeeCollectionModal from '../BulkFeeCollectionModal';
import { initials } from '../AppNav';

type Filter = 'due' | 'all' | 'clear';

const idOf = (s: any): string => s.studentId || s.id;
const nameOf = (s: any) => `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();

/** One fee line's money, whichever shape the API returned. */
export function lineMoney(sf: any) {
  const dueSoFar = Number(sf.totalDueTillDate ?? sf.amountDue ?? 0);
  const paid = Number(sf.amountPaid ?? 0);
  const discount = Number(sf.discountAmount ?? 0);
  const fine = Number(sf.fineAccrued ?? 0);
  const balance = Number(sf.outstandingBalance ?? Math.max(0, dueSoFar + fine - paid - discount));
  const months = Number(sf.totalMonthsInSession ?? 12);
  const fullSession = sf.recurrenceType === 'MONTHLY' ? Number(sf.amountDue ?? 0) * months : Number(sf.amountDue ?? 0);
  return { dueSoFar, paid, discount, fine, balance, fullSession, months };
}

const STATUS_TEXT: Record<string, string> = { PAID: 'Paid', PARTIAL: 'Part paid', PENDING: 'Due', OVERDUE: 'Overdue', UNPAID: 'Due', DUE: 'Due', WAIVED: 'Waived' };
const statusClass = (s?: string) => (s === 'PAID' || s === 'WAIVED' ? 'paid' : s === 'PARTIAL' ? 'partial' : 'due');

export default function FeeCollection({ schoolId, yearId, focusStudentId, onFocused }: {
  schoolId: string; yearId: string; focusStudentId: string | null; onFocused: () => void;
}) {
  const [students, setStudents] = useState<any[]>([]);
  const [classes, setClasses] = useState<any[]>([]);
  const [dues, setDues] = useState<Map<string, FeeDueRow>>(new Map());
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [classFilter, setClassFilter] = useState('');
  const [filter, setFilter] = useState<Filter>('due');
  const [selected, setSelected] = useState<any | null>(null);
  const [fees, setFees] = useState<any[] | null>(null);
  const panelRef = useRef<HTMLElement>(null);
  const [error, setError] = useState<string | null>(null);
  const [discountFor, setDiscountFor] = useState<any | null>(null);
  const [showAddFee, setShowAddFee] = useState(false);
  const [showCollect, setShowCollect] = useState(false);

  const className = useCallback((classId?: string) => classes.find((c) => c.classId === classId)?.name ?? '—', [classes]);

  // Whether we actually know who owes. Without it, never claim a child is "Paid up".
  const [duesKnown, setDuesKnown] = useState(false);
  const loadDues = useCallback(() => fetchFeeReport(schoolId, yearId)
    .then((r) => { setDues(new Map(r.dues.map((d) => [d.studentId, d]))); setDuesKnown(!r.individualsHidden); })
    .catch(() => { setDues(new Map()); setDuesKnown(false); }), [schoolId, yearId]);

  useEffect(() => {
    setLoading(true);
    Promise.all([fetchStudents(schoolId), fetchClasses(schoolId), loadDues()])
      .then(([s, c]) => { setStudents(s); setClasses(c); })
      .catch(() => setError('Could not load students.'))
      .finally(() => setLoading(false));
  }, [schoolId, loadDues]);

  const openStudent = useCallback(async (s: any) => {
    setSelected(s);
    // On phones the student's fees sit below the list: bring them into view.
    if (window.matchMedia('(max-width: 960px)').matches) {
      requestAnimationFrame(() => panelRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }));
    }
    setFees(null);
    try {
      const list = await fetchStudentFees(idOf(s), yearId);
      // Stable order: monthly fees first, then by name, so lines don't jump after a save.
      setFees([...list].sort((a: any, b: any) =>
        Number(b.recurrenceType === 'MONTHLY') - Number(a.recurrenceType === 'MONTHLY')
        || String(a.feeCategoryName ?? '').localeCompare(String(b.feeCategoryName ?? ''))));
    } catch {
      setError('Could not load this student’s fees.');
      setFees([]);
    }
  }, [yearId]);

  // Arriving from Overview / Dues with a student to open.
  useEffect(() => {
    if (!focusStudentId || students.length === 0) return;
    const s = students.find((x) => idOf(x) === focusStudentId);
    if (s) { setFilter('all'); openStudent(s); }
    onFocused();
  }, [focusStudentId, students, openStudent, onFocused]);

  useEffect(() => { if (selected) openStudent(selected); }, [yearId]); // eslint-disable-line react-hooks/exhaustive-deps

  const visible = useMemo(() => {
    const q = search.trim().toLowerCase();
    return students
      .filter((s) => !classFilter || s.classId === classFilter)
      .filter((s) => filter === 'all' || !duesKnown || (filter === 'due' ? dues.has(idOf(s)) : !dues.has(idOf(s))))
      .filter((s) => !q || nameOf(s).toLowerCase().includes(q) || (s.admissionNumber ?? '').toLowerCase().includes(q) || (s.parentPhone ?? '').includes(q))
      .sort((a, b) => (dues.get(idOf(b))?.outstanding ?? 0) - (dues.get(idOf(a))?.outstanding ?? 0) || nameOf(a).localeCompare(nameOf(b)));
  }, [students, search, classFilter, filter, dues, duesKnown]);

  async function refreshAfterChange() {
    if (selected) await openStudent(selected);
    await loadDues();
  }

  const totals = useMemo(() => {
    const t = { dueSoFar: 0, paid: 0, discount: 0, balance: 0, fine: 0 };
    (fees ?? []).forEach((sf) => { const m = lineMoney(sf); t.dueSoFar += m.dueSoFar; t.paid += m.paid; t.discount += m.discount; t.balance += m.balance; t.fine += m.fine; });
    return t;
  }, [fees]);

  return (
    <div className="fee-collect">
      {/* ------------------------------------------------ student picker */}
      <aside className="pick-panel" aria-label="Students">
        <div className="pick-tools">
          <div className="search-input">
            <Search size={16} aria-hidden />
            <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search name, admission no., phone" aria-label="Search students" />
          </div>
          <select value={classFilter} onChange={(e) => setClassFilter(e.target.value)} aria-label="Class">
            <option value="">All classes</option>
            {classes.map((c) => <option key={c.classId} value={c.classId}>{c.name}</option>)}
          </select>
          {duesKnown && <div className="chips" role="radiogroup" aria-label="Show">
            {([['due', 'Owe fees'], ['all', 'Everyone'], ['clear', 'Paid up']] as [Filter, string][]).map(([k, label]) => (
              <button key={k} type="button" role="radio" aria-checked={filter === k} className={`chip ${filter === k ? 'on' : ''}`} onClick={() => setFilter(k)}>{label}</button>
            ))}
          </div>}
        </div>
        <div className="pick-list" aria-busy={loading || undefined}>
          {loading && <div style={{ padding: 10 }}><SkeletonRows rows={7} height={34} label="Loading students" /></div>}
          {!loading && students.length === 0 && (
            <p className="muted" style={{ padding: 10, margin: 0 }}>No students admitted yet.</p>
          )}
          {!loading && students.length > 0 && visible.length === 0 && (
            <p className="muted" style={{ padding: 10, margin: 0 }}>{duesKnown && filter === 'due' && !search && !classFilter ? 'Nobody owes fees.' : 'No students match.'}</p>
          )}
          {visible.map((s) => {
            const d = dues.get(idOf(s));
            return (
              <button key={idOf(s)} type="button" className={`pick-item ${selected && idOf(selected) === idOf(s) ? 'on' : ''}`} onClick={() => openStudent(s)}>
                <span className="avatar" aria-hidden>{initials(s.firstName, s.lastName)}</span>
                <span className="who">
                  <strong>{nameOf(s)}</strong>
                  <span>{className(s.classId)} · {s.admissionNumber}</span>
                </span>
                <span className="tail">{d ? <span className="amount-due">{inr(d.outstanding)}</span> : duesKnown ? <span className="amount-ok">Paid up</span> : null}</span>
              </button>
            );
          })}
        </div>
        <div className="pick-count">{loading ? 'Loading…' : `${visible.length} of ${students.length} students${duesKnown && dues.size ? ` · ${dues.size} owe fees` : ''}`}</div>
      </aside>

      {/* ------------------------------------------------ selected student */}
      <section ref={panelRef} className="layout" style={{ minWidth: 0, scrollMarginTop: 72 }}>
        {error && <p className="error">{error}</p>}
        {!selected ? (
          <div className="empty-state" style={{ padding: 48 }}>
            <Users size={28} aria-hidden style={{ color: 'var(--faint)', marginBottom: 8 }} />
            <strong>Pick a student</strong>
            Students who owe fees are listed first, with the amount due. Search by name, admission number or parent’s phone.
          </div>
        ) : (
          <div className="chart-card">
            <div className="student-head">
              <span className="avatar" aria-hidden>{initials(selected.firstName, selected.lastName)}</span>
              <div>
                <h3>{nameOf(selected)}</h3>
                <p>
                  {className(selected.classId)} · {selected.admissionNumber}
                  {selected.parentPhone && <> · <MaskedPhone studentId={idOf(selected)} phone={selected.parentPhone} /></>}
                  {selected.parentName && <> · {selected.parentName}</>}
                </p>
              </div>
              <span className="spacer" />
              <button type="button" className="secondary" onClick={() => setShowAddFee(true)}><Plus size={16} aria-hidden />Add a fee</button>
              <button type="button" className="primary" disabled={!fees || totals.balance <= 0} onClick={() => setShowCollect(true)}>
                <HandCoins size={16} aria-hidden />{totals.balance > 0 ? `Collect payment · ${inr(totals.balance)} due` : 'Nothing due'}
              </button>
            </div>

            {fees === null ? <SkeletonRows rows={4} height={22} label="Loading fees" /> : fees.length === 0 ? (
              <div className="empty-state"><strong>No fees assigned</strong>Use “Add a fee” to give this student a fee from the session’s fee plan.</div>
            ) : (
              <>
                <div className="summary-strip">
                  <div><span>Due so far</span><strong>{inr(totals.dueSoFar + totals.fine)}</strong></div>
                  <div><span>Paid</span><strong>{inr(totals.paid)}</strong></div>
                  <div><span>Discount</span><strong>{inr(totals.discount)}</strong></div>
                  <div className={totals.balance > 0 ? 'due' : 'ok'}><span>Balance</span><strong>{totals.balance > 0 ? inr(totals.balance) : 'Paid up'}</strong></div>
                </div>
                <Meter value={totals.paid + totals.discount} max={Math.max(1, totals.dueSoFar + totals.fine)} status={totals.balance > 0 ? undefined : 'good'}
                  label={`${pct(totals.paid + totals.discount, totals.dueSoFar + totals.fine)}% settled`} />

                <div className="table-wrap">
                  <table className="module-table">
                    <thead>
                      <tr><th>Fee</th><th className="num">Due so far</th><th className="num">Paid</th><th className="num">Discount</th><th className="num">Balance</th><th>Status</th></tr>
                    </thead>
                    <tbody>
                      {fees.map((sf) => {
                        const m = lineMoney(sf);
                        const monthly = sf.recurrenceType === 'MONTHLY';
                        return (
                          <tr key={sf.id}>
                            <td>
                              <strong>{sf.feeCategoryName}</strong>
                              <div className="fee-line-sub">
                                {monthly
                                  ? <>{inr(sf.amountDue)} a month · paid {sf.paidThroughMonth || 0} of {m.months} months
                                      <Meter value={sf.paidThroughMonth || 0} max={m.months} label="Months paid" /></>
                                  : <>One-time{sf.dueDate ? ` · due ${new Date(sf.dueDate).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}` : ''}</>}
                                {m.fine > 0 && <div>Late fee {inr(m.fine)}</div>}
                              </div>
                            </td>
                            <td className="num">{inr(m.dueSoFar)}</td>
                            <td className="num">{inr(m.paid)}</td>
                            <td className="num">
                              <button type="button" className="link-button" onClick={() => setDiscountFor(sf)} title={sf.discountReason || 'Give a discount'}>
                                {m.discount > 0 ? <>−{inr(m.discount)}</> : <><BadgePercent size={14} aria-hidden style={{ verticalAlign: -2 }} /> Add</>}
                              </button>
                              {m.discount > 0 && sf.discountReason && <div className="fee-line-sub" style={{ textAlign: 'right' }}>{sf.discountReason}</div>}
                            </td>
                            <td className="num">{m.balance > 0 ? <span className="amount-due">{inr(m.balance)}</span> : '₹0'}</td>
                            <td><span className={`status-pill ${statusClass(sf.status)}`}>{STATUS_TEXT[sf.status] ?? sf.status}</span></td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </>
            )}
          </div>
        )}
      </section>

      {discountFor && selected && (
        <DiscountDialog fee={discountFor} studentName={nameOf(selected)} onClose={() => setDiscountFor(null)}
          onSaved={async () => { setDiscountFor(null); await refreshAfterChange(); }} />
      )}
      {showAddFee && selected && fees && (
        <AddFeeDialog schoolId={schoolId} yearId={yearId} student={selected} assigned={fees} className={className}
          onClose={() => setShowAddFee(false)} onSaved={async () => { setShowAddFee(false); await refreshAfterChange(); }} />
      )}
      {showCollect && selected && fees && (
        <BulkFeeCollectionModal student={selected} studentFees={fees} schoolId={schoolId} academicYearId={yearId}
          onClose={() => setShowCollect(false)} onSuccess={refreshAfterChange} />
      )}
    </div>
  );
}

/* ====================================================================== discount */
const REASONS = ['Sibling discount', 'Staff child', 'Merit scholarship', 'Financial hardship', 'Early payment'];

function DiscountDialog({ fee, studentName, onClose, onSaved }: { fee: any; studentName: string; onClose: () => void; onSaved: () => void }) {
  const m = lineMoney(fee);
  const [amount, setAmount] = useState(m.discount > 0 ? String(m.discount) : '');
  const [reason, setReason] = useState<string>(fee.discountReason ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const value = Number(amount || 0);
  const newBalance = Math.max(0, m.balance + m.discount - value);
  const tooMuch = value > m.fullSession;
  const presets: [string, number][] = [
    ['10%', Math.round(m.fullSession * 0.1)], ['25%', Math.round(m.fullSession * 0.25)], ['50%', Math.round(m.fullSession * 0.5)], ['Full fee', m.fullSession]
  ];

  async function save(v: number, r: string) {
    setBusy(true); setError(null);
    try {
      await applyFeeDiscount(fee.id, v, r);
      onSaved();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save the discount');
      setBusy(false);
    }
  }

  return (
    <Dialog size="sm" title={m.discount > 0 ? 'Change discount' : 'Give a discount'} subtitle={`${fee.feeCategoryName} · ${studentName}`} onClose={onClose}
      footer={<>
        {m.discount > 0 && <button type="button" className="danger-button" style={{ marginRight: 'auto' }} disabled={busy} onClick={() => save(0, '')}>Remove discount</button>}
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || value <= 0 || tooMuch || !reason.trim()} onClick={() => save(value, reason.trim())}>
          {busy ? 'Saving…' : 'Save discount'}
        </button>
      </>}>
      <div className="summary-strip">
        <div><span>{fee.recurrenceType === 'MONTHLY' ? 'Full session' : 'Fee'}</span><strong>{inr(m.fullSession)}</strong></div>
        <div><span>Paid</span><strong>{inr(m.paid)}</strong></div>
        <div className={newBalance > 0 ? 'due' : 'ok'}><span>Balance after</span><strong>{inr(newBalance)}</strong></div>
      </div>

      <div className="field">
        <span>Discount amount</span>
        <div className="money-input">
          <span>₹</span>
          <input type="number" min={0} max={m.fullSession} inputMode="numeric" autoFocus value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0" aria-label="Discount amount in rupees" />
        </div>
        <div className="chips">
          {presets.map(([label, v]) => (
            <button key={label} type="button" className={`chip ${value === v ? 'on' : ''}`} onClick={() => setAmount(String(v))}>{label} <span className="muted">· {inr(v)}</span></button>
          ))}
        </div>
        {tooMuch && <span className="error-text" style={{ fontSize: '0.8rem' }}>Can’t be more than the fee ({inr(m.fullSession)}).</span>}
      </div>

      <div className="field">
        <span>Reason</span>
        <div className="chips">
          {REASONS.map((r) => <button key={r} type="button" className={`chip ${reason === r ? 'on' : ''}`} onClick={() => setReason(r)}>{r}</button>)}
        </div>
        <input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Or type a reason" aria-label="Reason" />
        <span className="help">The reason is shown on the student’s fee record.</span>
      </div>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}

/* ====================================================================== add a fee */
function AddFeeDialog({ schoolId, yearId, student, assigned, className, onClose, onSaved }: {
  schoolId: string; yearId: string; student: any; assigned: any[]; className: (id?: string) => string; onClose: () => void; onSaved: () => void;
}) {
  const [options, setOptions] = useState<any[] | null>(null);
  const [pick, setPick] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const have = new Set(assigned.map((a) => a.feeStructureId));
    fetchFeeStructures(schoolId, yearId)
      .then((all) => setOptions(all.filter((s: any) => s.active !== false && !have.has(s.id) && (!s.classId || s.classId === student.classId))))
      .catch(() => setOptions([]));
  }, [schoolId, yearId, assigned, student.classId]);

  async function save() {
    setBusy(true); setError(null);
    try { await assignFeeToStudent(idOf(student), pick); onSaved(); }
    catch (e) { setError(e instanceof Error ? e.message : 'Could not add the fee'); setBusy(false); }
  }

  return (
    <Dialog size="sm" title="Add a fee" subtitle={`${nameOf(student)} · ${className(student.classId)}`} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={!pick || busy} onClick={save}>{busy ? 'Adding…' : 'Add fee'}</button>
      </>}>
      {options === null ? <p className="muted" style={{ margin: 0 }}>Loading fee plan…</p> : options.length === 0 ? (
        <div className="note">Every fee in this session’s plan for {className(student.classId)} is already added. Add new fees under <strong>Fee plans</strong>.</div>
      ) : (
        <div className="segmented" style={{ gridAutoFlow: 'row' }}>
          {options.map((o) => (
            <button key={o.id} type="button" className={pick === o.id ? 'on' : ''} onClick={() => setPick(o.id)}>
              <strong>{o.feeCategoryName} · {inr(o.amount)}{o.recurrenceType === 'MONTHLY' ? ' a month' : ''}</strong>
              <small>{o.recurrenceType === 'MONTHLY' ? 'Monthly' : `One-time${o.dueDate ? `, due ${new Date(o.dueDate).toLocaleDateString('en-IN')}` : ''}`} · {o.classId ? className(o.classId) : 'All classes'}</small>
            </button>
          ))}
        </div>
      )}
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}
