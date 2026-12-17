import { useEffect, useState } from 'react';
import { updateSchoolTheme } from '../api';
import { DEFAULT_THEME_COLOR, applySchoolTheme } from '../theme';
import ThemeColorPicker from './ThemeColorPicker';

/** Lets a school admin/principal pick their school's portal colour. */
export default function SchoolThemeCard({ schoolId, themeColor, onSaved }: {
  schoolId: string;
  themeColor?: string | null;
  onSaved: (color: string | null) => void;
}) {
  const saved = themeColor || DEFAULT_THEME_COLOR;
  const [draft, setDraft] = useState(saved);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => setDraft(saved), [saved]);

  async function save(color: string) {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const result = await updateSchoolTheme(schoolId, color === DEFAULT_THEME_COLOR ? '' : color);
      applySchoolTheme(result.themeColor);
      onSaved(result.themeColor);
      setMessage('Theme saved. Everyone at your school will see it on their next page load.');
    } catch (err: any) {
      setError(err.message || 'Could not save the theme');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="card theme-card">
      <p className="section-label">School theme</p>
      <h3>Portal colour</h3>
      <p className="hint">Pick your school's brand colour. It is used for buttons, highlights and badges for all staff, parents and students.</p>
      <ThemeColorPicker value={draft} onChange={(c) => { setDraft(c); applySchoolTheme(c); }} />
      {error && <p className="error-text">{error}</p>}
      {message && <p className="hint">{message}</p>}
      <div className="actions" style={{ marginTop: 12 }}>
        <button type="button" className="primary" disabled={busy || draft === saved} onClick={() => save(draft)}>
          {busy ? 'Saving…' : 'Save theme'}
        </button>
        <button type="button" className="secondary" disabled={busy || draft === saved} onClick={() => { setDraft(saved); applySchoolTheme(saved); }}>
          Cancel
        </button>
        {saved !== DEFAULT_THEME_COLOR && (
          <button type="button" className="secondary" disabled={busy} onClick={() => save(DEFAULT_THEME_COLOR)}>Reset to default</button>
        )}
      </div>
    </div>
  );
}
