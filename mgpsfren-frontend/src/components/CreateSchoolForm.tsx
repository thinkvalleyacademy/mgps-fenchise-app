import ThemeColorPicker from './ThemeColorPicker';
import React, { useEffect, useRef, useState } from 'react';
import { checkSchoolCode } from '../api';
import type { CodeCheck, SchoolProfile, SchoolRegistrationPayload, SubscriptionPlan } from '../types';

type Props = {
  initial?: SchoolRegistrationPayload;
  /** Set when editing: the code check ignores this branch's own code. */
  schoolId?: string;
  plans: SubscriptionPlan[];
  submitting?: boolean;
  submitLabel?: string;
  onCancel?: () => void;
  onSubmit: (payload: SchoolRegistrationPayload) => Promise<void>;
  onCreatePlan?: () => void;
};

const TIMEZONES = ['Asia/Kolkata', 'Asia/Kathmandu', 'Asia/Dubai', 'Asia/Singapore', 'Europe/London', 'America/New_York'];

/** The April–March session that today falls in. */
function currentSession(): [string, string] {
  const now = new Date();
  const y = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1;
  return [`${y}-04-01`, `${y + 1}-03-31`];
}

function sessionLabel(start?: string, end?: string) {
  if (!start || !end) return '';
  const a = start.slice(0, 4), b = end.slice(0, 4);
  return a === b ? a : `${a}-${b.slice(2)}`;
}

