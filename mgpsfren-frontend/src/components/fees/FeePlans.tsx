import { useCallback, useEffect, useMemo, useState } from 'react';
import { Plus, Pencil } from 'lucide-react';
import {
  createFeeCategory, createFeeStructure, fetchClasses, fetchFeeCategories, fetchFeeSettings, fetchFeeStructures, updateFeeSettings, updateFeeStructure
} from '../../api';
import { inr } from '../ui/charts';
import Dialog from '../ui/Dialog';
import { ErrorState, SkeletonRows } from '../ui/States';

type Row = { key: string; categoryId: string; name: string; monthly: boolean; byClass: Map<string, any>; allClasses?: any };

const NEW_HEAD = '__new__';

/** The session's fee plan as one grid: each fee down the side, each class across. */
export default function FeePlans({ schoolId, yearId, yearName }: { schoolId: string; yearId: string; yearName?: string }) {
  const [categories, setCategories] = useState<any[]>([]);
  const [structures, setStructures] = useState<any[] | null>(null);
  const [classes, setClasses] = useState<any[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<{ structure: any; row: Row; className: string } | null>(null);

  const [loadFailed, setLoadFailed] = useState(false);
  const load = useCallback(async () => {
    setLoadFailed(false);
    try {
      const [cats, structs, cls] = await Promise.all([fetchFeeCategories(schoolId), fetchFeeStructures(schoolId, yearId), fetchClasses(schoolId)]);
      setCategories(cats); setStructures(structs); setClasses(cls);
    } catch {
      // Keep "loading" and "failed" apart: never show "no plans yet" when we simply couldn't load them.
      setLoadFailed(true);
    }
  }, [schoolId, yearId]);

  useEffect(() => { setStructures(null); load(); }, [load]);

  const rows = useMemo(() => {
    const map = new Map<string, Row>();
    (structures ?? []).forEach((s) => {
      const monthly = s.recurrenceType === 'MONTHLY';
      const key = `${s.feeCategoryId}|${monthly ? 'M' : 'O'}`;
      const row: Row = map.get(key) ?? { key, categoryId: s.feeCategoryId, name: s.feeCategoryName, monthly, byClass: new Map() };
      const better = (cur?: any) => !cur || (cur.active === false && s.active !== false);
      if (!s.classId) { if (better(row.allClasses)) row.allClasses = s; }
      else if (better(row.byClass.get(s.classId))) row.byClass.set(s.classId, s);
      map.set(key, row);
    });
    return [...map.values()].sort((a, b) => Number(b.monthly) - Number(a.monthly) || a.name.localeCompare(b.name));
  }, [structures]);

  const unused = categories.filter((c) => !rows.some((r) => r.categoryId === c.id));

  return (
    <div className="layout">
      <div className="chart-card">
        <div className="chart-card-head">
          <div>
            <h3>Fee plan · {yearName ?? 'this session'}</h3>
            <p>What each class pays. Click an amount to change it. New admissions get the fees marked “auto-add”.</p>
          </div>
          <button type="button" className="primary" onClick={() => setAdding(true)}><Plus size={16} aria-hidden />Add a fee</button>
        </div>
        {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
        {loadFailed ? <ErrorState message="Could not load the fee plan." onRetry={() => { setStructures(null); load(); }} /> : structures === null ? <SkeletonRows rows={5} height={22} label="Loading fee plan" /> : rows.length === 0 ? (
          <div className="empty-state">
            <strong>No fees set up for {yearName ?? 'this session'}</strong>
            Start with “Add a fee”: for example Tuition, ₹1,300 a month for every class.
          </div>
        ) : (
          <div className="table-wrap">
            <table className="module-table plan-grid">
              <thead>
                <tr>
                  <th>Fee</th>
                  {classes.map((c) => <th key={c.classId} className="num">{c.name}</th>)}
                  <th>Auto-add</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => {
                  const anyAuto = [...r.byClass.values(), r.allClasses].some((s) => s?.isDefault && s?.active !== false);
                  return (
                    <tr key={r.key}>
                      <td>
                        <strong>{r.name}</strong>
                        <div className="freq">{r.monthly ? 'Every month' : 'One-time'}{r.allClasses ? ' · same for all classes' : ''}</div>
                      </td>
                      {classes.map((c) => {
                        const s = r.byClass.get(c.classId) ?? r.allClasses;
                        return (
                          <td key={c.classId} className="num amount-cell">
                            {s ? (
                              <button type="button" className={`plan-cell ${s.active === false ? 'off' : ''}`} title={s.active === false ? 'Not in use · click to change' : 'Click to change'}
                                onClick={() => setEditing({ structure: s, row: r, className: s.classId ? c.name : 'All classes' })}>
                                {inr(s.amount)}{r.monthly && <span className="freq">/mo</span>}<Pencil size={12} aria-hidden style={{ color: 'var(--faint)' }} />
                              </button>
                            ) : <span className="plan-empty">—</span>}
                          </td>
                        );
                      })}
                      <td>{anyAuto ? <span className="status-pill paid">Yes</span> : <span className="status-pill inactive">No</span>}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {unused.length > 0 && (
          <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
            Not used this session: {unused.map((c) => c.name).join(', ')}. Use “Add a fee” to set an amount.
          </p>
        )}
      </div>

      <YearlyDiscountCard schoolId={schoolId} />

      {adding && (
        <AddFeeToPlan schoolId={schoolId} yearId={yearId} yearName={yearName} categories={categories} classes={classes}
          onClose={() => setAdding(false)} onSaved={async () => { setAdding(false); await load(); }} />
      )}
      {editing && (
        <EditPlanCell {...editing} onClose={() => setEditing(null)} onSaved={async () => { setEditing(null); await load(); }} />
      )}
    </div>
  );
}

/* ---------------------------------------------------------------- add a fee to the plan */
function AddFeeToPlan({ schoolId, yearId, yearName, categories, classes, onClose, onSaved }: {
  schoolId: string; yearId: string; yearName?: string; categories: any[]; classes: any[]; onClose: () => void; onSaved: () => void;
}) {
  const [head, setHead] = useState(categories[0]?.id ?? NEW_HEAD);
  const [newName, setNewName] = useState('');
  const [monthly, setMonthly] = useState(() => /tuition/i.test(categories[0]?.name ?? ''));
  const [amount, setAmount] = useState('');
  const [allClasses, setAllClasses] = useState(true);
  const [classIds, setClassIds] = useState<string[]>([]);
  const [dueDate, setDueDate] = useState('');
  const [auto, setAuto] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const headName = head === NEW_HEAD ? newName.trim() : categories.find((c) => c.id === head)?.name ?? '';
  const valid = headName && Number(amount) > 0 && (allClasses || classIds.length > 0);

  function pickHead(id: string) {
    setHead(id);
    const name = categories.find((c) => c.id === id)?.name ?? '';
    if (/tuition|transport|van/i.test(name)) setMonthly(true);
    else if (/admission|annual/i.test(name)) setMonthly(false);
  }

  async function save() {
    setBusy(true); setError(null);
    try {
      let categoryId = head;
      if (head === NEW_HEAD) {
        const created = await createFeeCategory({ schoolId, name: newName.trim(), description: '' });
        categoryId = created.id;
      }
      await createFeeStructure({
        schoolId, academicYearId: yearId, feeCategoryId: categoryId, amount: Number(amount),
        recurrenceType: monthly ? 'MONTHLY' : 'ONE_TIME', dueDate: monthly ? null : (dueDate || null),
        isDefault: auto, applyToAllClasses: allClasses, classIds: allClasses ? [] : classIds
      });
      onSaved();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not add the fee');
      setBusy(false);
    }
  }

  return (
    <Dialog title="Add a fee" subtitle={`To the ${yearName ?? 'session'} fee plan`} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={!valid || busy} onClick={save}>{busy ? 'Adding…' : 'Add to plan'}</button>
      </>}>
      <div className="field">
        <span>Fee</span>
        <div className="chips">
          {categories.map((c) => <button key={c.id} type="button" className={`chip ${head === c.id ? 'on' : ''}`} onClick={() => pickHead(c.id)}>{c.name}</button>)}
          <button type="button" className={`chip ${head === NEW_HEAD ? 'on' : ''}`} onClick={() => setHead(NEW_HEAD)}><Plus size={13} aria-hidden style={{ verticalAlign: -2 }} /> New fee</button>
        </div>
        {head === NEW_HEAD && <input autoFocus value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="Fee name, e.g. Picnic fee" aria-label="New fee name" />}
      </div>

      <div className="field">
        <span>How often</span>
        <div className="segmented">
          <button type="button" className={!monthly ? 'on' : ''} onClick={() => setMonthly(false)}><strong>One-time</strong><small>Admission, annual charges</small></button>
          <button type="button" className={monthly ? 'on' : ''} onClick={() => setMonthly(true)}><strong>Every month</strong><small>Tuition, transport</small></button>
        </div>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: monthly ? '1fr' : '1fr 1fr', gap: 12 }}>
        <div className="field">
          <span>Amount{monthly ? ' per month' : ''}</span>
          <div className="money-input"><span>₹</span><input type="number" min={0} inputMode="numeric" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0" aria-label="Amount in rupees" /></div>
        </div>
        {!monthly && (
          <label className="field"><span>Due date <span className="help">optional</span></span>
            <input type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
          </label>
        )}
      </div>

      <div className="field">
        <span>For classes</span>
        <div className="chips">
          <button type="button" className={`chip ${allClasses ? 'on' : ''}`} onClick={() => { setAllClasses(true); setClassIds([]); }}>All classes</button>
          {classes.map((c) => {
            const on = !allClasses && classIds.includes(c.classId);
            return (
              <button key={c.classId} type="button" className={`chip ${on ? 'on' : ''}`}
                onClick={() => { setAllClasses(false); setClassIds((cur) => cur.includes(c.classId) ? cur.filter((x) => x !== c.classId) : [...cur, c.classId]); }}>
                {c.name}
              </button>
            );
          })}
        </div>
        <span className="help">Different amount for some classes? Add the fee once per amount, choosing those classes.</span>
      </div>

      <label className="role-option" style={{ fontWeight: 500 }}>
        <input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} />
        Add automatically when a child is admitted
      </label>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}

/* ---------------------------------------------------------------- change one amount */
function EditPlanCell({ structure, row, className, onClose, onSaved }: { structure: any; row: Row; className: string; onClose: () => void; onSaved: () => void }) {
  const [amount, setAmount] = useState(String(structure.amount ?? ''));
  const [dueDate, setDueDate] = useState(structure.dueDate ?? '');
  const [auto, setAuto] = useState(Boolean(structure.isDefault));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inUse = structure.active !== false;

  async function save(patch: { amount?: number; dueDate?: string | null; isDefault?: boolean; active?: boolean }) {
    setBusy(true); setError(null);
    try { await updateFeeStructure(structure.id, patch); onSaved(); }
    catch (e) { setError(e instanceof Error ? e.message : 'Could not save'); setBusy(false); }
  }

  return (
    <Dialog size="sm" title={`${row.name} · ${className}`} subtitle={row.monthly ? 'Charged every month' : 'Charged once'} onClose={onClose}
      footer={<>
        <button type="button" className={inUse ? 'danger-button' : 'secondary'} style={{ marginRight: 'auto' }} disabled={busy}
          onClick={() => save({ active: !inUse, dueDate: structure.dueDate ?? null })}>{inUse ? 'Stop using' : 'Use again'}</button>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || !(Number(amount) >= 0) || amount === ''}
          onClick={() => save({ amount: Number(amount), dueDate: row.monthly ? null : (dueDate || null), isDefault: auto })}>{busy ? 'Saving…' : 'Save'}</button>
      </>}>
      {!inUse && <div className="note">This fee is switched off: it isn’t added to new admissions or offered under “Add a fee”.</div>}
      <div className="field">
        <span>Amount{row.monthly ? ' per month' : ''}</span>
        <div className="money-input"><span>₹</span><input type="number" min={0} autoFocus value={amount} onChange={(e) => setAmount(e.target.value)} aria-label="Amount in rupees" /></div>
      </div>
      {!row.monthly && (
        <label className="field"><span>Due date <span className="help">optional</span></span>
          <input type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
        </label>
      )}
      <label className="role-option" style={{ fontWeight: 500 }}>
        <input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} />
        Add automatically when a child is admitted
      </label>
      <div className="note info">Students who already have this fee keep their current amount. Use a discount to change one student’s fee.</div>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
    </Dialog>
  );
}

/* ---------------------------------------------------------------- yearly discount setting */
function YearlyDiscountCard({ schoolId }: { schoolId: string }) {
  const [value, setValue] = useState('');
  const [saved, setSaved] = useState('');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  useEffect(() => {
    fetchFeeSettings(schoolId).then((s) => { const v = String(s.yearlyDiscountPercent ?? 0); setValue(v); setSaved(v); }).catch(() => setMsg('Could not load the setting.'));
  }, [schoolId]);

  async function save() {
    setBusy(true); setMsg(null);
    try { const s = await updateFeeSettings(schoolId, Number(value)); const v = String(s.yearlyDiscountPercent); setValue(v); setSaved(v); setMsg('Saved.'); }
    catch (e) { setMsg(e instanceof Error ? e.message : 'Could not save'); }
    finally { setBusy(false); }
  }

  return (
    <div className="chart-card" style={{ maxWidth: 560 }}>
      <div className="chart-card-head">
        <div>
          <h3>Discount for paying the full year</h3>
          <p>Taken off monthly fees when a parent pays the whole session at once.</p>
        </div>
      </div>
      <div style={{ display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
        <div className="money-input" style={{ width: 140 }}>
          <input type="number" min={0} max={100} step={0.5} value={value} onChange={(e) => setValue(e.target.value)} aria-label="Yearly discount percent" />
          <span style={{ borderRight: 0, borderLeft: '1px solid var(--border)' }}>%</span>
        </div>
        <button type="button" className="primary" disabled={busy || value === saved || value === ''} onClick={save}>{busy ? 'Saving…' : 'Save'}</button>
        {msg && <span className="muted" style={{ fontSize: '0.84rem' }}>{msg}</span>}
      </div>
    </div>
  );
}
