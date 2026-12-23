import { useEffect, useState } from 'react';
import { Building2, Mail, Palette, Receipt, Save } from 'lucide-react';
import { hoEmailApi, hoSettingsApi, type HoSettings } from '../../api';
import ThemeColorPicker from '../ThemeColorPicker';
import { ErrorState, SkeletonRows } from '../ui/States';

type Field = { key: keyof HoSettings; label: string; hint?: string; placeholder?: string; long?: boolean; type?: string };

const SECTIONS: { title: string; icon: JSX.Element; note: string; fields: Field[] }[] = [
  { title: 'Organisation', icon: <Building2 size={18} aria-hidden />, note: 'Shown to branches in Help, so they know who to contact.', fields: [
    { key: 'organisationName', label: 'Franchise name', placeholder: 'Mother’s Goose Play School' },
    { key: 'supportPhone', label: 'Support phone', type: 'tel', placeholder: '98765 43210' },
    { key: 'supportEmail', label: 'Support email', type: 'email', placeholder: 'help@example.com' }
  ] },
  { title: 'Invoices to branches', icon: <Receipt size={18} aria-hidden />, note: 'Printed on every subscription invoice. Leave blank to use the server’s configured details.', fields: [
    { key: 'sellerGstin', label: 'GSTIN', placeholder: '09ABCDE1234F1Z5', hint: '15 characters' },
    { key: 'sac', label: 'SAC code', placeholder: '998431', hint: 'Services accounting code, 4 to 8 digits' },
    { key: 'sellerAddress', label: 'Registered address', long: true }
  ] }
];

/** Franchise-wide settings (#45): one place for head office, inherited by branches where it applies. */
export default function HeadOfficeSettings({ canEdit }: { canEdit: boolean }) {
  const [saved, setSaved] = useState<HoSettings | null>(null);
  const [draft, setDraft] = useState<HoSettings>({});
  const [error, setError] = useState<string | null>(null);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setError(null);
    hoSettingsApi.all().then((s) => { setSaved(s); setDraft(s); }).catch((e) => setError(e.message || 'Could not load settings'));
  }, [attempt]);

  const changed = saved ? (Object.keys(draft) as (keyof HoSettings)[]).filter((k) => (draft[k] ?? '') !== (saved[k] ?? '')) : [];

  async function save() {
    setBusy(true); setSaveError(null); setDone(false);
    try {
      const body: Record<string, string> = {};
      changed.forEach((k) => { body[k] = draft[k] ?? ''; });
      const next = await hoSettingsApi.update(body);
      setSaved(next); setDraft(next); setDone(true);
    } catch (e: any) {
      setSaveError(e.message || 'Could not save');
    } finally {
      setBusy(false);
    }
  }

  if (error) return <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} />;
  if (!saved) return <section className="card"><SkeletonRows rows={6} label="Loading settings" /></section>;

  return (
    <div className="layout" style={{ gap: 16 }}>
      {!canEdit && <p className="note info" style={{ margin: 0 }}>You can see these settings; only the super admin can change them.</p>}
      {SECTIONS.map((sec) => (
        <section key={sec.title} className="card ho-settings-card">
          <h3>{sec.icon} {sec.title}</h3>
          <p className="muted" style={{ margin: 0 }}>{sec.note}</p>
          <div className="form-grid">
            {sec.fields.map((f) => (
              <label key={f.key} className={f.long ? 'full' : undefined}>
                {f.label}
                {f.long
                  ? <textarea rows={3} disabled={!canEdit} value={draft[f.key] ?? ''} placeholder={f.placeholder} onChange={(e) => setDraft({ ...draft, [f.key]: e.target.value })} />
                  : <input type={f.type ?? 'text'} disabled={!canEdit} value={draft[f.key] ?? ''} placeholder={f.placeholder} onChange={(e) => setDraft({ ...draft, [f.key]: e.target.value })} />}
                {f.hint && <span className="help">{f.hint}</span>}
              </label>
            ))}
          </div>
        </section>
      ))}
      <section className="card ho-settings-card">
        <h3><Palette size={18} aria-hidden /> Branch default colour</h3>
        <p className="muted" style={{ margin: 0 }}>Branches that have not picked their own colour use this one. A branch can still choose its own in its Setup Guide.</p>
        {canEdit ? <ThemeColorPicker value={draft.defaultThemeColor ?? ''} onChange={(c) => setDraft({ ...draft, defaultThemeColor: c })} />
          : <p style={{ margin: 0 }}>{saved.defaultThemeColor ? <><span className="swatch" style={{ background: saved.defaultThemeColor }} /> {saved.defaultThemeColor}</> : 'Not set: the app’s standard blue.'}</p>}
        {canEdit && draft.defaultThemeColor && <button type="button" className="link-button" style={{ justifySelf: 'start' }} onClick={() => setDraft({ ...draft, defaultThemeColor: '' })}>Use the standard colour</button>}
      </section>
      {canEdit && <EmailCard />}
      {canEdit && (
        <div className="actions" style={{ justifyContent: 'flex-start', alignItems: 'center', margin: 0 }}>
          <button type="button" className="primary" disabled={busy || changed.length === 0} onClick={save}><Save size={16} aria-hidden /> {busy ? 'Saving…' : changed.length ? `Save ${changed.length} change${changed.length === 1 ? '' : 's'}` : 'No changes'}</button>
          {done && !changed.length && <span className="amount-ok">Saved.</span>}
          {saveError && <span className="error" style={{ margin: 0 }}>{saveError}</span>}
        </div>
      )}
    </div>
  );
}

