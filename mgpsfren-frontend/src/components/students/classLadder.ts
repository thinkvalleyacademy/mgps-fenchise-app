/**
 * The class ladder and the age each class takes, mirroring the server (ClassLadder.java):
 * Playgroup 1½–3½ years on the session's first day, Nursery 2½–4½, LKG 3½–5½, UKG 4½–6½,
 * Class 1 5½–7½ and so on.
 */
export function classRank(name?: string, gradeLevel?: string): number {
  const s = `${name ?? ''} ${gradeLevel ?? ''}`.toLowerCase();
  if (/pre-nursery|pre nursery|playgroup|play group/.test(s)) return 0;
  if (s.includes('nursery')) return 1;
  if (/lkg|kg-1|kg 1|junior kg/.test(s)) return 2;
  if (/ukg|kg-2|kg 2|senior kg/.test(s)) return 3;
  const m = s.match(/(?:class|grade|std)\s*(\d{1,2})/);
  return m ? 3 + Number(m[1]) : 100;
}

export function ageInMonths(dob: string, on: string): number {
  const a = new Date(`${dob}T00:00:00`), b = new Date(`${on}T00:00:00`);
  let months = (b.getFullYear() - a.getFullYear()) * 12 + (b.getMonth() - a.getMonth());
  if (b.getDate() < a.getDate()) months -= 1;
  return months;
}

export const ageLabel = (months: number) => `${Math.floor(months / 12)}y${months % 12 ? ` ${months % 12}m` : ''}`;
const half = (m: number) => (m % 12 === 0 ? `${m / 12}` : `${Math.floor(m / 12)}½`);

/** Null when the age suits the class (or can't be checked); otherwise a short explanation. */
export function ageProblem(cls: { name?: string; gradeLevel?: string } | undefined, dob: string, sessionStart?: string): string | null {
  if (!cls || !dob || !sessionStart) return null;
  const r = classRank(cls.name, cls.gradeLevel);
  if (r >= 100) return null;
  const min = 18 + r * 12, max = min + 24;
  const age = ageInMonths(dob, sessionStart);
  if (age >= min && age < max) return null;
  return `${ageLabel(age)} on the session's first day; ${cls.name} takes ${half(min)} to ${half(max)} years.`;
}
