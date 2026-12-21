import { useEffect, useMemo, useRef, useState } from 'react';
import { Building2, GraduationCap, LayoutGrid, Search, UserRound } from 'lucide-react';
import Dialog from './ui/Dialog';
import { fetchStaff, fetchStudents } from '../api';
import { navigate, pathFor } from '../routes';

type Hit = { key: string; kind: 'Screen' | 'Child' | 'Staff' | 'Branch'; title: string; sub?: string; path: string };

const ICON = { Screen: LayoutGrid, Child: GraduationCap, Staff: UserRound, Branch: Building2 } as const;
const PER_GROUP = 6;
const GROUP = { Screen: 'Screens', Child: 'Children', Staff: 'Staff', Branch: 'Branches' } as const;

/**
 * One search box for the whole app (Ctrl/⌘ K): screens this login has, and — where the login
 * can open them — children, staff and branches. Picking a result opens it at its own address.
 */
export function GlobalSearchButton({ modules, describe, schoolId, schools }: {
  modules: string[];
  describe: (module: string) => string | undefined;
  schoolId?: string | null;
  schools?: { schoolId: string; name?: string; schoolName?: string; city?: string }[];
}) {
  const [open, setOpen] = useState(false);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); setOpen(true); }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, []);
  const mac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform);
  return (
    <>
      <button type="button" className="search-trigger" onClick={() => setOpen(true)} aria-label="Search" title={`Search (${mac ? '⌘' : 'Ctrl'} K)`}>
        <Search size={17} aria-hidden />
        <span className="hide-sm">Search</span>
        <kbd className="hide-sm">{mac ? '⌘' : 'Ctrl'} K</kbd>
      </button>
      {open && <SearchDialog modules={modules} describe={describe} schoolId={schoolId} schools={schools} onClose={() => setOpen(false)} />}
    </>
  );
}

function SearchDialog({ modules, describe, schoolId, schools, onClose }: {
  modules: string[];
  describe: (module: string) => string | undefined;
  schoolId?: string | null;
  schools?: { schoolId: string; name?: string; schoolName?: string; city?: string }[];
  onClose: () => void;
}) {
  const [q, setQ] = useState('');
  const [students, setStudents] = useState<any[] | null>(null);
  const [staff, setStaff] = useState<any[] | null>(null);
  const [active, setActive] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  const canStudents = !!schoolId && modules.includes('Student Management');
  const canStaff = !!schoolId && modules.includes('Staff Management');
  const canBranches = modules.includes('School Management') && !!schools?.length;

  useEffect(() => { input.current?.focus(); }, []);
  // Loaded once when the box opens; a login without access simply gets no people results.
  useEffect(() => {
    if (canStudents) fetchStudents(schoolId!).then(setStudents).catch(() => setStudents([]));
    if (canStaff) fetchStaff(schoolId!).then(setStaff).catch(() => setStaff([]));
  }, [canStudents, canStaff, schoolId]);

  const hits = useMemo<Hit[]>(() => {
    const term = q.trim().toLowerCase();
    const has = (...parts: (string | undefined | null)[]) => parts.some((p) => (p ?? '').toLowerCase().includes(term));
    const screens: Hit[] = modules
      .filter((m) => !term || has(m, describe(m)))
      .map((m) => ({ key: 'm:' + m, kind: 'Screen' as const, title: m, sub: describe(m), path: pathFor(m) }));
    if (!term) return screens.slice(0, 8);
    const people: Hit[] = [];
    for (const s of students ?? []) {
      const name = `${s.firstName ?? ''} ${s.lastName ?? ''}`.trim();
      if (has(name, s.admissionNumber, s.parentName)) {
        people.push({ key: 's:' + s.studentId, kind: 'Child', title: name,
          sub: [s.admissionNumber, [s.className, s.sectionName].filter(Boolean).join(' · '), s.status && s.status !== 'ACTIVE' ? s.status.toLowerCase() : ''].filter(Boolean).join(' · '),
          path: pathFor('Student Management', s.studentId) });
      }
      if (people.length >= PER_GROUP) break;
    }
    const team: Hit[] = [];
    for (const m of staff ?? []) {
      const name = `${m.firstName ?? ''} ${m.lastName ?? ''}`.trim();
      if (has(name, m.email, m.designation)) {
        team.push({ key: 't:' + m.staffId, kind: 'Staff', title: name, sub: [m.designation?.replace(/_/g, ' ').toLowerCase(), m.email].filter(Boolean).join(' · '),
          path: pathFor('Staff Management', m.staffId) });
      }
      if (team.length >= PER_GROUP) break;
    }
    const branches: Hit[] = canBranches
      ? (schools ?? []).filter((b) => has(b.name, b.schoolName, b.city)).slice(0, PER_GROUP)
          .map((b) => ({ key: 'b:' + b.schoolId, kind: 'Branch' as const, title: b.name ?? b.schoolName ?? 'Branch', sub: b.city, path: pathFor('School Management', b.schoolId) }))
      : [];
    return [...screens.slice(0, PER_GROUP), ...people, ...team, ...branches];
  }, [q, modules, describe, students, staff, schools, canBranches]);

  useEffect(() => { setActive(0); }, [q]);

  function go(hit: Hit) {
    onClose();
    navigate(hit.path);
    window.scrollTo({ top: 0 });
  }

  const loadingPeople = q.trim() && ((canStudents && !students) || (canStaff && !staff));
  const placeholder = canStudents ? 'Search screens, children, staff…' : canBranches ? 'Search screens and branches…' : 'Search screens…';

  return (
    <Dialog title="Search" onClose={onClose} size="md">
      <div className="gsearch">
        <label className="gsearch-box">
          <Search size={18} aria-hidden />
          <input ref={input} value={q} onChange={(e) => setQ(e.target.value)} placeholder={placeholder} aria-label="Search"
            aria-controls="gsearch-results" aria-activedescendant={hits[active] ? `gs-${active}` : undefined}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown') { e.preventDefault(); setActive((i) => Math.min(i + 1, hits.length - 1)); }
              if (e.key === 'ArrowUp') { e.preventDefault(); setActive((i) => Math.max(i - 1, 0)); }
              if (e.key === 'Enter' && hits[active]) { e.preventDefault(); go(hits[active]); }
            }} />
        </label>
        <ul id="gsearch-results" className="gsearch-list" role="listbox">
          {hits.map((h, i) => {
            const Icon = ICON[h.kind];
            const showHead = i === 0 || hits[i - 1].kind !== h.kind;
            return (
              <li key={h.key} role="presentation">
                {showHead && <p className="gsearch-group">{GROUP[h.kind]}</p>}
                <button type="button" id={`gs-${i}`} role="option" aria-selected={i === active}
                  className={`gsearch-item ${i === active ? 'active' : ''}`} onMouseEnter={() => setActive(i)} onClick={() => go(h)}>
                  <Icon size={17} aria-hidden />
                  <span><strong>{h.title}</strong>{h.sub && <small>{h.sub}</small>}</span>
                </button>
              </li>
            );
          })}
        </ul>
        {!hits.length && !loadingPeople && <p className="hint" style={{ margin: '8px 4px' }}>Nothing matches “{q}”.</p>}
        {loadingPeople && <p className="hint" style={{ margin: '8px 4px' }}>Looking through records…</p>}
      </div>
    </Dialog>
  );
}