/** Whether the server can send email, with a test and the monthly summary on demand. */
function EmailCard() {
  const [enabled, setEnabled] = useState<boolean | null>(null);
  const [busy, setBusy] = useState<'' | 'test' | 'monthly'>('');
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  useEffect(() => { hoEmailApi.status().then((r) => setEnabled(r.enabled)).catch(() => setEnabled(false)); }, []);

  async function run(kind: 'test' | 'monthly') {
    setBusy(kind);
    setResult(null);
    try {
      if (kind === 'test') {
        const r = await hoEmailApi.test();
        setResult({ ok: true, text: `Test email sent to ${r.sentTo}. Check the inbox (and spam) in a minute.` });
      } else {
        const r = await hoEmailApi.monthlyNow();
        setResult({ ok: true, text: `Last month’s summary sent: ${r.branchEmails} to branches, ${r.headOfficeEmails} to head office.` });
      }
    } catch (e) {
      setResult({ ok: false, text: e instanceof Error ? e.message : 'Could not send' });
    } finally {
      setBusy('');
    }
  }

  return (
    <section className="card ho-settings-card">
      <h3><Mail size={18} aria-hidden /> Email</h3>
      {enabled === null ? <p className="muted" style={{ margin: 0 }}>Checking…</p> : enabled ? <>
        <p className="muted" style={{ margin: 0 }}>
          Email is on. Password links and invites can go by email, people can reset a forgotten password themselves,
          branch admins get invoice notices, and on the 1st of each month branches and head office get a short summary of the month before (totals only, no names).
        </p>
        <div className="actions" style={{ justifyContent: 'flex-start', marginTop: 0 }}>
          <button type="button" className="secondary" disabled={!!busy} onClick={() => run('test')}>{busy === 'test' ? 'Sending…' : 'Send me a test email'}</button>
          <button type="button" className="secondary" disabled={!!busy} onClick={() => run('monthly')}>{busy === 'monthly' ? 'Sending…' : 'Send last month’s summaries now'}</button>
        </div>
      </> : (
        <p className="muted" style={{ margin: 0 }}>Email is off. Password links are shared on WhatsApp or copied. Your technical contact turns email on in the server settings.</p>
      )}
      {result && <p className={result.ok ? 'notice' : 'error'} role="status" style={{ margin: 0 }}>{result.text}</p>}
    </section>
  );
}
