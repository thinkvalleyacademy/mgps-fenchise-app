import { useEffect, useState } from 'react';
import { calendarApi } from '../api';

const iso = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);

/** The next day the school calendar has open after `from`, looking up to two months ahead; null if none is found. */
export async function nextOpenDay(schoolId: string, from: string): Promise<string | null> {
  const start = new Date(`${from}T00:00:00`);
  start.setDate(start.getDate() + 1);
  const end = new Date(start);
  end.setDate(end.getDate() + 60);
  const view = await calendarApi.range(schoolId, iso(start), iso(end));
  return view.days.find((d) => d.open)?.date ?? null;
}

/** "Monday 4 January": for telling people when school opens again. */
export const reopenLabel = (date: string) =>
  new Date(`${date}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

/** While `closed` is set, the date school reopens (or null while unknown). */
export function useReopenDate(schoolId: string | undefined, today: string, closed: boolean): string | null {
  const [date, setDate] = useState<string | null>(null);
  useEffect(() => {
    if (!closed || !schoolId) { setDate(null); return; }
    let live = true;
    nextOpenDay(schoolId, today).then((d) => { if (live) setDate(d); }).catch(() => undefined);
    return () => { live = false; };
  }, [schoolId, today, closed]);
  return date;
}
