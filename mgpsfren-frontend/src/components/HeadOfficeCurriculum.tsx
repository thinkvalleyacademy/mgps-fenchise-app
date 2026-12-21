import { useCallback, useEffect, useMemo, useState } from 'react';
import { useRouteTab } from '../routes';
import { BookOpenCheck, CheckCircle2, GitBranch, Send, Upload } from 'lucide-react';
import {
  BranchCompliance,
  CurriculumTrack,
  DAY_SHORT,
  formatDate,
  headOfficeCurriculumApi as api,
  PeriodInput,
  PushResult,
  ReleaseView,
  TemplateDay,
  TemplateOverview,
  TemplatePeriod,
  TemplateWeek,
  TRACK_LABELS
} from '../curriculumApi';
import Dialog from './ui/Dialog';
import { ErrorState, SkeletonRows } from './ui/States';
import { Kpi, Meter } from './ui/charts';

type Tab = 'template' | 'publish' | 'branches';

const TRACKS = Object.keys(TRACK_LABELS) as CurriculumTrack[];

function errorText(err: unknown, fallback: string): string {
  return err instanceof Error && err.message ? err.message : fallback;
}

function dateTime(iso: string | null | undefined): string {
  if (!iso) return '';
  return new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
}

function pct(done: number, due: number): number {
  return due > 0 ? Math.round((100 * done) / due) : 0;
}

/**
 * Head office curriculum: one draft that head office edits, numbered releases published from it,
 * pushing a release to chosen branches, and each branch's adoption and progress.
 */
export function HeadOfficeCurriculum() {
  const [tab, setTab] = useRouteTab<Tab>(['template', 'publish', 'branches'], 'branches');
  const [overview, setOverview] = useState<TemplateOverview | null>(null);
  const [overviewError, setOverviewError] = useState('');
  const [attempt, setAttempt] = useState(0);

  const loadOverview = useCallback(() => {
    setOverviewError('');
    api.overview().then(setOverview).catch(err => setOverviewError(errorText(err, 'Could not load the curriculum template.')));
  }, []);
  useEffect(loadOverview, [loadOverview, attempt]);

  const tabs: { id: Tab; label: string }[] = [
    { id: 'branches', label: 'Branches' },
    { id: 'template', label: 'Edit template' },
    { id: 'publish', label: 'Publish & push' }
  ];

  return (
    <section className="module-panel cur-module">
      <div className="module-header">
        <div>
          <p className="section-label">Curriculum</p>
          <h2>Head office curriculum</h2>
        </div>
        {overview && (
          <span className={overview.draftChanged ? 'badge warning' : 'badge'}>
            {overview.latestVersion ? `Latest release v${overview.latestVersion}` : 'Not published yet'}
            {overview.draftChanged ? ' · unpublished changes' : ''}
          </span>
        )}
      </div>

      <div className="cur-toolbar">
        <div className="cur-tabs" role="tablist">
          {tabs.map(t => (
            <button key={t.id} type="button" role="tab" aria-selected={tab === t.id}
              className={tab === t.id ? 'cur-tab active' : 'cur-tab'} onClick={() => setTab(t.id)}>
              {t.label}
            </button>
          ))}
        </div>
      </div>

      {overviewError && tab !== 'branches' && <ErrorState message={overviewError} onRetry={() => setAttempt(a => a + 1)} />}
      {tab === 'branches' && <BranchesView latestVersion={overview?.latestVersion ?? null} onGoPublish={() => setTab('publish')} />}
      {tab === 'template' && !overviewError && (overview
        ? <TemplateEditor overview={overview} onChanged={loadOverview} />
        : <SkeletonRows rows={6} label="Loading template" />)}
      {tab === 'publish' && !overviewError && (overview
        ? <PublishView overview={overview} onChanged={loadOverview} />
        : <SkeletonRows rows={4} label="Loading releases" />)}
    </section>
  );
}

// ------------------------------------------------------------------ Branches (compliance)

