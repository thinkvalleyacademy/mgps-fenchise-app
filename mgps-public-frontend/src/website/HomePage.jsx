import React, { useEffect } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { FaPhoneAlt, FaWhatsapp, FaEnvelope, FaMapMarkerAlt, FaInstagram, FaArrowRight } from "react-icons/fa";
import SiteHeader from "./SiteHeader";
import SiteFooter from "./SiteFooter";
import AutoOpenModal from "../components/public_page/quick-register-popup/quick-registration-popup";
import { CONTACT_DETAILS, WHATSAPP_LINK } from "../constants/contactDetails";
import { ADMISSION_SESSION } from "../constants/admission";
import { openEnquiry, scrollToSection, useReveal } from "./siteActions";
import kidsPhoto from "../components/public_page/HomePage/welcomeImages/wc_img1.jpeg";
import festivalPhoto from "../components/public_page/HomePage/welcomeImages/wc_img2.jpeg";
import teachersPhoto from "../components/public_page/HomePage/welcomeImages/wc_img3.jpeg";
import christmasPhoto from "../components/public_page/HomePage/welcomeImages/wc_img4.jpeg";
import "./site.css";

const FEATURES = [
  { icon: "👩‍🏫", tone: "berry", title: "Loving, trained teachers", text: "Patient teachers who know every child by name and treat them like family." },
  { icon: "🛡️", tone: "teal", title: "Safe, CCTV-monitored campus", text: "A secure, child-friendly building where parents can be at ease all day." },
  { icon: "🎨", tone: "sun", title: "Learning through play", text: "Stories, rhymes, art, music and games that make every day an adventure." },
  { icon: "🌱", tone: "sky", title: "Complete development", text: "Language, numbers, motor skills and confidence — growing together." },
  { icon: "🤝", tone: "teal", title: "Parent partnership", text: "Regular updates and PTMs so you are part of your child's journey." },
  { icon: "🌳", tone: "sun", title: "Green, cheerful spaces", text: "Bright classrooms and open play areas designed for little explorers." },
];

const PROGRAMS = [
  { n: 1, emoji: "🧸", name: "Playgroup", age: "2 – 3 years", text: "A gentle first step away from home — colours, shapes, sounds and lots of play.", tags: ["Sensory play", "Rhymes", "Settling in"] },
  { n: 2, emoji: "🌟", name: "Nursery", age: "3 – 4 years", text: "Letters, numbers, stories and creative activities that spark curiosity.", tags: ["Phonics", "Art & craft", "Story time"] },
  { n: 3, emoji: "📚", name: "LKG", age: "4 – 5 years", text: "Early reading, writing and number fun, with discovery and teamwork.", tags: ["Reading", "Numbers", "EVS"] },
  { n: 4, emoji: "🎓", name: "UKG", age: "5 – 6 years", text: "Building the skills and confidence children need for big school.", tags: ["School readiness", "Writing", "Speaking"] },
];

const MOMENTS = [
  { src: kidsPhoto, caption: "Teachers' Day" },
  { src: festivalPhoto, caption: "Janmashtami" },
  { src: christmasPhoto, caption: "Christmas" },
  { src: teachersPhoto, caption: "Our teachers" },
];

