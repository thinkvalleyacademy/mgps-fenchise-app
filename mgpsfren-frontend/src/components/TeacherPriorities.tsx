import { useEffect, useState } from 'react';
import { CalendarClock, CheckCircle2, ChevronRight, ClipboardList, FileText, Mail, MessageCircleQuestion, Plane, Repeat } from 'lucide-react';
import { fetchMyNotifications, queryApi, teacherApi, timetableApi } from '../api';
import type { InboxNotification, MyLeave, MyLeaveItem, ParentQuery, TeacherWork, TtGrid } from '../api';
import { navigate } from '../routes';
import { publishInbox } from '../inbox';
import Dialog from './ui/Dialog';
import { SkeletonRows } from './ui/States';
import { hm, hmRange, todayDow } from './timetable/WeekGrid';

type Mine = { teacher?: TtGrid };
const fmt = (iso?: string) => (iso ? new Date(`${iso.slice(0, 10)}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }) : '');
const range = (a: string, b: string) => (a === b ? fmt(a) : `${fmt(a)} – ${fmt(b)}`);
const plural = (n: number, w: string) => `${n} ${w}${n === 1 ? '' : 's'}`;

type Row = { key: string; icon: JSX.Element; text: JSX.Element; sub?: string; action: string; go: () => void; tone?: 'warning' | 'critical' };

/**
 * The top of a teacher's home (#73): what needs them now, today's periods, and their own leave.
 * Each row opens the screen where it is done.
 */
export default function TeacherPriorities({ schoolId, closed }: { schoolId: string; /** Why the school is shut today, from the calendar. */ closed?: string }) {
  const [inbox, setInbox] = useState<InboxNotification[] | null>(null);
  const [queries, setQueries] = useState<ParentQuery[] | null>(null);
  const [work, setWork] = useState<TeacherWork | null>(null);
  const [mine, setMine] = useState<Mine | null>(null);
  const [leave, setLeave] = useState<MyLeave | null>(null);
  const [failed, setFailed] = useState<string[]>([]);
  const [asking, setAsking] = useState(false);

  useEffect(() => {
    const fail = (what: string) => () => setFailed((f) => [...f, what]);
    fetchMyNotifications().then((l) => { setInbox(l); publishInbox(l); }).catch(() => { setInbox([]); fail('messages')(); });
    queryApi.list(schoolId, 'open').then(setQueries).catch(() => { setQueries([]); fail('parent questions')(); });
    teacherApi.work().then(setWork).catch(() => { setWork({ classes: 0, marks: [], reports: [], examsComplete: 0 }); fail('marks')(); });
    timetableApi.mine().then(setMine).catch(() => setMine({}));
    teacherApi.myLeave().then(setLeave).catch(() => { setLeave(null); fail('leave')(); });
  }, [schoolId]);

  const loading = !inbox || !queries || !work;
  const unread = (inbox ?? []).filter((n) => !n.read);
  const notices = unread.filter((n) => n.category === 'ANNOUNCEMENT');
  const messages = unread.filter((n) => n.category !== 'ANNOUNCEMENT');
  const waiting = (queries ?? []).filter((q) => q.unread || !q.lastFromSchool);

  const rows: Row[] = [];
  if (waiting.length) {
    const one = waiting.length === 1 ? waiting[0] : null;
    rows.push({ key: 'q', tone: 'warning', icon: <MessageCircleQuestion size={18} aria-hidden />,
      text: <><strong>{plural(waiting.length, 'parent question')}</strong> waiting for a reply</>,
      sub: one ? `${one.studentName}${one.className ? ` · ${one.className}` : ''}: ${one.subject}` : waiting.slice(0, 3).map((q) => q.studentName).join(', '),
      action: one ? 'Reply' : 'Open', go: () => navigate(one ? `/communication/queries/${one.queryId}` : '/communication/queries') });
  }
  if (notices.length) {
    rows.push({ key: 'n', icon: <Mail size={18} aria-hidden />, text: <><strong>{plural(notices.length, 'new notice')}</strong> from the school</>,
      sub: notices.slice(0, 2).map((n) => n.title).join(' · '), action: 'Read', go: () => navigate('/communication') });
  }
  if (messages.length) {
    const one = messages.length === 1 ? messages[0] : null;
    rows.push({ key: 'm', icon: <Mail size={18} aria-hidden />, text: <><strong>{plural(messages.length, 'new message')}</strong> for you</>,
      sub: messages.slice(0, 2).map((n) => n.title).join(' · '), action: 'Open', go: () => navigate(one?.link || '/communication/inbox') });
  }
  for (const m of work?.marks ?? []) {
    rows.push({ key: `mk${m.examId}`, tone: 'warning', icon: <ClipboardList size={18} aria-hidden />,
      text: <>Enter marks: <strong>{m.examName}</strong> · {m.className}</>, sub: `${m.done} of ${m.expected} entered${m.endDate ? ` · exam ended ${fmt(m.endDate)}` : ''}`,
      action: 'Enter marks', go: () => navigate('/examination') });
  }
  for (const r of work?.reports ?? []) {
    rows.push({ key: `rp${r.examId}`, icon: <FileText size={18} aria-hidden />,
      text: <>Progress reports: <strong>{r.examName}</strong> · {r.className}</>, sub: `${r.done} of ${r.expected} written`,
      action: 'Write reports', go: () => navigate('/examination') });
  }

  // Today's periods from the timetable: my lessons (minus any someone else covers) and cover I take today.
  const g = mine?.teacher;
  const dow = todayDow();
  const todayIso = leave?.today ?? new Date().toISOString().slice(0, 10);
  const periods = g ? [
    ...g.lessons.filter((l) => l.day === dow).map((l) => ({ id: l.id, slot: g.slots.find((s) => s.id === l.slotId), what: l.activity, where: l.sectionName, room: l.room,
      note: l.substitution?.date === todayIso ? `Covered by ${l.substitution.substituteName}` : undefined, cover: false })),
    ...(g.covers ?? []).filter((c) => c.date === todayIso).map((c) => ({ id: c.id, slot: g.slots.find((s) => s.id === c.slotId), what: c.activity, where: c.sectionName, room: undefined,
      note: c.forTeacherName ? `Cover for ${c.forTeacherName}` : 'Cover', cover: true }))
  ].sort((a, b) => (a.slot?.start ?? '').localeCompare(b.slot?.start ?? '')) : [];
  const schoolDay = !!g && g.days.includes(dow);

  const onLeaveToday = (leave?.items ?? []).find((l) => l.status === 'APPROVED' && l.startDate <= todayIso && l.endDate >= todayIso);

  return (
    <div className="prio-grid">
      <section className="card prio-card" aria-labelledby="prio-todo">
        <div className="prio-head"><h3 id="prio-todo">Needs you</h3>{!loading && rows.length > 0 && <span className="chip-n">{rows.length}</span>}</div>
        {loading ? <SkeletonRows rows={3} label="Loading your to-do list" /> : rows.length === 0 ? (
          <p className="prio-clear"><CheckCircle2 size={18} aria-hidden /> You're all caught up: no unanswered questions, new notices or marks to enter.</p>
        ) : (
          <ul className="prio-list">
            {rows.map((r) => (
              <li key={r.key} className={r.tone ? `tone-${r.tone}` : ''}>
                <span className="prio-icon">{r.icon}</span>
                <span className="prio-text"><span>{r.text}</span>{r.sub && <small>{r.sub}</small>}</span>
                <button type="button" className="secondary small" onClick={r.go}>{r.action} <ChevronRight size={14} aria-hidden /></button>
              </li>
            ))}
          </ul>
        )}
        {failed.length > 0 && <p className="muted small" role="status">Couldn't check {failed.join(', ')} just now.</p>}
      </section>

      <section className="card prio-card" aria-labelledby="prio-periods">
        <div className="prio-head"><h3 id="prio-periods">Today's periods</h3>
          <button type="button" className="link-button" onClick={() => navigate('/timetable')}>My week</button></div>
        {!mine ? <SkeletonRows rows={3} label="Loading today's periods" />
          : onLeaveToday ? <p className="muted">You're on leave today. Enjoy the day off.</p>
          : closed ? <p className="muted">School closed today · {closed}.</p>
          : !g ? <p className="muted">You aren't on the timetable yet.</p>
          : !schoolDay ? <p className="muted">No periods today.</p>
          : periods.length === 0 ? <p className="muted">No periods for you today.</p>
          : (
            <ol className="prio-periods">
              {periods.map((p) => (
                <li key={p.id} className={p.cover ? 'is-cover' : p.note ? 'is-covered' : ''}>
                  <span className="prio-time">{p.slot ? `${hmRange(p.slot.start, p.slot.end)}` : ''}</span>
                  <span className="prio-text"><strong>{p.what}</strong><small>{p.where}{p.room ? ` · ${p.room}` : ''}</small></span>
                  {p.note && <span className={`status-pill ${p.cover ? 'pending' : 'inactive'}`}>{p.cover && <Repeat size={11} aria-hidden />} {p.note}</span>}
                </li>
              ))}
            </ol>
          )}
      </section>

      <section className="card prio-card" aria-labelledby="prio-leave">
        <div className="prio-head"><h3 id="prio-leave">My leave</h3>
          {leave?.linked && <button type="button" className="secondary small" onClick={() => setAsking(true)}><Plane size={14} aria-hidden /> Ask for leave</button>}</div>
        {!leave ? (failed.includes('leave') ? <p className="muted">Couldn't load your leave.</p> : <SkeletonRows rows={2} label="Loading your leave" />)
          : !leave.linked ? <p className="muted">Your login isn't linked to a staff record yet, so leave can't be asked for here. Ask the school office.</p>
          : <LeaveSummary items={leave.items} today={leave.today} />}
      </section>

      {asking && leave && <AskLeaveDialog leave={leave} onClose={() => setAsking(false)} onSent={(l) => { setLeave(l); setAsking(false); }} />}
    </div>
  );
}

const STATUS: Record<MyLeaveItem['status'], { label: string; cls: string }> = {
  PENDING: { label: 'Waiting', cls: 'pending' },
  APPROVED: { label: 'Approved', cls: 'paid' },
  REJECTED: { label: 'Not approved', cls: 'suspended' }
};

function LeaveSummary({ items, today }: { items: MyLeaveItem[]; today: string }) {
  // Show what matters: anything waiting or still ahead, then the most recent decisions.
  const current = items.filter((l) => l.status === 'PENDING' || l.endDate >= today);
  const past = items.filter((l) => !current.includes(l)).slice(0, Math.max(0, 3 - current.length));
  const list = [...current.sort((a, b) => a.startDate.localeCompare(b.startDate)), ...past];
  if (list.length === 0) return <p className="muted"><CalendarClock size={15} aria-hidden /> No leave asked for. Use "Ask for leave" and the office is told straight away.</p>;
  // Days of approved leave taken this calendar year, by type (#74).
  const year = today.slice(0, 4);
  const taken = new Map<string, number>();
  items.filter((l) => l.status === 'APPROVED' && l.startDate.slice(0, 4) === year).forEach((l) => {
    const d = Math.round((Date.parse(l.endDate) - Date.parse(l.startDate)) / 86400000) + 1;
    taken.set(l.leaveType, (taken.get(l.leaveType) ?? 0) + d);
  });
  return (
    <>
    {taken.size > 0 && (
      <p className="muted small" style={{ margin: '0 0 6px' }}>Taken in {year}: {[...taken.entries()].map(([t, d]) => `${t.charAt(0) + t.slice(1).toLowerCase()} ${plural(d, 'day')}`).join(' · ')}</p>
    )}
    <ul className="prio-leave">
      {list.map((l) => (
        <li key={l.leaveId}>
          <span className="prio-text"><strong>{range(l.startDate, l.endDate)}</strong>
            <small>{l.leaveType.charAt(0) + l.leaveType.slice(1).toLowerCase()} leave{l.reason ? ` · ${l.reason}` : ''}{l.remarks ? ` · Office: ${l.remarks}` : ''}</small></span>
          <span className={`status-pill ${STATUS[l.status].cls}`}>{STATUS[l.status].label}</span>
        </li>
      ))}
    </ul>
    </>
  );
}

function AskLeaveDialog({ leave, onClose, onSent }: { leave: MyLeave; onClose: () => void; onSent: (l: MyLeave) => void }) {
  const [type, setType] = useState(leave.types.includes('CASUAL') ? 'CASUAL' : leave.types[0] ?? '');
  const [start, setStart] = useState(leave.today);
  const [end, setEnd] = useState(leave.today);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const days = start && end && end >= start ? Math.round((Date.parse(end) - Date.parse(start)) / 86400000) + 1 : 0;

  async function send(e: React.FormEvent) {
    e.preventDefault();
    if (!reason.trim()) { setErr('Add a short reason'); return; }
    setBusy(true); setErr(null);
    try { onSent(await teacherApi.askLeave({ leaveType: type, startDate: start, endDate: end, reason: reason.trim() })); }
    catch (ex) { setErr(ex instanceof Error ? ex.message : 'Could not send'); setBusy(false); }
  }

  return (
    <Dialog title="Ask for leave" subtitle="The head teacher is told straight away and decides in Staff Management." size="sm" onClose={onClose}
      footer={<><button type="button" className="secondary" onClick={onClose}>Cancel</button><button type="submit" form="ask-leave" className="primary" disabled={busy}>{busy ? 'Sending…' : 'Send request'}</button></>}>
      <form id="ask-leave" className="tt-form" onSubmit={send}>
        <label>Type of leave
          <select value={type} onChange={(e) => setType(e.target.value)}>
            {leave.types.map((t) => <option key={t} value={t}>{t.charAt(0) + t.slice(1).toLowerCase()}</option>)}
          </select>
        </label>
        <div className="prio-dates">
          <label>First day<input type="date" value={start} onChange={(e) => { setStart(e.target.value); if (e.target.value > end) setEnd(e.target.value); }} required /></label>
          <label>Last day<input type="date" value={end} min={start} onChange={(e) => setEnd(e.target.value)} required /></label>
        </div>
        {days > 0 && <p className="muted small" style={{ margin: 0 }}>{plural(days, 'day')}</p>}
        <label>Reason<textarea rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Fever, family function" /></label>
        {err && <p className="error" role="alert">{err}</p>}
      </form>
    </Dialog>
  );
}
