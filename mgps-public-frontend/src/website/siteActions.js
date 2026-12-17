import { useEffect } from "react";

/** Opens the enquiry popup (rendered by quick-registration-popup on every public page). */
export function openEnquiry() {
  window.dispatchEvent(new CustomEvent("openEnquiryModal"));
}

/** Smooth-scrolls to a section, leaving room for the sticky header. */
export function scrollToSection(id) {
  if (id === "top") {
    window.scrollTo({ top: 0, behavior: "smooth" });
    return;
  }
  const el = document.getElementById(id);
  if (!el) return;
  const top = el.getBoundingClientRect().top + window.scrollY - 84;
  window.scrollTo({ top, behavior: "smooth" });
}

/** Fades sections in as they scroll into view (respects reduced-motion via CSS). */
export function useReveal() {
  useEffect(() => {
    const items = document.querySelectorAll(".mg-reveal");
    if (!("IntersectionObserver" in window)) {
      items.forEach((el) => el.classList.add("is-visible"));
      return undefined;
    }
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("is-visible");
            io.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.12 }
    );
    items.forEach((el) => io.observe(el));
    return () => io.disconnect();
  }, []);
}