export default function CreateSchoolForm({ initial, schoolId, plans, submitting, submitLabel = 'Add branch', onCancel, onSubmit, onCreatePlan }: Props) {
  const editing = Boolean(initial);
  const blank = (): SchoolRegistrationPayload => {
    const [s, e] = currentSession();
    return { profile: { timezone: 'Asia/Kolkata', language: 'en' }, sessionStart: s, sessionEnd: e } as SchoolRegistrationPayload;
  };
  const [form, setForm] = useState<SchoolRegistrationPayload>(initial ?? blank());
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [codeState, setCodeState] = useState<CodeCheck | null>(null);
  const codeTouched = useRef(Boolean(initial?.profile?.code));

  useEffect(() => {
    setForm(initial ?? blank());
    setErrors({});
    codeTouched.current = Boolean(initial?.profile?.code);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initial]);

  const p: SchoolProfile = form.profile ?? {};

  function updateField<K extends keyof SchoolRegistrationPayload>(key: K, value: SchoolRegistrationPayload[K]) {
    setForm((cur) => ({ ...cur, [key]: value }));
  }
  function updateProfile<K extends keyof SchoolProfile>(key: K, value: SchoolProfile[K]) {
    setForm((cur) => ({ ...cur, profile: { ...(cur.profile ?? {}), [key]: value } }));
  }

  // Check the code as it is typed; suggest one from the city until the user types their own.
  useEffect(() => {
    const t = window.setTimeout(() => {
      checkSchoolCode({ code: p.code, city: form.city, name: form.name, schoolId })
        .then((r) => {
          setCodeState(r);
          if (!codeTouched.current && r.suggestion && r.suggestion !== p.code) updateProfile('code', r.suggestion);
        })
        .catch(() => setCodeState(null));
    }, 400);
    return () => window.clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [p.code, form.city, form.name, schoolId]);

  function handleLogoChange(event: React.ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    if (!file) return;
    if (!file.type.startsWith('image/')) {
      setErrors((cur) => ({ ...cur, logoUrl: 'Please upload a valid image file' }));
      return;
    }
    if (file.size > 750 * 1024) {
      setErrors((cur) => ({ ...cur, logoUrl: 'Logo must be 750 KB or smaller' }));
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      updateField('logoUrl', String(reader.result));
      setErrors((cur) => { const next = { ...cur }; delete next.logoUrl; return next; });
    };
    reader.readAsDataURL(file);
  }

  function validate(): boolean {
    const e: Record<string, string> = {};
    const phone = (v?: string) => !v || /^[6-9]\d{9}$/.test(v.replace(/\D/g, '').replace(/^91(?=\d{10}$)/, '').replace(/^0(?=\d{10}$)/, ''));
    if (!form.name?.trim()) e.name = 'Branch name is required';
    if (!form.city?.trim()) e.city = 'City is required';
    if (!form.adminEmail || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(form.adminEmail)) e.adminEmail = 'A valid admin email is required';
    if (!phone(form.adminPhone)) e.adminPhone = 'Should be a 10-digit mobile number';
    if (!phone(p.ownerPhone)) e.ownerPhone = 'Should be a 10-digit mobile number';
    if (p.ownerEmail && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(p.ownerEmail)) e.ownerEmail = 'Doesn\'t look like an email address';
    if (form.postalCode && !/^\d{6}$/.test(form.postalCode.trim())) e.postalCode = 'PIN code is 6 digits';
    if (p.gstin && !/^\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$/.test(p.gstin.trim().toUpperCase())) e.gstin = '15 characters, e.g. 09ABCDE1234F1Z5';
    if (p.capacity != null && (p.capacity < 1 || p.capacity > 5000)) e.capacity = 'Between 1 and 5000';
    if (codeState && !codeState.available && p.code) e.code = codeState.problem ?? (codeState.usedBy ? `Already used by ${codeState.usedBy}` : 'Not available');
    if (!editing) {
      if (!form.logoUrl?.trim()) e.logoUrl = 'School logo is required';
      if (!form.sessionStart || !form.sessionEnd) e.session = 'Give the first session\'s dates';
      else if (form.sessionEnd <= form.sessionStart) e.session = 'The session must end after it starts';
    }
    setErrors(e);
    if (Object.keys(e).length) {
      window.setTimeout(() => document.querySelector('.school-form .error')?.scrollIntoView({ block: 'center', behavior: 'smooth' }), 0);
    }
    return Object.keys(e).length === 0;
  }

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (!validate()) return;
    const payload: SchoolRegistrationPayload = {
      ...form,
      profile: {
        ...p,
        code: p.code?.trim().toUpperCase() || undefined,
        gstin: p.gstin?.trim().toUpperCase() ?? '',
        // On edit, 0 clears the capacity; an untouched field is left as it was.
        capacity: p.capacity ?? (editing ? 0 : null),
        statusReason: undefined, statusChangedAt: undefined, statusChangedBy: undefined
      }
    };
    if (editing) { delete payload.sessionStart; delete payload.sessionEnd; }
    await onSubmit(payload);
  }

  const err = (k: string) => (errors[k] ? <small className="error">{errors[k]}</small> : null);

  return (
    <form onSubmit={handleSubmit} className="school-form" noValidate>
      <fieldset className="acct-fieldset">
        <legend>Branch</legend>
        <div className="form-grid">
          <label>
            Branch name
            <input value={form.name ?? ''} onChange={(e) => updateField('name', e.target.value)} placeholder="Sunrise Kids School – Pune" />
            {err('name')}
          </label>
          <label>
            Short code <small className="hint">(also works at sign-in)</small>
            <input value={p.code ?? ''} maxLength={16} placeholder="MGPS-SON" autoCapitalize="characters"
              onChange={(e) => { codeTouched.current = true; updateProfile('code', e.target.value.toUpperCase()); }} />
            {errors.code ? err('code') : p.code && codeState ? (
              codeState.available ? <small className="good-text">Available</small>
                : <small className="error">{codeState.problem ?? `Already used by ${codeState.usedBy}`}{codeState.suggestion ? ` — try ${codeState.suggestion}` : ''}</small>
            ) : null}
          </label>
          <label>
            City
            <input value={form.city ?? ''} onChange={(e) => updateField('city', e.target.value)} placeholder="Sonbhadra" />
            {err('city')}
          </label>
          <label>
            State
            <input value={form.state ?? ''} onChange={(e) => updateField('state', e.target.value)} placeholder="Uttar Pradesh" />
          </label>
          <label>
            Territory / region <small className="hint">(optional)</small>
            <input value={p.territory ?? ''} onChange={(e) => updateProfile('territory', e.target.value)} placeholder="East UP" />
          </label>
          <label>
            PIN code
            <input inputMode="numeric" value={form.postalCode ?? ''} maxLength={6} onChange={(e) => updateField('postalCode', e.target.value.replace(/\D/g, ''))} placeholder="231216" />
            {err('postalCode')}
          </label>
          <label className="full">
            Address
            <textarea rows={2} value={form.address ?? ''} onChange={(e) => updateField('address', e.target.value)} placeholder="Campus address" />
          </label>
          <label>
            Capacity <small className="hint">(children)</small>
            <input type="number" inputMode="numeric" min={1} max={5000} value={p.capacity ?? ''}
              onChange={(e) => updateProfile('capacity', e.target.value === '' ? null : Number(e.target.value))} placeholder="120" />
            {err('capacity')}
          </label>
        </div>
      </fieldset>

      <fieldset className="acct-fieldset">
        <legend>People</legend>
        <div className="form-grid">
          <label>
            Franchisee / owner
            <input value={p.ownerName ?? ''} onChange={(e) => updateProfile('ownerName', e.target.value)} placeholder="Full name" />
          </label>
          <label>
            Owner phone
            <input inputMode="tel" value={p.ownerPhone ?? ''} onChange={(e) => updateProfile('ownerPhone', e.target.value)} placeholder="9876543210" />
            {err('ownerPhone')}
          </label>
          <label>
            Owner email <small className="hint">(optional)</small>
            <input type="email" value={p.ownerEmail ?? ''} onChange={(e) => updateProfile('ownerEmail', e.target.value)} placeholder="owner@example.com" />
            {err('ownerEmail')}
          </label>
          <label>
            Principal
            <input value={p.principalName ?? ''} onChange={(e) => updateProfile('principalName', e.target.value)} placeholder="Full name" />
          </label>
          <label>
            Branch admin email
            <input type="email" value={form.adminEmail ?? ''} disabled={editing} onChange={(e) => updateField('adminEmail', e.target.value)} placeholder="admin@school.example" />
            {editing ? <small className="hint">Change the admin from the branch's Users tab.</small> : err('adminEmail')}
          </label>
          <label>
            Branch admin phone
            <input inputMode="tel" value={form.adminPhone ?? ''} onChange={(e) => updateField('adminPhone', e.target.value)} placeholder="9876543210" />
            {err('adminPhone')}
          </label>
        </div>
      </fieldset>

      <fieldset className="acct-fieldset">
        <legend>Business</legend>
        <div className="form-grid">
          <label>
            GSTIN <small className="hint">(optional)</small>
            <input value={p.gstin ?? ''} maxLength={15} autoCapitalize="characters" onChange={(e) => updateProfile('gstin', e.target.value.toUpperCase())} placeholder="09ABCDE1234F1Z5" />
            {err('gstin')}
          </label>
          <div className="full">
            <span>Subscription plan</span>
            {plans.length > 0 ? (
              <div className="plan-options">
                {plans.map((plan) => (
                  <button key={plan.planId} type="button" className={`plan-option ${plan.planId === form.subscriptionPlanId ? 'active' : ''}`} onClick={() => updateField('subscriptionPlanId', plan.planId)}>
                    <strong>{plan.planName}</strong>
                    <span>{Number(plan.monthlyPrice) ? `₹${Math.round(Number(plan.monthlyPrice)).toLocaleString('en-IN')} a month` : 'Free'}</span>
                    <small>Up to {plan.maxStudents?.toLocaleString('en-IN')} children</small>
                  </button>
                ))}
              </div>
            ) : (
              <div className="empty-state" style={{ padding: 16 }}>
                <p>No subscription plans available yet.</p>
                {onCreatePlan ? <button type="button" className="primary small" onClick={onCreatePlan}>Create new plan</button> : null}
              </div>
            )}
          </div>
        </div>
      </fieldset>

      <fieldset className="acct-fieldset">
        <legend>Setup</legend>
        <div className="form-grid">
          {!editing && (
            <>
              <label>
                First session starts
                <input type="date" value={form.sessionStart ?? ''} onChange={(e) => updateField('sessionStart', e.target.value)} />
              </label>
              <label>
                Ends
                <input type="date" value={form.sessionEnd ?? ''} onChange={(e) => updateField('sessionEnd', e.target.value)} />
                {errors.session ? err('session') : <small className="hint">Opens session {sessionLabel(form.sessionStart, form.sessionEnd)} for the branch.</small>}
              </label>
            </>
          )}
          <label>
            Time zone
            <select value={p.timezone ?? 'Asia/Kolkata'} onChange={(e) => updateProfile('timezone', e.target.value)}>
              {Array.from(new Set([...(p.timezone ? [p.timezone] : []), ...TIMEZONES])).map((z) => <option key={z} value={z}>{z === 'Asia/Kolkata' ? 'India (Asia/Kolkata)' : z}</option>)}
            </select>
          </label>
          <label>
            App language
            <select value={p.language ?? 'en'} onChange={(e) => updateProfile('language', e.target.value)}>
              <option value="en">English</option>
              <option value="hi">Hindi</option>
            </select>
          </label>
          <label className="full">
            School logo {editing && <small className="hint">(leave to keep the current one)</small>}
            <input type="file" accept="image/*" onChange={handleLogoChange} />
            {form.logoUrl ? (
              <img src={form.logoUrl} alt="School logo preview" style={{ width: 72, height: 72, objectFit: 'contain', marginTop: 10, borderRadius: 8, background: 'var(--surface-2)', padding: 6 }} />
            ) : null}
            {err('logoUrl')}
          </label>
          <div className="full">
            <span>Theme colour <small className="hint">(portal colour for this branch's users)</small></span>
            <ThemeColorPicker value={form.themeColor ?? ''} onChange={(c) => updateField('themeColor', c)} />
          </div>
        </div>
      </fieldset>

      <div className="actions">
        <button type="submit" className="primary" disabled={submitting}>{submitting ? 'Saving…' : submitLabel}</button>
        {onCancel ? <button type="button" className="secondary" onClick={onCancel} style={{ marginLeft: 8 }}>Cancel</button> : null}
      </div>
    </form>
  );
}
