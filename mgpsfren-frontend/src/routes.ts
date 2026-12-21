import { useCallback, useSyncExternalStore } from 'react';

/**
 * Small URL router for the signed-in app.
 *
 * Every screen lives at /<module-slug>, e.g. /student-management, and may add one or two
 * segments for what is open inside it: a tab (/fees/collect) or a record
 * (/student-management/<studentId>). The back button, reloads and shared links all work
 * because the screen is read from the address, not kept only in memory.
 */

const listeners = new Set<() => void>();
const notify = () => listeners.forEach((fn) => fn());
if (typeof window !== 'undefined') window.addEventListener('popstate', notify);

/** "Student Management" -> "student-management", "Houses & Departments" -> "houses-and-departments". */
export function slugOf(module: string): string {
  return module.toLowerCase().replace(/&/g, 'and').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
}

export function segments(path: string = window.location.pathname): string[] {
  return path.split('/').filter(Boolean).map((s) => decodeURIComponent(s));
}

/** The module named by the address, if this login has it. */
export function moduleFromPath(modules: string[], path: string = window.location.pathname): string | undefined {
  const first = segments(path)[0];
  return first ? modules.find((m) => slugOf(m) === first) : undefined;
}

export function pathFor(module: string, ...rest: (string | undefined | null)[]): string {
  const tail = rest.filter((s): s is string => !!s).map(encodeURIComponent);
  return '/' + [slugOf(module), ...tail].join('/');
}

/** Go to a path. Pushes a history entry unless `replace`; does nothing if already there. */
export function navigate(path: string, opts: { replace?: boolean } = {}) {
  if (path === window.location.pathname) return;
  window.history[opts.replace ? 'replaceState' : 'pushState']({}, '', path);
  notify();
}

function subscribe(fn: () => void) {
  listeners.add(fn);
  return () => { listeners.delete(fn); };
}

/** The current pathname; re-renders on navigate() and on back/forward. */
export function usePath(): string {
  return useSyncExternalStore(subscribe, () => window.location.pathname, () => '/');
}

/**
 * The segments after the module, plus a setter that keeps the module and replaces the rest.
 * `setRest([])` returns to the module's main view.
 */
export function useRouteRest(): [string[], (rest: (string | undefined | null)[], opts?: { replace?: boolean }) => void] {
  const path = usePath();
  const parts = segments(path);
  const set = useCallback((rest: (string | undefined | null)[], opts?: { replace?: boolean }) => {
    const first = segments()[0];
    if (!first) return;
    const tail = rest.filter((s): s is string => !!s).map(encodeURIComponent);
    navigate('/' + [first, ...tail].join('/'), opts);
  }, []);
  return [parts.slice(1), set];
}

/**
 * A tab kept in the address (second segment), so /fees/collect opens Fees on Collect.
 * Unknown or missing tabs fall back to `fallback`; the last tab used is remembered under
 * `rememberKey` for when the module is opened without a tab.
 */
export function useRouteTab<T extends string>(allowed: readonly T[], fallback: T, rememberKey?: string): [T, (tab: T) => void] {
  const [rest, setRest] = useRouteRest();
  const remembered = rememberKey ? (sessionStorage.getItem(rememberKey) as T | null) : null;
  const fromUrl = rest[0] as T | undefined;
  const tab = fromUrl && allowed.includes(fromUrl) ? fromUrl : remembered && allowed.includes(remembered) ? remembered : fallback;
  const setTab = useCallback((next: T) => {
    if (rememberKey) sessionStorage.setItem(rememberKey, next);
    setRest([next]);
  }, [rememberKey, setRest]);
  return [tab, setTab];
}
