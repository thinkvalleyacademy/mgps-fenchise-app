import { useEffect, useState } from 'react';
import { createDepartment, createHouse, fetchDepartments, fetchHouses, type SimpleItem } from '../api';

/** School houses (for activities / sports day) and staff departments. */
export default function HousesDepartmentsModule({ schoolId }: { schoolId: string }) {
  const [houses, setHouses] = useState<SimpleItem[]>([]);
  const [departments, setDepartments] = useState<SimpleItem[]>([]);
  const [house, setHouse] = useState({ name: '', color: '#E53935', motto: '' });
  const [dept, setDept] = useState({ name: '', code: '', headName: '' });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  function load() {
    fetchHouses(schoolId).then(setHouses).catch((err) => setError(err.message));
    fetchDepartments(schoolId).then(setDepartments).catch((err) => setError(err.message));
  }

  useEffect(load, [schoolId]);

  async function save(action: () => Promise<unknown>, reset: () => void) {
    setBusy(true);
    setError(null);
    try {
      await action();
      reset();
      load();
    } catch (err: any) {
      setError(err.message || 'Could not save');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="module-panel">
      <div className="module-header">
        <div>
          <p className="section-label">Houses & Departments</p>
          <h2>Student houses and staff departments</h2>
        </div>
        <span className="badge">{houses.length} houses · {departments.length} departments</span>
      </div>
      {error && <p className="error-text">{error}</p>}

      <div className="two-col">
        <div className="card" style={{ padding: 20 }}>
          <h3>Houses</h3>
          <p className="hint">Group students into houses for competitions, assemblies and sports day.</p>
          <form className="form-grid" style={{ margin: '12px 0' }}
            onSubmit={(e) => { e.preventDefault(); save(() => createHouse({ schoolId, ...house }), () => setHouse({ name: '', color: '#E53935', motto: '' })); }}>
            <label>Name <input value={house.name} onChange={(e) => setHouse({ ...house, name: e.target.value })} placeholder="e.g. Red House" required /></label>
            <label>Colour <input type="color" value={house.color} onChange={(e) => setHouse({ ...house, color: e.target.value })} /></label>
            <label className="full">Motto <input value={house.motto} onChange={(e) => setHouse({ ...house, motto: e.target.value })} placeholder="Optional" /></label>
            <div className="actions"><button type="submit" className="primary small" disabled={busy}>Add house</button></div>
          </form>
          {houses.length === 0 ? <p className="hint">No houses yet.</p> : (
            <ul className="simple-list">{houses.map((h) => <li key={h.id}>{h.name}</li>)}</ul>
          )}
        </div>

        <div className="card" style={{ padding: 20 }}>
          <h3>Departments</h3>
          <p className="hint">Used to group staff (e.g. Pre-Primary, Administration, Transport).</p>
          <form className="form-grid" style={{ margin: '12px 0' }}
            onSubmit={(e) => { e.preventDefault(); save(() => createDepartment({ schoolId, ...dept }), () => setDept({ name: '', code: '', headName: '' })); }}>
            <label>Name <input value={dept.name} onChange={(e) => setDept({ ...dept, name: e.target.value })} placeholder="e.g. Pre-Primary" required /></label>
            <label>Code <input value={dept.code} onChange={(e) => setDept({ ...dept, code: e.target.value.toUpperCase() })} placeholder="PP" /></label>
            <label className="full">Head <input value={dept.headName} onChange={(e) => setDept({ ...dept, headName: e.target.value })} placeholder="Optional" /></label>
            <div className="actions"><button type="submit" className="primary small" disabled={busy}>Add department</button></div>
          </form>
          {departments.length === 0 ? <p className="hint">No departments yet.</p> : (
            <ul className="simple-list">{departments.map((d) => <li key={d.id}>{d.name}{d.code ? ` (${d.code})` : ''}</li>)}</ul>
          )}
        </div>
      </div>
    </section>
  );
}
