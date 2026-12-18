import React, { useCallback, useEffect, useRef, useState } from "react";
import { FaWhatsapp, FaPhoneAlt, FaTimes } from "react-icons/fa";
import QuickRegistrationForm from "./QuickRegistrationForm";
import { CONTACT_DETAILS } from "../../../constants/contactDetails";
import { ADMISSION_SESSION } from "../../../constants/admission";
import logo from "../HomePage/Logo.png";

const AUTO_OPEN_KEY = "mg-enquiry-popup-shown";
const wa = (phone) => `https://wa.me/${String(phone).replace(/\D/g, "")}`;

/**
 * Admission enquiry popup (Bootstrap modal). Opens on the `openEnquiryModal`
 * window event, and — when autoOpen — once per browser session after 8 seconds.
 */
const AutoOpenModal = ({ autoOpen = true }) => {
  const modalRef = useRef(null);
  // Remount the form after each close so the next visitor sees a fresh form.
  const [formKey, setFormKey] = useState(0);

  const getModal = useCallback(() => {
    const el = document.getElementById("myModal");
    if (!el || !window.bootstrap || !window.bootstrap.Modal) return null;
    if (!modalRef.current) {
      modalRef.current = new window.bootstrap.Modal(el, { keyboard: true, backdrop: true });
      el.addEventListener("hidden.bs.modal", () => setFormKey((k) => k + 1));
      el.addEventListener("shown.bs.modal", () => {
        const first = el.querySelector("input");
        if (first && window.matchMedia("(min-width: 768px)").matches) first.focus();
      });
    }
    return modalRef.current;
  }, []);

  useEffect(() => {
    const open = () => {
      try { sessionStorage.setItem(AUTO_OPEN_KEY, "1"); } catch (e) { /* private mode */ }
      const m = getModal();
      if (m) m.show();
    };
    window.addEventListener("openEnquiryModal", open);

    let alreadyShown = false;
    try { alreadyShown = sessionStorage.getItem(AUTO_OPEN_KEY) === "1"; } catch (e) { /* private mode */ }
    const timer = autoOpen && !alreadyShown ? setTimeout(() => {
      const el = document.getElementById("myModal");
      // Don't interrupt if another dialog is already open.
      if (el && !document.body.classList.contains("modal-open")) open();
    }, 8000) : null;

    return () => {
      if (timer) clearTimeout(timer);
      window.removeEventListener("openEnquiryModal", open);
      if (modalRef.current) {
        try { modalRef.current.hide(); modalRef.current.dispose(); } catch (e) { /* already gone */ }
        modalRef.current = null;
      }
    };
  }, [autoOpen, getModal]);

  const close = () => { const m = getModal(); if (m) m.hide(); };

  return (
    <div className="modal fade mg-enq" id="myModal" tabIndex="-1" aria-labelledby="mgEnqTitle" aria-hidden="true">
      <div className="modal-dialog modal-dialog-centered modal-lg">
        <div className="modal-content">
          <button type="button" className="mg-enq__close" aria-label="Close" onClick={close}>
            <FaTimes />
          </button>
          <div className="mg-enq__grid">
            <aside className="mg-enq__aside">
              <img src={logo} alt="" className="mg-enq__logo" />
              <span className="mg-enq__badge">Admissions open · {ADMISSION_SESSION}</span>
              <h2>Give your child a happy start</h2>
              <p>Share a few details and we&apos;ll call you back to answer your questions and plan a school visit.</p>
              <ul>
                <li>Playgroup to UKG, ages 2–6</li>
                <li>Visit the campus with your child</li>
                <li>Safe, CCTV-monitored school</li>
              </ul>
              <div className="mg-enq__talk">
                <span>Prefer to talk now?</span>
                <a href={wa(CONTACT_DETAILS.phone2)} target="_blank" rel="noopener noreferrer">
                  <FaWhatsapp /> {CONTACT_DETAILS.phone2}
                </a>
                <a href={`tel:${CONTACT_DETAILS.phone1.replace(/\s/g, "")}`}>
                  <FaPhoneAlt /> {CONTACT_DETAILS.phone1}
                </a>
              </div>
            </aside>
            <div className="mg-enq__main">
              <h3 id="mgEnqTitle">Admission enquiry</h3>
              <p className="mg-enq__sub">Takes less than a minute.</p>
              <QuickRegistrationForm key={formKey} onClose={close} />
              <div className="mg-enq__talk mg-enq__talk--mobile">
                <a href={wa(CONTACT_DETAILS.phone2)} target="_blank" rel="noopener noreferrer"><FaWhatsapp /> WhatsApp us</a>
                <a href={`tel:${CONTACT_DETAILS.phone1.replace(/\s/g, "")}`}><FaPhoneAlt /> Call</a>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};

export default AutoOpenModal;
