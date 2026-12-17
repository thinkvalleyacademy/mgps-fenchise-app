import { DEFAULT_THEME_COLOR, THEME_PRESETS, isHexColor, themeShades } from '../theme';

const rgb = (c: number[]) => `rgb(${c.join(', ')})`;

/** Swatches + free colour input + a live preview of how the portal will look. */
export default function ThemeColorPicker({ value, onChange }: { value: string; onChange: (color: string) => void }) {
  const current = isHexColor(value) ? (value.startsWith('#') ? value : `#${value}`).toUpperCase() : DEFAULT_THEME_COLOR;
  const shades = themeShades(current);
  return (
    <div className="theme-picker">
      <div className="theme-swatches" role="radiogroup" aria-label="Theme colour">
        {THEME_PRESETS.map((preset) => (
          <button
            key={preset.color}
            type="button"
            role="radio"
            aria-checked={current === preset.color}
            title={preset.name}
            className={`theme-swatch ${current === preset.color ? 'selected' : ''}`}
            style={{ background: preset.color }}
            onClick={() => onChange(preset.color)}
          />
        ))}
        <label className="theme-custom" title="Pick any colour">
          <input type="color" value={current.toLowerCase()} onChange={(e) => onChange(e.target.value.toUpperCase())} />
          <span>Custom</span>
        </label>
        <code className="hint">{current}</code>
      </div>
      <div className="theme-preview" style={{ borderColor: rgb(shades.accent) }}>
        <span style={{ color: rgb(shades.accent), fontWeight: 700 }}>Preview</span>
        <span className="theme-preview-badge" style={{ color: rgb(shades.accent), borderColor: rgb(shades.accent) }}>Badge</span>
        <span
          className="theme-preview-button"
          style={{ background: `linear-gradient(135deg, ${rgb(shades.accent)}, ${rgb(shades.strong)})`, color: shades.onAccent }}
        >
          Button
        </span>
      </div>
    </div>
  );
}
