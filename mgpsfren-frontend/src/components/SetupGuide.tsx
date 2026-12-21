import { useEffect, useState } from 'react';
import { ArrowRight, CheckCircle2, CircleDashed, Lock } from 'lucide-react';
import { fetchSetupStatus, type SetupStatus, type SetupStep } from '../api';
import { Meter } from './ui/charts';
import { ErrorState, SkeletonRows } from './ui/States';

function useSetupStatus(schoolId: string) {
  const [status, setStatus] = useState<SetupStatus | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let cancelled = false;
    setError(null);
    fetchSetupStatus(schoolId)
      .then((s) => { if (!cancelled) setStatus(s); })
      .catch((e) => { if (!cancelled) setError(e.message || 'Could not check the setup.'); });
    return () => { cancelled = true; };
  }, [schoolId, attempt]);
  return { status, error, retry: () => { setStatus(null); setAttempt((n) => n + 1); } };
}

function progressText(step: SetupStep) {
  if (step.key === 'session') return step.done ? 'Active session set' : 'No active session';
  if (step.key === 'classes') return step.done ? `${step.complete} classes` : 'No classes yet';
  return `${step.complete} of ${step.total} classes`;
}

/** The ordered setup checklist: session → classes → sections → subjects → fee plans → teachers. */
export default function SetupGuide({ schoolId, onOpen }: { schoolId: string; onOpen: (module: string) => void }) {
  const { status, error, retry } = useSetupStatus(schoolId);
  if (error) return <section className="module-panel"><ErrorState message={error} onRetry={retry} /></section>;
  if (!status) return <section className="module-panel"><SkeletonRows rows={6} height={44} /></section>;

  return (
    <section className="module-panel setup-guide">
      <div className="setup-head">
        <div>
          <p className="section-label">{status.sessionName ? `Session ${status.sessionName}` : 'No active session'}</p>
          <h2>{status.percent === 100 ? 'Your school is set up' : `Setup is ${status.percent}% complete`}</h2>
          <p className="muted" style={{ margin: 0 }}>
            {status.stepsDone} of {status.stepsTotal} steps done. Attendance, fees, curriculum and exams all use what you set up here, so work through it in order.
          </p>
        </div>
        <div className="setup-meter">
          <strong>{status.percent}%</strong>
          <Meter value={status.percent} size="lg" status={status.percent === 100 ? 'good' : undefined} label="Setup complete" />
        </div>
      </div>
      <ol className="setup-steps">
        {status.steps.map((step, i) => {
          const isNext = step.key === status.nextStep;
          const state = step.done ? 'done' : step.blocked ? 'blocked' : isNext ? 'next' : 'todo';
          return (
            <li key={step.key} className={`setup-step ${state}`}>
              <span className="setup-icon" aria-hidden>
                {step.done ? <CheckCircle2 size={22} /> : step.blocked ? <Lock size={20} /> : <CircleDashed size={22} />}
              </span>
              <div className="setup-body">
                <div className="setup-title">
                  <strong>{i + 1}. {step.title}</strong>
                  <span className={`status-pill ${step.done ? 'active' : step.blocked ? 'inactive' : 'pending'}`}>
                    {step.done ? 'Done' : step.blocked ? 'Do the step above first' : progressText(step)}
                  </span>
                </div>
                <p className="muted">{step.why} <span className="setup-feeds">Used by {step.feeds.join(', ')}.</span></p>
                {step.total > 1 && !step.done && !step.blocked && (
                  <Meter value={step.complete} max={step.total} label={`${step.title}: ${progressText(step)}`} />
                )}
                {!step.done && !step.blocked && step.missing.length > 0 && (
                  <p className="setup-missing">
                    <span>Missing:</span> {step.missing.slice(0, 12).map((m) => <span key={m} className="chip">{m}</span>)}
                    {step.missing.length > 12 && <span className="muted"> and {step.missing.length - 12} more</span>}
                  </p>
                )}
              </div>
              <button type="button" className={isNext ? 'primary small' : 'secondary small'} disabled={step.blocked}
                onClick={() => onOpen(step.module)}>
                {step.done ? 'Review' : 'Open'} {step.module} <ArrowRight size={15} aria-hidden />
              </button>
            </li>
          );
        })}
      </ol>
    </section>
  );
}

/** A slim dashboard banner shown until setup is complete. */
export function SetupBanner({ schoolId, onOpen }: { schoolId: string; onOpen: (module: string) => void }) {
  const { status } = useSetupStatus(schoolId);
  if (!status || status.percent === 100) return null;
  const next = status.steps.find((s) => s.key === status.nextStep);
  return (
    <div className="setup-banner card">
      <div>
        <strong>Finish setting up your school: {status.percent}% done</strong>
        <Meter value={status.percent} label="Setup complete" />
        {next && <span className="muted">Next: {next.title.toLowerCase()} ({progressText(next)})</span>}
      </div>
      <button type="button" className="primary small" onClick={() => onOpen('Setup Guide')}>Continue setup <ArrowRight size={15} aria-hidden /></button>
    </div>
  );
}
