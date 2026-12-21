import { useEffect, useState } from 'react';
import { QrCode, Trash2, Users } from 'lucide-react';
import { ledgerApi, type PaymentSettings, type SiblingPlan } from '../../api';
import { ErrorState, SkeletonRows } from '../ui/States';
import { inr } from '../ui/charts';
import { PrivateImage } from '../daily/shared';

const QR_TYPES = ['image/png', 'image/jpeg', 'image/webp'];

/** How parents pay (school UPI ID and QR), receipt numbering, and the sibling discount. */
export default function FeeSettingsPanel({ schoolId, yearId, yearName }: { schoolId: string; yearId: string; yearName?: string }) {
  const [s, setS] = useState<PaymentSettings | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [form, setForm] = useState({ upiId: '', payeeName: '', paymentNote: '', receiptPrefix: 'RCPT', siblingDiscountPercent: '0' });
  const [qr, setQr] = useState<string | null>(null);
  const [removeQr, setRemoveQr] = useState(false);
  const [qrVersion, setQrVersion] = useState(0);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);

  function load(p: PaymentSettings) {
    setS(p);
    setForm({ upiId: p.upiId ?? '', payeeName: p.payeeName ?? '', paymentNote: p.paymentNote ?? '', receiptPrefix: p.receiptPrefix, siblingDiscountPercent: String(p.siblingDiscountPercent ?? 0) });
    setQr(null);
    setRemoveQr(false);
  }

  useEffect(() => {
    setError('');
    ledgerApi.settings(schoolId).then(load).catch((e) => setError(e.message || 'Could not load payment settings'));
  }, [schoolId, attempt]);

  function pickQr(f?: File) {
    if (!f) return;
    if (!QR_TYPES.includes(f.type)) { setMsg({ ok: false, text: 'Upload the QR as a PNG, JPG or WebP image.' }); return; }
    if (f.size > 2 * 1024 * 1024) { setMsg({ ok: false, text: 'That image is over 2 MB.' }); return; }
    const r = new FileReader();
    r.onload = () => { setQr(String(r.result)); setRemoveQr(false); };
    r.readAsDataURL(f);
  }

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setMsg(null);
    try {
      const saved = await ledgerApi.saveSettings(schoolId, {
        upiId: form.upiId.trim(), payeeName: form.payeeName.trim(), paymentNote: form.paymentNote.trim(),
        receiptPrefix: form.receiptPrefix.trim().toUpperCase(), siblingDiscountPercent: Number(form.siblingDiscountPercent || 0),
        qrDataUrl: qr ?? undefined, removeQr: removeQr || undefined
      });
      load(saved);
      setQrVersion((v) => v + 1);
      setMsg({ ok: true, text: saved.upiId ? 'Saved. Parents can now pay by UPI from the parent app.' : 'Saved. Add a UPI ID to let parents pay from the app.' });
    } catch (err: any) {
      setMsg({ ok: false, text: err.message || 'Could not save' });
    } finally {
      setBusy(false);
    }
  }

  if (error) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;
  if (!s) return <SkeletonRows rows={6} height={34} label="Loading payment settings" />;
  const ro = !s.canEdit;
  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setForm((f) => ({ ...f, [k]: e.target.value }));

  return (
    <div className="layout" style={{ gap: 14 }}>
      {ro && <p className="note info" style={{ margin: 0 }}>Only the school admin or principal can change these.</p>}
      <form className="layout" style={{ gap: 14 }} onSubmit={save}>
        <section className="card layout" style={{ gap: 10 }}>
          <h3 style={{ margin: 0 }}>Parents pay by UPI</h3>
          <p className="muted small" style={{ margin: 0 }}>Parents see this UPI ID and QR in the app, pay from their own UPI app, then enter the UPI reference. You confirm each one under <strong>UPI payments</strong> after checking the bank.</p>
          <div className="form-row-2">
            <label className="field">School UPI ID<input value={form.upiId} onChange={set('upiId')} disabled={ro} placeholder="school@bank" autoComplete="off" spellCheck={false} /></label>
            <label className="field">Name shown to parents<input value={form.payeeName} onChange={set('payeeName')} disabled={ro} maxLength={80} placeholder="As on the bank account" /></label>
          </div>
          <div className="settings-qr">
            {(qr || (s.hasQr && !removeQr))
              ? qr ? <img src={qr} alt="New QR" className="qr-img" /> : <PrivateImage key={qrVersion} path={ledgerApi.schoolQrPath(schoolId)} alt="School UPI QR" className="qr-img" />
              : <div className="qr-img qr-empty"><QrCode size={36} aria-hidden /></div>}
            <div className="layout" style={{ gap: 6 }}>
              <span className="muted small">{s.hasQr && !removeQr ? 'Your bank’s QR is shown to parents. Without one, the app makes a QR from the UPI ID.' : 'Optional: upload the QR your bank gave you. Without one, the app makes a QR from the UPI ID.'}</span>
              {!ro && (
                <span className="row-actions">
                  <label className="secondary small button-link">Upload QR<input type="file" accept={QR_TYPES.join(',')} hidden onChange={(e) => { pickQr(e.target.files?.[0]); e.target.value = ''; }} /></label>
                  {(qr || (s.hasQr && !removeQr)) && <button type="button" className="link-button small" onClick={() => { setQr(null); setRemoveQr(s.hasQr); }}><Trash2 size={13} aria-hidden /> Remove</button>}
                </span>
              )}
            </div>
          </div>
          <label className="field">Note for parents (optional)<textarea rows={2} maxLength={300} value={form.paymentNote} onChange={set('paymentNote')} disabled={ro} placeholder="e.g. Fees are due by the 10th of each month." /></label>
        </section>

        <section className="card layout" style={{ gap: 10 }}>
          <h3 style={{ margin: 0 }}>Receipts and discounts</h3>
          <div className="form-row-2">
            <label className="field">Receipt number prefix
              <input value={form.receiptPrefix} onChange={(e) => setForm((f) => ({ ...f, receiptPrefix: e.target.value.toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 12) }))} disabled={ro} />
              <span className="help">Next receipt: <strong>{s.nextReceiptNumber.replace(/^[^/]+/, form.receiptPrefix || s.receiptPrefix)}</strong>. Numbers restart each April.</span>
            </label>
            <label className="field">Sibling discount (%)
              <input type="number" min={0} max={50} step="0.5" value={form.siblingDiscountPercent} onChange={set('siblingDiscountPercent')} disabled={ro} />
              <span className="help">The eldest child pays in full; brothers and sisters get this off the session fee.{s.yearlyDiscountPercent > 0 ? ` Paying the year at once gives ${s.yearlyDiscountPercent}% off (set in Fee plans).` : ''}</span>
            </label>
          </div>
        </section>
        {msg && <p className={msg.ok ? 'success' : 'error'} role="status" style={{ margin: 0 }}>{msg.text}</p>}
        {!ro && <div className="actions" style={{ justifyContent: 'flex-end' }}><button type="submit" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button></div>}
      </form>
      {s.siblingDiscountPercent > 0 && <SiblingSection schoolId={schoolId} yearId={yearId} yearName={yearName} canApply={s.canEdit} percent={s.siblingDiscountPercent} />}
    </div>
  );
}

