import { useEffect, useMemo, useRef, useState } from 'react';
import { Building2, Copy, FileText, GraduationCap, LayoutGrid, Search, Sparkles, UserRound } from 'lucide-react';
import Dialog from './ui/Dialog';
import { aiApi, fetchStaff, fetchStudents, type AiAnswer, type AiDraft, type AiStatus, type AiSuggestion } from '../api';
import { stashNoticeDraft } from './communication/ComposeNotice';
import { navigate, pathFor } from '../routes';

type Hit = { key: string; kind: 'Ask' | 'Screen' | 'Child' | 'Staff' | 'Branch'; title: string; sub?: string; path: string; question?: string };

const ICON = { Ask: Sparkles, Screen: LayoutGrid, Child: GraduationCap, Staff: UserRound, Branch: Building2 } as const;
const PER_GROUP = 6;
// Typed like a question: the Ask entry goes first instead of last.
const QUESTION = /\?\s*$|^(how|what|when|which|who|whose|why|where|is|are|was|were|do|does|did|can|show|list|tell|give|compare)\b/i;
const GROUP = { Ask: 'Assistant', Screen: 'Screens', Child: 'Children', Staff: 'Staff', Branch: 'Branches' } as const;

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
  const [ai, setAi] = useState<AiStatus | null>(null);
  const [suggestions, setSuggestions] = useState<AiSuggestion[]>([]);
  const [asked, setAsked] = useState<{ question: string; loading: boolean; result?: AiAnswer; error?: string } | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const canStudents = !!schoolId && modules.includes('Student Management');
  const canStaff = !!schoolId && modules.includes('Staff Management');
  const canBranches = modules.includes('School Management') && !!schools?.length;

  useEffect(() => { input.current?.focus(); }, []);
  useEffect(() => {
    aiApi.status().then((s) => {
      setAi(s);
      if (s.available) aiApi.suggestions().then(setSuggestions).catch(() => setSuggestions([]));
    }).catch(() => setAi(null));
  }, []);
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
    if (!term) {
      // An empty box offers the assistant's ready-made questions (the MCP prompts for this role) first.
      const tries: Hit[] = ai?.available
        ? suggestions.slice(0, 4).map((x) => ({ key: 'try:' + x.name, kind: 'Ask' as const, title: x.title, sub: x.question, path: '', question: x.question }))
        : [];
      return [...tries, ...screens.slice(0, tries.length ? 5 : 8)];
    }
    const ask: Hit[] = ai?.available && term.length >= 3
      ? [{ key: 'ask', kind: 'Ask', title: `Ask: “${q.trim()}”`, sub: 'The assistant answers from your school’s figures', path: '' }]
      : [];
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
    const found = [...screens.slice(0, PER_GROUP), ...people, ...team, ...branches];
    return QUESTION.test(q.trim()) || !found.length ? [...ask, ...found] : [...found, ...ask];
  }, [q, modules, describe, students, staff, schools, canBranches, ai, suggestions]);

  useEffect(() => { setActive(0); }, [q]);

  async function askNow(question: string) {
    setAsked({ question, loading: true });
    try {
      const result = await aiApi.ask(question);
      setAsked({ question, loading: false, result });
      setAi((a) => (a ? { ...a, usedToday: result.usedToday, dailyLimit: result.dailyLimit } : a));
    } catch (e) {
      setAsked({ question, loading: false, error: e instanceof Error ? e.message : 'The assistant could not answer.' });
    }
  }

  function go(hit: Hit) {
    if (hit.kind === 'Ask') {
      const question = hit.question ?? q.trim();
      if (hit.question) setQ(question);
      void askNow(question);
      return;
    }
    onClose();
    navigate(hit.path);
    window.scrollTo({ top: 0 });
  }

  const loadingPeople = q.trim() && ((canStudents && !students) || (canStaff && !staff));
  const basePlaceholder = canStudents ? 'Search screens, children, staff…' : canBranches ? 'Search screens and branches…' : 'Search screens…';
  const placeholder = ai?.available ? basePlaceholder.replace('…', ', or ask a question…') : basePlaceholder;
  const showAnswer = !!asked && asked.question === q.trim();
  const left = ai ? Math.max(ai.dailyLimit - ai.usedToday, 0) : 0;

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
              if (e.key === 'Enter' && showAnswer) { e.preventDefault(); return; }
              if (e.key === 'Enter' && hits[active]) { e.preventDefault(); go(hits[active]); }
            }} />
        </label>
        {showAnswer && asked && (
          <div className="gsearch-answer" role="status" aria-live="polite">
            <p className="gsearch-group"><Sparkles size={14} aria-hidden /> Assistant</p>
            {asked.loading ? <p className="muted">Looking at the figures… this can take up to half a minute.</p>
              : asked.error ? <p className="error" style={{ margin: 0 }}>{asked.error}</p>
              : <p className={asked.result?.status === 'OK' ? 'gsearch-answer-text' : 'muted'}>{asked.result?.answer}</p>}
            {!asked.loading && asked.result?.drafts?.map((d, i) => (
              <DraftCard key={i} draft={d} canOpen={modules.includes('Communication')} onOpen={() => {
                stashNoticeDraft(d);
                onClose();
                navigate(pathFor('Communication', 'board', 'new'));
              }} />
            ))}
            {!asked.loading && (
              <p className="hint" style={{ margin: 0 }}>
                {left} of {ai?.dailyLimit ?? 0} questions left today. Answers can be wrong: check the screen before you act on one.
                Names are swapped out before a question leaves the school’s server.
              </p>
            )}
          </div>
        )}
        {!showAnswer && <ul id="gsearch-results" className="gsearch-list" role="listbox">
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
        </ul>}
        {!showAnswer && !hits.length && !loadingPeople && <p className="hint" style={{ margin: '8px 4px' }}>Nothing matches “{q}”.</p>}
        {!showAnswer && loadingPeople && <p className="hint" style={{ margin: '8px 4px' }}>Looking through records…</p>}
      </div>
    </Dialog>
  );
}

const AUDIENCE_LABEL: Record<string, string> = { PARENT: 'parents', TEACHER: 'teachers', STAFF: 'staff', '': 'everyone' };

/** A notice the assistant drafted. It is never posted from here: the person opens it in Communication, checks it, and posts. */
function DraftCard({ draft, canOpen, onOpen }: { draft: AiDraft; canOpen: boolean; onOpen: () => void }) {
  const [copied, setCopied] = useState(false);
  const text = [draft.title, draft.body, draft.titleHi, draft.bodyHi].filter(Boolean).join('\n\n');
  return (
    <div className="gsearch-draft">
      <p className="gsearch-group"><FileText size={14} aria-hidden /> Draft notice for {AUDIENCE_LABEL[draft.audience] ?? 'everyone'}</p>
      <strong>{draft.title}</strong>
      <p>{draft.body}</p>
      {(draft.titleHi || draft.bodyHi) && <p lang="hi"><strong>{draft.titleHi}</strong>{draft.titleHi && <br />}{draft.bodyHi}</p>}
      <div className="actions" style={{ justifyContent: 'flex-start', margin: 0 }}>
        {canOpen && <button type="button" className="primary small" onClick={onOpen}>Open in Communication</button>}
        <button type="button" className="secondary small" onClick={() => {
          navigator.clipboard?.writeText(text).then(() => setCopied(true)).catch(() => setCopied(false));
        }}><Copy size={14} aria-hidden /> {copied ? 'Copied' : 'Copy'}</button>
      </div>
      <p className="hint" style={{ margin: 0 }}>Nothing has been sent. Check it, then post it yourself.</p>
    </div>
  );
}
