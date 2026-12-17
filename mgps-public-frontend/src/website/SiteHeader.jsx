import React, { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { FaBars, FaTimes } from "react-icons/fa";
import logo from "../components/public_page/HomePage/Logo.png";
import { openEnquiry, scrollToSection } from "./siteActions";

const LINKS = [
  { id: "top", label: "Home" },
  { id: "about", label: "About" },
  { id: "programs", label: "Programs" },
  { id: "gallery", label: "Gallery", route: "/gallery" },
  { id: "contact", label: "Contact" },
];

/** Sticky site header shared by every public page. */
export default function SiteHeader() {
  const [open, setOpen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const { pathname } = useLocation();
  const navigate = useNavigate();

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 8);
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  const go = (link) => {
    setOpen(false);
    if (link.route) {
      navigate(link.route);
      window.scrollTo({ top: 0 });
    } else if (pathname !== "/") {
      navigate(`/#${link.id}`);
    } else {
      scrollToSection(link.id);
    }
  };

  const isActive = (link) => (link.route ? pathname === link.route : false);

  return (
    <header className={`mg-header ${scrolled ? "is-scrolled" : ""}`}>
      <div className="mg-container mg-header__bar">
        <a className="mg-brand" href="/" aria-label="Mother's Goose Play School — home">
          <img src={logo} alt="" width="54" height="54" />
          <span>
            <span className="mg-brand__name">Mother&apos;s Goose</span>
            <span className="mg-brand__tag">Play School · Churk, Sonbhadra</span>
          </span>
        </a>

        <button
          type="button"
          className="mg-menu-toggle"
          aria-label={open ? "Close menu" : "Open menu"}
          aria-expanded={open}
          onClick={() => setOpen((v) => !v)}
        >
          {open ? <FaTimes /> : <FaBars />}
        </button>

        <nav className={`mg-nav ${open ? "is-open" : ""}`} aria-label="Main">
          {LINKS.map((link) => (
            <button
              key={link.id}
              type="button"
              className={`mg-nav__link ${isActive(link) ? "is-active" : ""}`}
              onClick={() => go(link)}
            >
              {link.label}
            </button>
          ))}
          <button
            type="button"
            className="mg-btn mg-btn--primary mg-btn--sm"
            onClick={() => {
              setOpen(false);
              openEnquiry();
            }}
          >
            Enquire for admission
          </button>
        </nav>
      </div>
    </header>
  );
}