export default function HomePage() {
  const { hash } = useLocation();
  const navigate = useNavigate();
  useReveal();

  // Links like /#programs from other pages land on the right section.
  useEffect(() => {
    if (hash === "#enquire") {
      const t = setTimeout(openEnquiry, 300);
      return () => clearTimeout(t);
    }
    if (hash) {
      const id = hash.slice(1);
      const t = setTimeout(() => scrollToSection(id), 60);
      return () => clearTimeout(t);
    }
    return undefined;
  }, [hash]);

  const phone1 = CONTACT_DETAILS.phone1.replace(/\s/g, "");

  return (
    <div className="mg-site">
      <div className="mg-ribbon">
        <div className="mg-container">
          <span>🎉 Admissions open for session {ADMISSION_SESSION} · Playgroup to UKG</span>
          <button type="button" onClick={openEnquiry}>Enquire now</button>
        </div>
      </div>

      <SiteHeader />

      <main>
        {/* ------------------------------------------------------------ hero */}
        <section className="mg-hero" id="top">
          <div className="mg-container mg-hero__grid">
            <div>
              <span className="mg-eyebrow">🪿 Play school · Churk, Sonbhadra</span>
              <h1>
                Where little ones <em>love to learn</em>
              </h1>
              <p className="mg-hero__lead">
                At Mother&apos;s Goose, children grow in a safe, caring and joyful place — building
                confidence, curiosity, creativity and friendships that last.
              </p>
              <div className="mg-hero__actions">
                <button type="button" className="mg-btn mg-btn--primary" onClick={openEnquiry}>
                  Book a school visit <FaArrowRight />
                </button>
                <button type="button" className="mg-btn mg-btn--ghost" onClick={() => scrollToSection("programs")}>
                  Explore programs
                </button>
              </div>
              <div className="mg-hero__facts">
                <div className="mg-fact">
                  <span className="mg-fact__icon mg-tone-berry">👶</span>
                  <span><strong>Ages 2–6</strong><span>Playgroup to UKG</span></span>
                </div>
                <div className="mg-fact">
                  <span className="mg-fact__icon mg-tone-teal">📹</span>
                  <span><strong>CCTV safe</strong><span>Secure campus</span></span>
                </div>
                <div className="mg-fact">
                  <span className="mg-fact__icon mg-tone-sun">🎵</span>
                  <span><strong>Play-based</strong><span>Learning every day</span></span>
                </div>
              </div>
            </div>

            <div className="mg-collage">
              <figure><img src={kidsPhoto} alt="Children celebrating Teachers' Day in their classroom" /></figure>
              <figure><img src={festivalPhoto} alt="Children dressed up for the Janmashtami celebration" /></figure>
              <figure><img src={christmasPhoto} alt="Christmas celebration at school" /></figure>
              <div className="mg-collage__badge">
                <span>🏫</span>
                <span><strong>Admissions open</strong><small>Session {ADMISSION_SESSION}</small></span>
              </div>
            </div>
          </div>
        </section>

        {/* ------------------------------------------------------- why us */}
        <section className="mg-section mg-section--tint" id="why">
          <div className="mg-container">
            <div className="mg-section-head mg-reveal">
              <span className="mg-eyebrow">Why parents choose us</span>
              <h2>A happy first school for your child</h2>
              <p>Everything we do is designed around how young children learn best — through love, play and gentle guidance.</p>
            </div>
            <div className="mg-features">
              {FEATURES.map((f) => (
                <article className="mg-feature mg-reveal" key={f.title}>
                  <span className={`mg-feature__icon mg-tone-${f.tone}`}>{f.icon}</span>
                  <h3>{f.title}</h3>
                  <p>{f.text}</p>
                </article>
              ))}
            </div>
          </div>
        </section>

        {/* ----------------------------------------------------- programs */}
        <section className="mg-section" id="programs">
          <div className="mg-container">
            <div className="mg-section-head mg-reveal">
              <span className="mg-eyebrow">Our programs</span>
              <h2>The right start at every age</h2>
              <p>Four age-appropriate programs that take your child from first steps to school-ready.</p>
            </div>
            <div className="mg-programs">
              {PROGRAMS.map((p) => (
                <article className={`mg-program mg-program--${p.n} mg-reveal`} key={p.name}>
                  <span className="mg-program__emoji" aria-hidden="true">{p.emoji}</span>
                  <span className="mg-program__age">{p.age}</span>
                  <h3>{p.name}</h3>
                  <p>{p.text}</p>
                  <ul>{p.tags.map((t) => <li key={t}>{t}</li>)}</ul>
                </article>
              ))}
            </div>
          </div>
        </section>

        {/* -------------------------------------------------------- about */}
        <section className="mg-section mg-section--tint" id="about">
          <div className="mg-container mg-about">
            <div className="mg-about__photo mg-reveal">
              <img src={teachersPhoto} alt="The Mother's Goose teaching team" />
            </div>
            <div className="mg-reveal">
              <span className="mg-eyebrow">About Mother&apos;s Goose</span>
              <h2>Strong foundations for bright futures</h2>
              <p>
                We are dedicated to a nurturing, inspiring environment where every child feels valued and
                is encouraged to explore their potential. Our classrooms are safe and stimulating spaces
                where children grow, learn and thrive.
              </p>
              <p>
                We emphasise respect, creativity, integrity and excellence — building a lifelong love of
                learning and good values, together with a warm community of parents and teachers.
              </p>
              <div className="mg-values">
                <span className="mg-value">💛 Respect</span>
                <span className="mg-value">🎨 Creativity</span>
                <span className="mg-value">🤲 Integrity</span>
                <span className="mg-value">⭐ Excellence</span>
              </div>
            </div>
          </div>
        </section>

        {/* ------------------------------------------------------ moments */}
        <section className="mg-section" id="moments">
          <div className="mg-container">
            <div className="mg-section-head mg-reveal">
              <span className="mg-eyebrow">Life at school</span>
              <h2>Celebrations, colours &amp; smiles</h2>
              <p>From festivals to special days, every celebration is a chance to learn something new together.</p>
            </div>
            <div className="mg-moments">
              {MOMENTS.map((m) => (
                <figure className="mg-moment mg-reveal" key={m.caption}>
                  <img src={m.src} alt={m.caption} loading="lazy" />
                  <figcaption>{m.caption}</figcaption>
                </figure>
              ))}
            </div>
            <div className="mg-moments__more">
              <button type="button" className="mg-btn mg-btn--ghost" onClick={() => { navigate("/gallery"); window.scrollTo({ top: 0 }); }}>
                View the full gallery <FaArrowRight />
              </button>
            </div>
          </div>
        </section>

        {/* ---------------------------------------------------- admission */}
        <section className="mg-section mg-section--tint" id="admission">
          <div className="mg-container">
            <div className="mg-cta mg-reveal">
              <div>
                <h2>Admissions open for {ADMISSION_SESSION}</h2>
                <p>Seats are limited in each class. Getting started is simple:</p>
                <ol className="mg-cta__steps">
                  <li><b>1</b> Send an enquiry or call us</li>
                  <li><b>2</b> Visit the school with your child</li>
                  <li><b>3</b> Complete the admission form</li>
                </ol>
              </div>
              <div className="mg-cta__actions">
                <button type="button" className="mg-btn mg-btn--light" onClick={openEnquiry}>
                  Send an enquiry <FaArrowRight />
                </button>
                <a className="mg-btn mg-btn--whatsapp" href={WHATSAPP_LINK} target="_blank" rel="noopener noreferrer">
                  <FaWhatsapp /> Chat on WhatsApp
                </a>
                <a className="mg-btn mg-btn--ghost" href={`tel:${phone1}`}>
                  <FaPhoneAlt /> {CONTACT_DETAILS.phone1}
                </a>
              </div>
            </div>
          </div>
        </section>

        {/* ------------------------------------------------------ contact */}
        <section className="mg-section" id="contact">
          <div className="mg-container">
            <div className="mg-section-head mg-reveal">
              <span className="mg-eyebrow">Contact</span>
              <h2>Come and say hello</h2>
              <p>We would love to show you around. Call, message or drop by during school hours.</p>
            </div>
            <div className="mg-contact">
              <div className="mg-contact__card mg-reveal">
                <div className="mg-contact__item">
                  <span className="mg-feature__icon mg-tone-berry"><FaMapMarkerAlt /></span>
                  <div><small>Address</small><span>{CONTACT_DETAILS.address}</span></div>
                </div>
                <div className="mg-contact__item">
                  <span className="mg-feature__icon mg-tone-teal"><FaPhoneAlt /></span>
                  <div>
                    <small>Phone</small>
                    <a href={`tel:${phone1}`}>{CONTACT_DETAILS.phone1}</a>
                  </div>
                </div>
                <div className="mg-contact__item">
                  <span className="mg-feature__icon mg-tone-teal"><FaWhatsapp /></span>
                  <div>
                    <small>WhatsApp</small>
                    <a href={WHATSAPP_LINK} target="_blank" rel="noopener noreferrer">{CONTACT_DETAILS.phone2}</a>
                  </div>
                </div>
                <div className="mg-contact__item">
                  <span className="mg-feature__icon mg-tone-sun"><FaEnvelope /></span>
                  <div><small>Email</small><a href={`mailto:${CONTACT_DETAILS.email}`}>{CONTACT_DETAILS.email}</a></div>
                </div>
                <div className="mg-contact__item">
                  <span className="mg-feature__icon mg-tone-sky"><FaInstagram /></span>
                  <div>
                    <small>Instagram</small>
                    <a href={CONTACT_DETAILS.instagram} target="_blank" rel="noopener noreferrer">Follow our daily moments</a>
                  </div>
                </div>
              </div>
              <div className="mg-map mg-reveal">
                <iframe
                  title="Mother's Goose Play School on Google Maps"
                  loading="lazy"
                  referrerPolicy="no-referrer-when-downgrade"
                  allowFullScreen
                  src="https://www.google.com/maps/embed?pb=!1m14!1m8!1m3!1d1813.0547569239166!2d83.0610103!3d24.6543585!3m2!1i1024!2i768!4f13.1!3m3!1m2!1s0x398ef900137a2047%3A0xf346ae70844d5064!2sChurk%20sahijan%20khurd!5e0!3m2!1sen!2sin!4v1724190389979!5m2!1sen!2sin"
                />
              </div>
            </div>
          </div>
        </section>
      </main>

      <SiteFooter />
      <AutoOpenModal />
    </div>
  );
}