const OUTCOME: Record<string, string> = { ELDEST: 'Pays in full', ALREADY: 'Already given', OTHER_DISCOUNT: 'Has another discount', WILL_APPLY: 'Will get', APPLIED: 'Given' };

function SiblingSection({ schoolId, yearId, yearName, canApply, percent }: { schoolId: string; yearId: string; yearName?: string; canApply: boolean; percent: number }) {
  const [plan, setPlan] = useState<SiblingPlan | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function run(apply: boolean) {
    setBusy(true);
    setError('');
    try { setPlan(await ledgerApi.sibling(schoolId, yearId, apply)); } catch (e: any) { setError(e.message || 'Could not work it out'); } finally { setBusy(false); }
  }
  return (
    <section className="card layout" style={{ gap: 10 }}>
      <h3 style={{ margin: 0 }}><Users size={17} aria-hidden style={{ verticalAlign: '-3px' }} /> Sibling discount for {yearName ?? 'this session'}</h3>
      <p className="muted small" style={{ margin: 0 }}>Children are brothers and sisters when they share a parent login or a parent phone number. Fees that already have a discount are left alone.</p>
      <div className="row-actions">
        <button type="button" className="secondary small" disabled={busy} onClick={() => run(false)}>Preview</button>
        {canApply && plan && !plan.applied && plan.linesToApply > 0 && <button type="button" className="primary small" disabled={busy} onClick={() => run(true)}>Give {inr(plan.totalDiscount)} off on {plan.linesToApply} fee{plan.linesToApply === 1 ? '' : 's'}</button>}
      </div>
      {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
      {plan && (
        <>
          <p style={{ margin: 0 }}>{plan.families === 0 ? 'No brothers or sisters found.' : plan.applied ? `Given: ${inr(plan.totalDiscount)} off across ${plan.linesToApply} fees (${percent}%).` : `${plan.families} famil${plan.families === 1 ? 'y' : 'ies'} with more than one child. ${plan.linesToApply ? `${inr(plan.totalDiscount)} off on ${plan.linesToApply} fees.` : 'Nothing new to give.'}`}</p>
          {plan.groups.map((g, i) => (
            <div key={i} className="sibling-group">
              {g.map((c) => (
                <div key={c.studentId} className="sibling-child">
                  <strong>{c.name}</strong> <span className="muted small">{c.className}{c.eldest ? ' · eldest' : ''}</span>
                  {!c.eldest && c.lines.map((l) => <div key={l.studentFeeId} className="fee-line-sub">{l.category}: {OUTCOME[l.outcome] ?? l.outcome}{l.discount ? ` ${inr(l.discount)}` : ''}</div>)}
                </div>
              ))}
            </div>
          ))}
        </>
      )}
    </section>
  );
}
