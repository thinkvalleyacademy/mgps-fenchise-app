import React, { useEffect, useState } from "react";
import { FaWhatsapp, FaCheck } from "react-icons/fa";
import { admissionQuery, fetchBranches } from "../../../apis/EnquiryService";
import { WHATSAPP_LINK } from "../../../constants/contactDetails";
import "./style.css";

// Same names as the classes in the school management system, so the office
// can filter enquiries by class.
const CLASSES = [
  { value: "Playgroup", label: "Playgroup", age: "2–3 yrs" },
  { value: "Nursery", label: "Nursery", age: "3–4 yrs" },
  { value: "LKG", label: "LKG", age: "4–5 yrs" },
  { value: "UKG", label: "UKG", age: "5–6 yrs" },
];

const EMPTY = { fullName: "", mobileNumber: "", email: "", childName: "", class: "", branchId: "", query: "" };

/** Indian mobile: 10 digits starting 6–9, optionally written with +91 / 0. */
function normaliseMobile(raw) {
  const digits = String(raw).replace(/\D/g, "").replace(/^(91|0)(?=\d{10}$)/, "");
  return /^[6-9]\d{9}$/.test(digits) ? digits : null;
}

const QuickRegistrationForm = ({ onClose }) => {
  const [form, setForm] = useState(EMPTY);
  const [errors, setErrors] = useState({});
  const [status, setStatus] = useState("idle"); // idle | sending | done
  const [serverError, setServerError] = useState("");
  // With more than one branch the family picks the nearest; with one, it is routed there automatically.
  const [branches, setBranches] = useState([]);
  useEffect(() => { fetchBranches().then(setBranches); }, []);

  const set = (name, value) => {
    setForm((f) => ({ ...f, [name]: value }));
    setErrors((e) => ({ ...e, [name]: undefined }));
  };

  const validate = () => {
    const e = {};
    if (form.fullName.trim().length < 2) e.fullName = "Please enter your name.";
    if (!normaliseMobile(form.mobileNumber)) e.mobileNumber = "Please enter a valid 10-digit mobile number.";
    if (form.email.trim() && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) e.email = "This email doesn't look right.";
    if (!form.class) e.class = "Please choose a class.";
    setErrors(e);
    return Object.keys(e).length === 0;
  };

  const handleSubmit = async (ev) => {
    ev.preventDefault();
    setServerError("");
    if (!validate()) return;
    setStatus("sending");
    const res = await admissionQuery({
      fullName: form.fullName.trim(),
      mobileNumber: `+91 ${normaliseMobile(form.mobileNumber)}`,
      email: form.email.trim(),
      class: form.class,
      childName: form.childName.trim(),
      branchId: form.branchId,
      query: form.query.trim(),
    });
    if (res && res.success) {
      setStatus("done");
    } else {
      setStatus("idle");
      setServerError((res && res.message) || "Something went wrong. Please try again, or message us on WhatsApp.");
    }
  };

  if (status === "done") {
    const first = form.fullName.trim().split(/\s+/)[0];
    return (
      <div className="mg-enq__done" role="status">
        <span className="mg-enq__tick"><FaCheck /></span>
        <h3>Thank you, {first}!</h3>
        <p>
          We&apos;ve received your enquiry for <strong>{form.class}</strong>. Our team will call you on{" "}
          <strong>+91 {normaliseMobile(form.mobileNumber)}</strong> soon to plan a visit.
        </p>
        <div className="mg-enq__done-actions">
          <a className="mg-enq__btn mg-enq__btn--wa" href={WHATSAPP_LINK} target="_blank" rel="noopener noreferrer">
            <FaWhatsapp /> Message us on WhatsApp
          </a>
          <button type="button" className="mg-enq__btn mg-enq__btn--ghost" onClick={onClose}>Close</button>
        </div>
      </div>
    );
  }

  return (
    <form className="mg-enq__form" onSubmit={handleSubmit} noValidate>
      <div className="mg-enq__field">
        <label htmlFor="enq-name">Parent&apos;s name <span>*</span></label>
        <input id="enq-name" type="text" autoComplete="name" value={form.fullName}
          onChange={(e) => set("fullName", e.target.value)} placeholder="e.g. Priya Sharma"
          aria-invalid={!!errors.fullName} />
        {errors.fullName && <small className="mg-enq__err">{errors.fullName}</small>}
      </div>

      <div className="mg-enq__row">
        <div className="mg-enq__field">
          <label htmlFor="enq-mobile">Mobile number <span>*</span></label>
          <div className="mg-enq__phone">
            <span>+91</span>
            <input id="enq-mobile" type="tel" inputMode="numeric" autoComplete="tel-national" maxLength={14}
              value={form.mobileNumber} onChange={(e) => set("mobileNumber", e.target.value)}
              placeholder="98765 43210" aria-invalid={!!errors.mobileNumber} />
          </div>
          {errors.mobileNumber && <small className="mg-enq__err">{errors.mobileNumber}</small>}
        </div>
        <div className="mg-enq__field">
          <label htmlFor="enq-email">Email <em>(optional)</em></label>
          <input id="enq-email" type="email" autoComplete="email" value={form.email}
            onChange={(e) => set("email", e.target.value)} placeholder="you@example.com"
            aria-invalid={!!errors.email} />
          {errors.email && <small className="mg-enq__err">{errors.email}</small>}
        </div>
      </div>

      <div className="mg-enq__field">
        <label htmlFor="enq-child">Child&apos;s name <em>(optional)</em></label>
        <input id="enq-child" type="text" autoComplete="off" value={form.childName}
          onChange={(e) => set("childName", e.target.value)} placeholder="e.g. Aarav" />
      </div>

      <fieldset className="mg-enq__field">
        <legend>Admission for <span>*</span></legend>
        <div className="mg-enq__chips">
          {CLASSES.map((c) => (
            <label key={c.value} className={`mg-enq__chip ${form.class === c.value ? "is-on" : ""}`}>
              <input type="radio" name="enq-class" value={c.value} checked={form.class === c.value}
                onChange={() => set("class", c.value)} />
              <strong>{c.label}</strong>
              <small>{c.age}</small>
            </label>
          ))}
        </div>
        {errors.class && <small className="mg-enq__err">{errors.class}</small>}
      </fieldset>

      {branches.length > 1 && (
        <div className="mg-enq__field">
          <label htmlFor="enq-branch">Nearest branch <em>(optional)</em></label>
          <select id="enq-branch" value={form.branchId} onChange={(e) => set("branchId", e.target.value)}>
            <option value="">Not sure, please advise</option>
            {branches.map((b) => <option key={b.id} value={b.id}>{b.city ? `${b.city} · ${b.name}` : b.name}</option>)}
          </select>
        </div>
      )}

      <div className="mg-enq__field">
        <label htmlFor="enq-query">Anything you&apos;d like to ask? <em>(optional)</em></label>
        <textarea id="enq-query" rows="2" value={form.query} onChange={(e) => set("query", e.target.value)}
          placeholder="Timings, van facility, a good time to call…" />
      </div>

      {serverError && <div className="mg-enq__alert" role="alert">{serverError}</div>}

      <button type="submit" className="mg-enq__btn mg-enq__btn--primary" disabled={status === "sending"}>
        {status === "sending" ? <><span className="mg-enq__spin" /> Sending…</> : "Request a call back"}
      </button>
      <p className="mg-enq__note">We only use your number to talk about admission. No spam.</p>
    </form>
  );
};

export default QuickRegistrationForm;
