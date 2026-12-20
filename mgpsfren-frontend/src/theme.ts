/**
 * Per-school theme: each school can pick one brand colour (#RRGGBB). The app is
 * light, so we derive shades from it that stay readable on white: --accent for
 * text, links and borders (dark enough for 4.5:1 on white), --accent-strong for
 * filled buttons, and dark or light button text by contrast.
 */

export const DEFAULT_THEME_COLOR = '#7BE5C8';

export const THEME_PRESETS: { name: string; color: string }[] = [
  { name: 'MGPS Mint (default)', color: '#7BE5C8' },
  { name: 'Sky Blue', color: '#5AB0FF' },
  { name: 'Royal Purple', color: '#A78BFA' },
  { name: 'Sunshine', color: '#FFC94D' },
  { name: 'Coral', color: '#FF8A65' },
  { name: 'Rose', color: '#F472B6' },
  { name: 'Leaf Green', color: '#4CAF50' },
  { name: 'Crimson', color: '#C62828' }
];

const VARS = ['--accent', '--accent-strong', '--accent-rgb', '--accent-strong-rgb', '--on-accent'];

export function isHexColor(value: string | null | undefined): value is string {
  return !!value && /^#?[0-9a-fA-F]{6}$/.test(value.trim());
}

function hexToRgb(hex: string): [number, number, number] {
  const h = hex.trim().replace('#', '');
  return [0, 2, 4].map((i) => parseInt(h.slice(i, i + 2), 16)) as [number, number, number];
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  r /= 255; g /= 255; b /= 255;
  const max = Math.max(r, g, b), min = Math.min(r, g, b);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  const h = max === r ? (g - b) / d + (g < b ? 6 : 0) : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [h / 6, s, l];
}

function hslToRgb(h: number, s: number, l: number): [number, number, number] {
  if (s === 0) return [l, l, l].map((v) => Math.round(v * 255)) as [number, number, number];
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  const hue = (t: number) => {
    if (t < 0) t += 1;
    if (t > 1) t -= 1;
    if (t < 1 / 6) return p + (q - p) * 6 * t;
    if (t < 1 / 2) return q;
    if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
    return p;
  };
  return [hue(h + 1 / 3), hue(h), hue(h - 1 / 3)].map((v) => Math.round(v * 255)) as [number, number, number];
}

function luminance([r, g, b]: [number, number, number]): number {
  const c = [r, g, b].map((v) => {
    const x = v / 255;
    return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
}

const toHex = (rgb: number[]) => '#' + rgb.map((v) => v.toString(16).padStart(2, '0')).join('');

const WHITE: [number, number, number] = [255, 255, 255];

function contrastOnWhite(rgb: [number, number, number]): number {
  return (luminance(WHITE) + 0.05) / (luminance(rgb) + 0.05);
}

/** The lightest shade of the hue (at or below `maxL`) that reaches `target` contrast on white. */
function shadeFor(h: number, s: number, maxL: number, target: number): [number, number, number] {
  for (let l = maxL; l > 0.05; l -= 0.01) {
    const rgb = hslToRgb(h, s, l);
    if (contrastOnWhite(rgb) >= target) return rgb;
  }
  return hslToRgb(h, s, 0.2);
}

/** Shades used by the app for a brand colour (exported for the colour-picker preview). */
export function themeShades(color: string) {
  const [h, s, l] = rgbToHsl(...hexToRgb(color));
  const sat = Math.min(s, 0.85);
  const maxL = Math.min(l, 0.55);
  // Filled buttons: white text at 4.5:1 or better. Text and links: a step darker (5.5:1).
  const strong = shadeFor(h, sat, maxL, 4.6);
  const accent = shadeFor(h, sat, maxL, 5.6);
  return { accent, strong, onAccent: '#ffffff' };
}

/** Apply a school's colour to the whole app, or restore the default with null. */
export function applySchoolTheme(color: string | null | undefined) {
  const root = document.documentElement.style;
  if (!isHexColor(color) || color.replace('#', '').toUpperCase() === DEFAULT_THEME_COLOR.slice(1)) {
    VARS.forEach((v) => root.removeProperty(v));
    return;
  }
  const { accent, strong, onAccent } = themeShades(color.startsWith('#') ? color : `#${color}`);
  root.setProperty('--accent', toHex(accent));
  root.setProperty('--accent-strong', toHex(strong));
  root.setProperty('--accent-rgb', accent.join(', '));
  root.setProperty('--accent-strong-rgb', strong.join(', '));
  root.setProperty('--on-accent', onAccent);
}

/**
 * The current school's colour as an RGB triple suitable for printing on white
 * paper (darkened so text stays legible). Falls back to the MGPS teal.
 */
export function printAccentRgb(): [number, number, number] {
  let color: string | null = null;
  try { color = localStorage.getItem('mgps-theme'); } catch { /* ignore */ }
  const base = isHexColor(color) ? (color.startsWith('#') ? color : `#${color}`) : '#1F6F5C';
  const [h, s, l] = rgbToHsl(...hexToRgb(base));
  return hslToRgb(h, Math.min(s, 0.75), Math.min(Math.max(l, 0.22), 0.4));
}

/** Header style for jsPDF/autotable tables in the school colour. */
export function printTableHeadStyles() {
  return { fillColor: printAccentRgb(), textColor: [255, 255, 255] as [number, number, number] };
}
