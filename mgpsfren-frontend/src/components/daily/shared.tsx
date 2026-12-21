import { useEffect, useState } from 'react';
import { privateObjectUrl, type Meal, type Mood } from '../../api';

export const MOODS: { id: Mood; label: string; emoji: string }[] = [
  { id: 'HAPPY', label: 'Happy', emoji: '😊' },
  { id: 'CALM', label: 'Calm', emoji: '🙂' },
  { id: 'TIRED', label: 'Tired', emoji: '😴' },
  { id: 'UPSET', label: 'Upset', emoji: '😢' },
  { id: 'UNWELL', label: 'Unwell', emoji: '🤒' }
];
export const MOOD_OF = Object.fromEntries(MOODS.map((m) => [m.id, m])) as Record<Mood, (typeof MOODS)[number]>;
export const MEALS: { id: Meal; label: string }[] = [
  { id: 'ALL', label: 'Ate all' }, { id: 'MOST', label: 'Most' }, { id: 'SOME', label: 'Some' }, { id: 'NONE', label: 'None' }
];
export const MEAL_LABEL: Record<Meal, string> = { ALL: 'Ate all', MOST: 'Ate most', SOME: 'Ate some', NONE: 'Did not eat' };

export function isoToday(): string {
  const d = new Date();
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
export function shiftDay(iso: string, n: number): string {
  const d = new Date(`${iso}T00:00:00`);
  d.setDate(d.getDate() + n);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}
export const dayLabel = (iso: string) =>
  iso === isoToday() ? 'Today' : new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });
export const shortDate = (iso?: string | null) =>
  iso ? new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '';
export const clock = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });
export const hhmm = (t?: string | null) => (t ? t.slice(0, 5) : '');

/** Reads a photo and shrinks it to at most 1280 px on the long side, as a JPEG, so uploads stay small on phones. */
export function downsizePhoto(file: File, max = 1280): Promise<string> {
  if (!file.type.startsWith('image/')) return Promise.reject(new Error('Choose a photo (JPG or PNG).'));
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      const scale = Math.min(1, max / Math.max(img.width, img.height));
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(img.width * scale);
      canvas.height = Math.round(img.height * scale);
      canvas.getContext('2d')!.drawImage(img, 0, 0, canvas.width, canvas.height);
      URL.revokeObjectURL(url);
      resolve(canvas.toDataURL('image/jpeg', 0.82));
    };
    img.onerror = () => { URL.revokeObjectURL(url); reject(new Error('Could not read that photo')); };
    img.src = url;
  });
}

/** A photo served through a permission-checked endpoint. */
export function PrivateImage({ path, alt, className, onClick }: { path: string; alt: string; className?: string; onClick?: () => void }) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let url: string | null = null;
    let live = true;
    setSrc(null);
    setFailed(false);
    privateObjectUrl(path).then((u) => { url = u; if (live) setSrc(u); else URL.revokeObjectURL(u); }).catch(() => live && setFailed(true));
    return () => { live = false; if (url) URL.revokeObjectURL(url); };
  }, [path]);
  if (failed) return <span className={`daily-photo missing ${className ?? ''}`}>Photo unavailable</span>;
  if (!src) return <span className={`daily-photo loading ${className ?? ''}`} aria-label="Loading photo" />;
  const img = <img src={src} alt={alt} className={`daily-photo ${className ?? ''}`} loading="lazy" />;
  return onClick ? <button type="button" className="photo-button" onClick={onClick} aria-label={`Open ${alt}`}>{img}</button> : img;
}

/** Full-size view of one photo. */
export function PhotoViewer({ path, alt, onClose }: { path: string; alt: string; onClose: () => void }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="photo-viewer" role="dialog" aria-modal="true" aria-label={alt} onClick={onClose}>
      <PrivateImage path={path} alt={alt} className="full" />
      <button type="button" className="secondary small" onClick={onClose}>Close</button>
    </div>
  );
}

/** Same matching as the server: case, spacing, punctuation and titles (Mr, Mrs, Smt, Shri…) ignored. */
export function PickupKey(name: string): string {
  return name.toLowerCase().replace(/[^\p{L}\s]/gu, ' ').replace(/\b(mr|mrs|ms|smt|shri|sri|dr)\b/g, ' ').replace(/\s+/g, ' ').trim();
}