const PILL = { good: 'active', warning: 'pending', critical: 'due', neutral: 'inactive' } as const;

function versionStatus(row: BranchCompliance, latest: number | null): { label: string; tone: 'good' | 'warning' | 'critical' | 'neutral' } {
  if (row.error) return { label: 'Unavailable', tone: 'critical' };
  if (row.appliedVersion == null) return { label: 'Not loaded', tone: 'critical' };
  if (row.appliedVersion === 0) return { label: latest ? 'Built-in only' : 'Built-in', tone: latest ? 'warning' : 'neutral' };
  if (latest != null && row.appliedVersion < latest) return { label: `v${row.appliedVersion} · behind`, tone: 'warning' };
  return { label: `v${row.appliedVersion} · up to date`, tone: 'good' };
}

function BranchesView({ latestVersion, onGoPublish }: { latestVersion: number | null; onGoPublish: () => void }) {
  const [rows, setRows] = useState<BranchCompliance[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setError('');
    setRows(null);
    api.compliance().then(setRows).catch(err => setError(errorText(err, 'Could not load branch status.')));
  }, [attempt]);

  const loading = rows === null && !error;
  const list = rows ?? [];
  const upToDate = list.filter(r => versionStatus(r, latestVersion).tone === 'good').length;
  const due = list.reduce((n, r) => n + r.daysDue, 0);
  const done = list.reduce((n, r) => n + r.daysCompleted, 0);
  const local = list.reduce((n, r) => n + r.localPeriods, 0);

  if (error) return <ErrorState message={error} onRetry={() => setAttempt(a => a + 1)} />;

  return (
    <div className="ho-cur">
      <div className="kpi-row">
        <Kpi loading={loading} label={latestVersion ? `On latest release (v${latestVersion})` : 'Branches'}
          value={latestVersion ? `${upToDate} of ${list.length}` : list.length}
          icon={<GitBranch size={18} />}
          sub={latestVersion ? (upToDate < list.length ? 'Push from "Publish & push"' : 'All branches current') : 'No release published yet'} />
        <Kpi loading={loading} label="Days taught to date" value={`${pct(done, due)}%`} icon={<BookOpenCheck size={18} />}
          sub={`${done.toLocaleString('en-IN')} of ${due.toLocaleString('en-IN')} planned days marked done`} />
        <Kpi loading={loading} label="Branch additions" value={local.toLocaleString('en-IN')} icon={<CheckCircle2 size={18} />}
          sub="Periods branches added on top of head office plans" />
      </div>

      {!latestVersion && !loading && (
        <p className="notice">
          Branches are using the built-in curriculum. Edit the template if needed, then publish it as release v1 and push it to branches.{' '}
          <button type="button" className="link-button" onClick={onGoPublish}>Publish & push</button>
        </p>
      )}

      {loading ? <SkeletonRows rows={4} label="Loading branches" /> : list.length === 0 ? (
        <p className="cur-empty">No active branches yet.</p>
      ) : (
        <div className="table-wrap">
          <table className="module-table">
            <thead>
              <tr>
                <th>Branch</th>
                <th>Curriculum</th>
                <th>Classes with plans</th>
                <th>Days taught to date</th>
                <th>Own additions</th>
                <th>Last day marked done</th>
              </tr>
            </thead>
            <tbody>
              {list.map(r => {
                const status = versionStatus(r, latestVersion);
                const p = pct(r.daysCompleted, r.daysDue);
                return (
                  <tr key={r.schoolId}>
                    <td>
                      <strong>{r.schoolName}</strong>
                      <div className="cur-muted">{[r.city, r.sessionName].filter(Boolean).join(' · ') || 'No active session'}</div>
                    </td>
                    <td>
                      <span className={`status-pill ${PILL[status.tone]}`}>{status.label}</span>
                      {r.lastPushFailed && <div className="error-text small">Last push failed: {r.lastPushMessage}</div>}
                      {r.error && <div className="error-text small">{r.error}</div>}
                    </td>
                    <td>{r.classesWithPlan} of {r.classesTotal}</td>
                    <td style={{ minWidth: 150 }}>
                      {r.daysDue > 0 ? (
                        <>
                          <Meter value={p} status={p >= 85 ? 'good' : p >= 60 ? 'warning' : 'critical'} label={`${r.schoolName}: ${p}% of days taught`} />
                          <span className="cur-muted">{p}% · {r.daysCompleted} of {r.daysDue} days</span>
                        </>
                      ) : <span className="cur-muted">No days due yet</span>}
                    </td>
                    <td>{r.localPeriods}</td>
                    <td>{r.lastCompletedAt ? dateTime(r.lastCompletedAt) : <span className="cur-muted">Never</span>}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ Publish & push

function PublishView({ overview, onChanged }: { overview: TemplateOverview; onChanged: () => void }) {
  const [releases, setReleases] = useState<ReleaseView[] | null>(null);
  const [branches, setBranches] = useState<BranchCompliance[] | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [title, setTitle] = useState('');
  const [notes, setNotes] = useState('');
  const [publishing, setPublishing] = useState(false);
  const [publishError, setPublishError] = useState('');
  const [version, setVersion] = useState<number | null>(null);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [pushing, setPushing] = useState(false);
  const [results, setResults] = useState<PushResult[] | null>(null);

  useEffect(() => {
    setError('');
    Promise.all([api.releases(), api.compliance()]).then(([r, b]) => {
      setReleases(r);
      setBranches(b);
      setVersion(v => v ?? r[0]?.version ?? null);
    }).catch(err => setError(errorText(err, 'Could not load releases.')));
  }, [attempt]);

  const canPublish = overview.draftChanged || overview.latestVersion == null;

  async function publish(e: React.FormEvent) {
    e.preventDefault();
    setPublishing(true);
    setPublishError('');
    try {
      const release = await api.publish(title, notes);
      setTitle('');
      setNotes('');
      setVersion(release.version);
      onChanged();
      setAttempt(a => a + 1);
    } catch (err) {
      setPublishError(errorText(err, 'Could not publish.'));
    } finally {
      setPublishing(false);
    }
  }

  async function push() {
    if (version == null || selected.size === 0) return;
    setPushing(true);
    setResults(null);
    try {
      setResults(await api.push(version, [...selected]));
      setSelected(new Set());
      setAttempt(a => a + 1);
    } catch (err) {
      setResults([{ schoolId: '', schoolName: null, ok: false, message: errorText(err, 'Push failed'), daysUpdated: 0, daysKept: 0 }]);
    } finally {
      setPushing(false);
    }
  }

  function toggle(id: string) {
    setSelected(prev => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id); else next.add(id);
      return next;
    });
  }

  if (error) return <ErrorState message={error} onRetry={() => setAttempt(a => a + 1)} />;
  if (!releases || !branches) return <SkeletonRows rows={5} label="Loading releases" />;

  return (
    <div className="ho-cur ho-publish">
      <form className="card ho-card" onSubmit={publish}>
        <h3><Upload size={17} aria-hidden /> Publish the draft</h3>
        {canPublish ? (
          <p className="cur-muted">
            {overview.latestVersion == null
              ? 'Nothing has been published yet. Publishing freezes the current template as release v1.'
              : `The draft has changes since v${overview.latestVersion}${overview.draftUpdatedBy ? ` (last edit by ${overview.draftUpdatedBy}, ${dateTime(overview.draftUpdatedAt)})` : ''}.`}
          </p>
        ) : (
          <p className="cur-muted">The draft is the same as v{overview.latestVersion}. Edit the template to prepare the next release.</p>
        )}
        <label>Release title<input value={title} onChange={e => setTitle(e.target.value)} required disabled={!canPublish}
          placeholder="e.g. Term 2 update" maxLength={200} /></label>
        <label>What changed (for branches)<textarea rows={2} value={notes} onChange={e => setNotes(e.target.value)} disabled={!canPublish}
          placeholder="e.g. New rhymes in weeks 12–14; Diwali week reworked" /></label>
        {publishError && <p className="alert alert-error">{publishError}</p>}
        <div><button type="submit" className="primary" disabled={!canPublish || publishing || !title.trim()}>
          {publishing ? 'Publishing…' : `Publish as v${(overview.latestVersion ?? 0) + 1}`}
        </button></div>
      </form>

      <div className="card ho-card">
        <h3><Send size={17} aria-hidden /> Push a release to branches</h3>
        {releases.length === 0 ? <p className="cur-muted">Publish a release first.</p> : (
          <>
            <p className="cur-muted">
              Pushing copies the release into each branch's active session. Days a branch has already marked complete,
              and activities the branch added itself, are kept.
            </p>
            <label>Release
              <select value={version ?? ''} onChange={e => setVersion(Number(e.target.value))}>
                {releases.map(r => <option key={r.version} value={r.version}>v{r.version} · {r.title} · {formatDate(r.publishedAt.slice(0, 10))}</option>)}
              </select>
            </label>
            <div className="ho-branch-picks">
              <label className="ho-pick all">
                <input type="checkbox" checked={selected.size === branches.length && branches.length > 0}
                  onChange={e => setSelected(e.target.checked ? new Set(branches.map(b => b.schoolId)) : new Set())} />
                <span>All branches</span>
              </label>
              {branches.map(b => (
                <label key={b.schoolId} className="ho-pick">
                  <input type="checkbox" checked={selected.has(b.schoolId)} onChange={() => toggle(b.schoolId)} />
                  <span>{b.schoolName}</span>
                  <span className="cur-muted">{b.appliedVersion ? `has v${b.appliedVersion}` : b.appliedVersion === 0 ? 'built-in' : 'not loaded'}</span>
                </label>
              ))}
            </div>
            <div><button type="button" className="primary" disabled={pushing || selected.size === 0 || version == null} onClick={push}>
              {pushing ? 'Pushing…' : `Push v${version} to ${selected.size} branch${selected.size === 1 ? '' : 'es'}`}
            </button></div>
            {results && (
              <ul className="ho-results">
                {results.map((r, i) => (
                  <li key={r.schoolId || i} className={r.ok ? 'ok' : 'failed'}>
                    <strong>{r.schoolName ?? 'Push'}</strong>: {r.ok
                      ? `updated ${r.daysUpdated} days${r.daysKept ? `, kept ${r.daysKept} completed days` : ''}`
                      : r.message}
                  </li>
                ))}
              </ul>
            )}
          </>
        )}
      </div>

      <div className="card ho-card">
        <h3>Releases</h3>
        {releases.length === 0 ? <p className="cur-muted">No releases yet.</p> : (
          <ol className="ho-release-list">
            {releases.map(r => (
              <li key={r.version}>
                <div><strong>v{r.version} · {r.title}</strong> <span className="cur-muted">{dateTime(r.publishedAt)}{r.publishedBy ? ` · ${r.publishedBy}` : ''}</span></div>
                {r.notes && <p>{r.notes}</p>}
                <span className="cur-muted">Pushed to {r.branches} branch{r.branches === 1 ? '' : 'es'}</span>
              </li>
            ))}
          </ol>
        )}
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ Template editor

function TemplateEditor({ overview, onChanged }: { overview: TemplateOverview; onChanged: () => void }) {
  const [track, setTrack] = useState<CurriculumTrack>('PLAY_NURSERY');
  const [weekNo, setWeekNo] = useState(overview.weeks[0]?.weekNo ?? 1);
  const [week, setWeek] = useState<TemplateWeek | null>(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [editingPeriod, setEditingPeriod] = useState<{ day: TemplateDay; periodNo: number; period?: TemplatePeriod } | null>(null);
  const [editingDay, setEditingDay] = useState<TemplateDay | null>(null);
  const [confirmReset, setConfirmReset] = useState(false);

  useEffect(() => {
    setError('');
    setWeek(null);
    api.week(track, weekNo).then(setWeek).catch(err => setError(errorText(err, 'Could not load the week.')));
  }, [track, weekNo, attempt]);

  const months = useMemo(() => {
    const groups: { month: string; weeks: TemplateOverview['weeks'] }[] = [];
    overview.weeks.forEach(w => {
      const last = groups[groups.length - 1];
      if (last && last.month === w.month) last.weeks.push(w); else groups.push({ month: w.month, weeks: [w] });
    });
    return groups;
  }, [overview.weeks]);

  function saved(updated: TemplateWeek) {
    setWeek(updated);
    onChanged();
  }

  async function reset() {
    await api.resetDraft();
    setConfirmReset(false);
    onChanged();
    setAttempt(a => a + 1);
  }

  return (
    <div className="ho-cur">
      <div className="cur-toolbar">
        <div className="cur-filters">
          <label>Track
            <select value={track} onChange={e => setTrack(e.target.value as CurriculumTrack)}>
              {TRACKS.map(t => <option key={t} value={t}>{TRACK_LABELS[t]}</option>)}
            </select>
          </label>
        </div>
        <div className="cur-actions">
          <span className="cur-muted">
            {overview.draftChanged
              ? `Draft changed${overview.draftUpdatedBy ? ` by ${overview.draftUpdatedBy}` : ''} ${dateTime(overview.draftUpdatedAt)}. Branches see it after you publish and push.`
              : overview.latestVersion ? `Draft matches v${overview.latestVersion}.` : 'Draft is the built-in curriculum.'}
          </span>
          {overview.draftChanged && <button type="button" className="secondary small" onClick={() => setConfirmReset(true)}>Discard changes</button>}
        </div>
      </div>

      <div className="cur-planner">
        <aside className="cur-week-list">
          {months.map(g => (
            <div key={g.month + g.weeks[0].weekNo}>
              <p className="cur-month">{g.month}</p>
              {g.weeks.map(w => (
                <button key={w.weekNo} type="button" className={w.weekNo === weekNo ? 'cur-week active' : 'cur-week'} onClick={() => setWeekNo(w.weekNo)}>
                  <span>W{w.weekNo} · {w.title ?? w.theme}</span>
                  <span className="cur-muted">{w.written[track] ? 'Lesson plans written' : 'No lesson plans yet'}</span>
                </button>
              ))}
            </div>
          ))}
        </aside>

        <div className="cur-week-detail">
          {error && <ErrorState message={error} onRetry={() => setAttempt(a => a + 1)} />}
          {!error && !week && <SkeletonRows rows={6} label="Loading the week" />}
          {week && (
            <>
              <WeekForm key={`${track}-${week.weekNo}`} week={week} onSaved={saved} />
              <div className="ho-days">
                {week.days.map(d => (
                  <article key={d.day} className="cur-parent-day ho-day">
                    <div className="ho-day-head">
                      <h4>{DAY_SHORT[d.day]} · {d.title ?? <span className="cur-muted">No title</span>}</h4>
                      <button type="button" className="secondary small" onClick={() => setEditingDay(d)}>Edit day</button>
                    </div>
                    {d.periods.length === 0 && <p className="cur-muted">No periods.</p>}
                    <ol className="ho-periods">
                      {d.periods.map(p => (
                        <li key={p.periodNo}>
                          <button type="button" className="cur-link" onClick={() => setEditingPeriod({ day: d, periodNo: p.periodNo, period: p })}>
                            <span className="cur-pno">P{p.periodNo}</span>
                            <span className="ho-period-text"><span className="ho-period-subject">{p.subject}</span><span>{p.topic}</span></span>
                          </button>
                        </li>
                      ))}
                    </ol>
                    <button type="button" className="secondary small"
                      onClick={() => setEditingPeriod({ day: d, periodNo: Math.max(0, ...d.periods.map(p => p.periodNo)) + 1 })}
                      disabled={d.periods.length >= 12}>
                      Add period
                    </button>
                    {d.homeConnection && <p className="cur-home"><strong>At home:</strong> {d.homeConnection}</p>}
                  </article>
                ))}
              </div>
            </>
          )}
        </div>
      </div>

      {editingPeriod && week && (
        <TemplatePeriodDialog track={track} weekNo={week.weekNo} day={editingPeriod.day} periodNo={editingPeriod.periodNo}
          period={editingPeriod.period} onClose={() => setEditingPeriod(null)}
          onSaved={w => { setEditingPeriod(null); saved(w); }} />
      )}
      {editingDay && week && (
        <TemplateDayDialog track={track} weekNo={week.weekNo} day={editingDay} onClose={() => setEditingDay(null)}
          onSaved={w => { setEditingDay(null); saved(w); }} />
      )}
      {confirmReset && (
        <Dialog title="Discard draft changes?" size="sm" onClose={() => setConfirmReset(false)}
          footer={<>
            <button type="button" className="secondary" onClick={() => setConfirmReset(false)}>Keep editing</button>
            <button type="button" className="danger-button" onClick={reset}>Discard changes</button>
          </>}>
          <p>The draft goes back to {overview.latestVersion ? `release v${overview.latestVersion}` : 'the built-in curriculum'}. Branches are not affected.</p>
        </Dialog>
      )}
    </div>
  );
}

function WeekForm({ week, onSaved }: { week: TemplateWeek; onSaved: (w: TemplateWeek) => void }) {
  const [theme, setTheme] = useState(week.theme);
  const [title, setTitle] = useState(week.title ?? '');
  const [outcome, setOutcome] = useState(week.learningOutcome ?? '');
  const [checklist, setChecklist] = useState(week.assessmentChecklist.join('\n'));
  const [note, setNote] = useState(week.trackNote ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [savedAt, setSavedAt] = useState('');

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      onSaved(await api.updateWeek(week.track, week.weekNo, {
        theme, title, learningOutcome: outcome, trackNote: note,
        assessmentChecklist: checklist.split('\n').map(s => s.trim()).filter(Boolean)
      }));
      setSavedAt(new Date().toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' }));
    } catch (err) {
      setError(errorText(err, 'Could not save the week.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="card ho-card cur-form" onSubmit={save}>
      <span className="cur-kicker">Week {week.weekNo} · {week.month} · {TRACK_LABELS[week.track]}</span>
      <div className="ho-two">
        <label>Theme (all tracks)<input value={theme} onChange={e => setTheme(e.target.value)} required maxLength={150} /></label>
        <label>Week title (all tracks)<input value={title} onChange={e => setTitle(e.target.value)} maxLength={200} /></label>
      </div>
      <label>Learning outcome<textarea rows={2} value={outcome} onChange={e => setOutcome(e.target.value)} /></label>
      <label>Friday assessment checklist (one per line)<textarea rows={3} value={checklist} onChange={e => setChecklist(e.target.value)} /></label>
      <label>Note for teachers<textarea rows={2} value={note} onChange={e => setNote(e.target.value)} /></label>
      {error && <p className="alert alert-error">{error}</p>}
      <div className="cur-drawer-foot">
        {savedAt && <span className="cur-muted">Saved {savedAt}</span>}
        <button type="submit" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save week'}</button>
      </div>
    </form>
  );
}

function TemplateDayDialog({ track, weekNo, day, onClose, onSaved }: {
  track: CurriculumTrack; weekNo: number; day: TemplateDay; onClose: () => void; onSaved: (w: TemplateWeek) => void;
}) {
  const [title, setTitle] = useState(day.title ?? '');
  const [home, setHome] = useState(day.homeConnection ?? '');
  const [error, setError] = useState('');

  async function save() {
    try {
      onSaved(await api.updateDay(track, weekNo, day.day, { title, homeConnection: home }));
    } catch (err) {
      setError(errorText(err, 'Could not save the day.'));
    }
  }

  return (
    <Dialog title={`${DAY_SHORT[day.day]} · week ${weekNo}`} subtitle={TRACK_LABELS[track]} onClose={onClose}
      footer={<>
        <button type="button" className="secondary" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" onClick={save}>Save day</button>
      </>}>
      <div className="cur-form">
        <label>Day title<input value={title} onChange={e => setTitle(e.target.value)} maxLength={200} /></label>
        <label>Home connection (shown to parents)<textarea rows={3} value={home} onChange={e => setHome(e.target.value)} /></label>
        {error && <p className="alert alert-error">{error}</p>}
      </div>
    </Dialog>
  );
}

function TemplatePeriodDialog({ track, weekNo, day, periodNo, period, onClose, onSaved }: {
  track: CurriculumTrack; weekNo: number; day: TemplateDay; periodNo: number; period?: TemplatePeriod;
  onClose: () => void; onSaved: (w: TemplateWeek) => void;
}) {
  const [form, setForm] = useState({
    subject: period?.subject ?? '',
    learningDomain: period?.learningDomain ?? '',
    topic: period?.topic ?? '',
    objective: period?.objective ?? '',
    materials: period?.materials ?? '',
    steps: (period?.steps ?? []).join('\n'),
    assessment: period?.assessment ?? '',
    durationMinutes: period?.durationMinutes?.toString() ?? ''
  });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const set = (key: keyof typeof form) => (e: { target: { value: string } }) => setForm({ ...form, [key]: e.target.value });

  async function save(e: React.FormEvent) {
    e.preventDefault();
    const body: PeriodInput = {
      subject: form.subject,
      learningDomain: form.learningDomain || null,
      topic: form.topic,
      objective: form.objective || null,
      materials: form.materials || null,
      activitySteps: form.steps.split('\n').map(s => s.trim()).filter(Boolean),
      assessment: form.assessment || null,
      durationMinutes: form.durationMinutes ? Number(form.durationMinutes) : null
    };
    setBusy(true);
    try {
      onSaved(await api.savePeriod(track, weekNo, day.day, periodNo, body));
    } catch (err) {
      setError(errorText(err, 'Could not save the period.'));
      setBusy(false);
    }
  }

  async function remove() {
    if (!window.confirm(`Delete P${periodNo} from the master template? Branches get the change with the next release.`)) return;
    try {
      onSaved(await api.deletePeriod(track, weekNo, day.day, periodNo));
    } catch (err) {
      setError(errorText(err, 'Could not delete the period.'));
    }
  }

  return (
    <Dialog variant="drawer" title={`${period ? '' : 'New period · '}P${periodNo} · ${DAY_SHORT[day.day]}`}
      subtitle={`Week ${weekNo} · ${TRACK_LABELS[track]}`} onClose={onClose}>
      <form onSubmit={save} className="cur-form">
        <label>Subject<input value={form.subject} onChange={set('subject')} required maxLength={60} placeholder="English" /></label>
        <label>Topic<input value={form.topic} onChange={set('topic')} required maxLength={200} placeholder="Phonics /s/" /></label>
        <label>Learning domain<input value={form.learningDomain} onChange={set('learningDomain')} maxLength={60} placeholder="Language and literacy" /></label>
        <label>Objective<textarea rows={2} value={form.objective} onChange={set('objective')} /></label>
        <label>Materials<textarea rows={2} value={form.materials} onChange={set('materials')} /></label>
        <label>Activity steps (one per line)<textarea rows={5} value={form.steps} onChange={set('steps')} /></label>
        <label>Assessment<textarea rows={2} value={form.assessment} onChange={set('assessment')} /></label>
        <label>Minutes<input type="number" min={5} max={120} value={form.durationMinutes} onChange={set('durationMinutes')} /></label>
        {error && <p className="alert alert-error">{error}</p>}
        <div className="cur-drawer-foot">
          {period && <button type="button" className="secondary error-text" onClick={remove}>Delete period</button>}
          <button type="submit" className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save period'}</button>
        </div>
      </form>
    </Dialog>
  );
}
