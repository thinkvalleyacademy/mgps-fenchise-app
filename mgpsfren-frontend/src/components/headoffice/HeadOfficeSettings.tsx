import { useEffect, useState } from 'react';
import { Building2, Palette, Receipt, Save } from 'lucide-react';
import { hoSettingsApi, type HoSettings } from '../../api';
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
