import React from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { FaInstagram, FaWhatsapp } from "react-icons/fa";
import logo from "../components/public_page/HomePage/Logo.png";
import { CONTACT_DETAILS, WHATSAPP_LINK } from "../constants/contactDetails";
import { openEnquiry, scrollToSection } from "./siteActions";

/** Site footer + floating WhatsApp button, shared by every public page. */
export default function SiteFooter() {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const go = (id) => (pathname === "/" ? scrollToSection(id) : navigate(`/#${id}`));

  return (
    <>
      <footer className="mg-footer">
        <div className="mg-container">
          <div className="mg-footer__grid">
            <div>
              <a className="mg-brand" href="/">
                <img src={logo} alt="" width="54" height="54" />
                <span>
                  <span className="mg-brand__name">Mother&apos;s Goose</span>
                  <span className="mg-brand__tag">Play School</span>
                </span>
              </a>
              <p>
                A caring preschool in Churk, Sonbhadra, where little ones learn through play, stories,
                music and friendship — and grow ready for big school.
              </p>
              <div className="mg-socials">
                <a href={CONTACT_DETAILS.instagram} target="_blank" rel="noopener noreferrer" aria-label="Instagram">
                  <FaInstagram />
                </a>
                <a href={WHATSAPP_LINK} target="_blank" rel="noopener noreferrer" aria-label="WhatsApp">
                  <FaWhatsapp />
                </a>
              </div>
            </div>

            <div>
              <h4>Explore</h4>
              <ul>
                <li><button type="button" onClick={() => go("about")}>About us</button></li>
                <li><button type="button" onClick={() => go("programs")}>Programs</button></li>
                <li><button type="button" onClick={() => { navigate("/gallery"); window.scrollTo({ top: 0 }); }}>Gallery</button></li>
                <li><button type="button" onClick={openEnquiry}>Admission enquiry</button></li>
              </ul>
            </div>

            <div>
              <h4>Visit or call</h4>
              <ul>
                <li>{CONTACT_DETAILS.address}</li>
                <li><a href={`tel:${CONTACT_DETAILS.phone1.replace(/\s/g, "")}`}>{CONTACT_DETAILS.phone1}</a></li>
                <li><a href={`tel:${CONTACT_DETAILS.phone2.replace(/\s/g, "")}`}>{CONTACT_DETAILS.phone2}</a></li>
                <li><a href={`mailto:${CONTACT_DETAILS.email}`}>{CONTACT_DETAILS.email}</a></li>
              </ul>
            </div>
          </div>

          <div className="mg-footer__bottom">
            <span>© {new Date().getFullYear()} Mother&apos;s Goose Play School. All rights reserved.</span>
            <span>Made with care for our little learners.</span>
          </div>
        </div>
      </footer>

      <a className="mg-float-wa" href={WHATSAPP_LINK} target="_blank" rel="noopener noreferrer" aria-label="Chat with us on WhatsApp">
        <FaWhatsapp />
      </a>
    </>
  );
}
