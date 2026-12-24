import { useEffect, useState } from 'react';
import { Building2, Mail, Palette, Receipt, Save, Sparkles } from 'lucide-react';
import { aiApi, fetchSchools, hoEmailApi, hoSettingsApi, type AiTotals, type AiUsageReport, type HoSettings } from '../../api';
import ThemeColorPicker from '../ThemeColorPicker';
import { ErrorState, SkeletonRows } from '../ui/States';

type Field = { key: keyof HoSettings; label: string; hint?: string; placeholder?: string; long?: boolean; type?: string };

const SECTIONS: { title: string; icon: JSX.Element; note: string; fields: Field[] }[] = [
  { title: 'Organisation', icon: <Building2 size={18} aria-hidden />, note: 'Shown to branches in Help, so they know who to contact.', fields: [
    { key: 'organisationName', label: 'Franchise name', placeholder: 'Your franchise’s name, as on invoices' },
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
      <AiCard draft={draft} setDraft={setDraft} canEdit={canEdit} />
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

const n = (v: number) => v.toLocaleString('en-IN');
const usd = (v: number | null | undefined) => (v == null ? '–' : `$${v > 0 && v < 0.01 ? v.toFixed(4) : v.toFixed(2)}`);

/**
 * The AI assistant (step 3): off until head office turns it on, then only for the branches ticked.
 * Free-tier Gemini costs nothing; the prices only estimate what the same use would cost on the paid tier.
 */
function AiCard({ draft, setDraft, canEdit }: { draft: HoSettings; setDraft: (d: HoSettings) => void; canEdit: boolean }) {
  const [branches, setBranches] = useState<{ id: string; name: string }[]>([]);
  const [report, setReport] = useState<AiUsageReport | null>(null);
  useEffect(() => {
    fetchSchools().then((list) => setBranches(list.map((b: any) => ({ id: b.schoolId ?? b.id, name: b.name ?? b.schoolName ?? 'Branch' })))).catch(() => setBranches([]));
    aiApi.usage().then(setReport).catch(() => setReport(null));
  }, []);
  const on = draft.aiEnabled === 'true';
  const picked = new Set((draft.aiBranches ?? '').split(',').map((x) => x.trim()).filter(Boolean));
  const toggle = (id: string) => {
    const next = new Set(picked);
    if (next.has(id)) next.delete(id); else next.add(id);
    setDraft({ ...draft, aiBranches: [...next].join(',') });
  };
  const field = (key: keyof HoSettings, label: string, placeholder: string, hint?: string) => (
    <label>
      {label}
      <input inputMode="decimal" disabled={!canEdit} value={draft[key] ?? ''} placeholder={placeholder} onChange={(e) => setDraft({ ...draft, [key]: e.target.value.trim() })} />
      {hint && <span className="help">{hint}</span>}
    </label>
  );

  return (
    <section className="card ho-settings-card">
      <h3><Sparkles size={18} aria-hidden /> AI assistant</h3>
      <p className="muted" style={{ margin: 0 }}>
        Staff ask quick questions in Search (Ctrl/⌘ K), like “Which class had the lowest attendance last month?”. The assistant reads only
        what that person can already see, changes nothing, and runs on Google’s free tier. Children’s and staff names are swapped for
        placeholders before a question leaves this server, and questions and answers are not stored: only counts.
      </p>
      {report && !report.agentConfigured && <p className="note info" style={{ margin: 0 }}>The assistant service is not set up on this server yet. Your technical contact adds the Gemini key.</p>}
      <label className="ai-check">
        <input type="checkbox" disabled={!canEdit} checked={on} onChange={(e) => setDraft({ ...draft, aiEnabled: e.target.checked ? 'true' : 'false' })} />
        Turn the assistant on (head office has it whenever it is on)
      </label>
      {on && (
        <fieldset className="ai-branches" disabled={!canEdit}>
          <legend>Branches that have it</legend>
          {branches.length === 0 ? <p className="muted" style={{ margin: 0 }}>No branches yet.</p> : branches.map((b) => (
            <label key={b.id} className="ai-check"><input type="checkbox" checked={picked.has(b.id)} onChange={() => toggle(b.id)} /> {b.name}</label>
          ))}
        </fieldset>
      )}
      <label className="ai-check">
        <input type="checkbox" disabled={!canEdit} checked={draft.aiExternalClients === 'true'}
          onChange={(e) => setDraft({ ...draft, aiExternalClients: e.target.checked ? 'true' : 'false' })} />
        Let staff connect outside AI apps (Claude Desktop, Gemini CLI and others) to the school's MCP tools
      </label>
      <p className="hint" style={{ margin: '-6px 0 0' }}>
        Same branches as above. The person signs in here and presses Allow; the app can only read, never gets children's names,
        and uses its own AI, not the free tier. Each person sees and disconnects their apps in My Account. Turning this off stops them all at once.
        The MCP address is <code>{window.location.origin}/api/mcp</code>.
      </p>
      <div className="form-grid">
        {field('aiDailyPerUser', 'Questions per person per day', '20')}
        {field('aiDailyTotal', 'Questions per day, everyone together', '300', 'Keeps use within the free tier’s daily limit')}
        {field('aiMonthlyBudgetUsd', 'Monthly budget (US$)', 'No limit', 'When the estimate reaches it, the assistant stops until next month')}
        {field('aiPriceInputUsdPerM', 'Paid price, input (US$ per million tokens)', 'e.g. 0.10', 'From Google’s Gemini pricing page, for the model in use')}
        {field('aiPriceOutputUsdPerM', 'Paid price, output (US$ per million tokens)', 'e.g. 0.40')}
      </div>
      {report && <AiUsage report={report} />}
    </section>
  );
}

function AiUsage({ report }: { report: AiUsageReport }) {
  const row = (label: string, t: AiTotals) => (
    <tr>
      <th scope="row">{label}</th>
      <td>{n(t.questions)}</td>
      <td>{n(t.answered)}</td>
      <td>{n(t.busy + t.failed)}</td>
      <td>{n(t.capped)}</td>
      <td>{n(t.guarded ?? 0)}</td>
      <td>{n(t.inputTokens)}</td>
      <td>{n(t.outputTokens)}</td>
      <td>{report.pricesSet ? usd(t.estimatedUsd) : '–'}</td>
    </tr>
  );
  const peak = Math.max(1, ...report.days.map((d) => d.questions));
  return (
    <div style={{ display: 'grid', gap: 10 }}>
      <h4 style={{ margin: '6px 0 0' }}>Usage</h4>
      <div className="table-wrap">
        <table>
          <thead><tr><th scope="col"><span className="sr-only">Period</span></th><th scope="col">Questions</th><th scope="col">Answered</th><th scope="col">Busy or failed</th><th scope="col">Over a limit</th><th scope="col" title="Answers a guardrail changed: made up without the school's data, or a phone number or email removed">Guarded</th><th scope="col">Input tokens</th><th scope="col">Output tokens</th><th scope="col">Paid-tier estimate</th></tr></thead>
          <tbody>{row('Today', report.today)}{row('This month', report.month)}</tbody>
        </table>
      </div>
      <div className="ai-days" role="img" aria-label={`Questions per day over the last 30 days, at most ${peak} in a day`}>
        {report.days.map((d) => (
          <span key={d.date} title={`${d.date}: ${d.questions} question${d.questions === 1 ? '' : 's'}, ${n(d.tokens)} tokens`}
            style={{ height: `${d.questions ? Math.max(8, (d.questions / peak) * 100) : 2}%` }} />
        ))}
      </div>
      <p className="hint" style={{ margin: 0 }}>
        Questions per day, last 30 days (hover a bar for the count).{' '}
        {report.branches.length > 0 && <>This month: {report.branches.map((b) => `${b.branch} ${b.questions}`).join(' · ')}.{' '}</>}
        Limits now: {report.limits.perUser} a person and {report.limits.total} in all, per day.
        {!report.pricesSet && ' Add the paid prices above to see what this use would cost on the paid tier.'}
      </p>
    </div>
  );
}
