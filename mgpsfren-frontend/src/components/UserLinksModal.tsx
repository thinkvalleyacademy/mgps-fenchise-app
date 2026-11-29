import { useEffect, useMemo, useState } from 'react';
import {
  fetchClasses,
  fetchParentStudents,
  fetchStudents,
  fetchTeacherClasses,
  saveParentStudents,
  saveTeacherClasses
} from '../api';

type Props = {
  user: { userId: string; firstName?: string; lastName?: string; role: string };
  schoolId: string;
  onClose: () => void;
};

const RELATIONSHIPS = ['Mother', 'Father', 'Guardian'];

/** School admin: assign classes to a teacher, or link children to a parent login. */
export default function UserLinksModal({ user, schoolId, onClose }: Props) {
  const isTeacher = user.role === 'TEACHER';
  const [classes, setClasses] = useState<any[]>([]);
  const [students, setStudents] = useState<any[]>([]);
  const [selectedClasses, setSelectedClasses] = useState<Set<string>>(new Set());
  const [links, setLinks] = useState<Record<string, string>>({});
  const [search, setSearch] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    if (isTeacher) {
      Promise.all([fetchClasses(schoolId), fetchTeacherClasses(user.userId)])
        .then(([all, mine]) => {
          setClasses(all);
          setSelectedClasses(new Set(mine.map((c) => c.classId)));
        })
        .catch((e) => setError(e.message));
    } else {
      Promise.all([fetchStudents(schoolId), fetchParentStudents(user.userId), fetchClasses(schoolId)])
        .then(([all, mine, cls]) => {
          setStudents(all);
          setClasses(cls);
          setLinks(Object.fromEntries(mine.map((c) => [c.studentId, c.relationship ?? ''])));
        })
        .catch((e) => setError(e.message));
    }
  }, [isTeacher, schoolId, user.userId]);

  const className = (id?: string) => classes.find((c) => c.classId === id)?.name ?? '';
  const visibleStudents = useMemo(() => {
    const q = search.trim().toLowerCase();
    const sorted = [...students].sort((a, b) => Number(b.studentId in links) - Number(a.studentId in links));
    if (!q) return sorted.slice(0, 50);
    return sorted.filter((s) => `${s.firstName} ${s.lastName} ${s.admissionNumber ?? ''}`.toLowerCase().includes(q)).slice(0, 50);
  }, [students, search, links]);

  function toggleClass(id: string) {
    setSaved(false);
    setSelectedClasses((cur) => {
      const next = new Set(cur);
      if (next.has(id)) next.delete(id); else next.add(id);
      return next;
    });
  }

  function toggleStudent(id: string) {
    setSaved(false);
    setLinks((cur) => {
      const next = { ...cur };
      if (id in next) delete next[id]; else next[id] = '';
      return next;
    });
  }

  async function save() {
    setSaving(true);
    setError(null);
    try {
      if (isTeacher) {
        await saveTeacherClasses(user.userId, Array.from(selectedClasses));
      } else {
        await saveParentStudents(user.userId, Object.entries(links).map(([studentId, relationship]) => ({ studentId, relationship: relationship || undefined })));
      }
      setSaved(true);
    } catch (e: any) {
      setError(e.message || 'Could not save');
    } finally {
      setSaving(false);
    }
  }

  const name = `${user.firstName ?? ''} ${user.lastName ?? ''}`.trim();

  return (
    <div className="links-overlay" role="dialog" aria-modal="true" aria-label={isTeacher ? 'Assign classes' : 'Link children'}>
      <div className="card links-dialog">
        <div className="module-header">
          <div>
            <p className="section-label">{isTeacher ? 'Teacher classes' : 'Parent access'}</p>
            <h3 style={{ margin: 0 }}>{name || 'User'}</h3>
          </div>
          <button className="secondary" onClick={onClose}>Close</button>
        </div>

        {error && <p className="error-text">{error}</p>}

        {isTeacher ? (
          <>
            <p className="hint">This teacher will only see attendance, exams and notices for the classes ticked here.</p>
            <div className="links-grid">
              {classes.length === 0 && <p className="hint">No classes yet. Create them in Class Management.</p>}
              {classes.map((c) => (
                <label key={c.classId} className="links-option">
                  <input type="checkbox" checked={selectedClasses.has(c.classId)} onChange={() => toggleClass(c.classId)} style={{ width: 'auto' }} />
                  <span>{c.name}</span>
                </label>
              ))}
            </div>
          </>
        ) : (
          <>
            <p className="hint">This parent will only see attendance, fees, progress reports and notices for the children ticked here.</p>
            <input placeholder="Search by name or admission number" value={search} onChange={(e) => setSearch(e.target.value)} style={{ margin: '12px 0' }} />
            <div className="links-list">
              {visibleStudents.map((s) => {
                const linked = s.studentId in links;
                return (
                  <div key={s.studentId} className={`links-row ${linked ? 'selected' : ''}`}>
                    <label className="links-option">
                      <input type="checkbox" checked={linked} onChange={() => toggleStudent(s.studentId)} style={{ width: 'auto' }} />
                      <span>{s.firstName} {s.lastName} <span className="hint">{s.admissionNumber} {className(s.classId)}</span></span>
                    </label>
                    {linked && (
                      <select value={links[s.studentId]} onChange={(e) => { setSaved(false); setLinks({ ...links, [s.studentId]: e.target.value }); }}>
                        <option value="">Relationship</option>
                        {RELATIONSHIPS.map((r) => <option key={r} value={r}>{r}</option>)}
                      </select>
                    )}
                  </div>
                );
              })}
            </div>
          </>
        )}

        <div className="actions" style={{ marginTop: 16 }}>
          <button className="primary" onClick={save} disabled={saving}>{saving ? 'Saving…' : 'Save'}</button>
          {saved && <span className="hint">Saved.</span>}
        </div>
      </div>
    </div>
  );
}
