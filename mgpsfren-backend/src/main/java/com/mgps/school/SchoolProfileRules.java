package com.mgps.school;

import com.mgps.common.exception.BusinessLogicException;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Checks for a branch's onboarding details and what each status means (#43). Free of Spring for tests. */
public final class SchoolProfileRules {
    private SchoolProfileRules() {
    }

    public static final String DEFAULT_TIMEZONE = "Asia/Kolkata";
    public static final String DEFAULT_LANGUAGE = "en";
    public static final Set<String> LANGUAGES = Set.of("en", "hi");

    /** What each status does, in the words shown to head office. */
    public static final Map<String, String> STATUS_MEANING = Map.of(
        "ACTIVE", "Open. Staff and parents sign in; alerts, reminders and fee notices run.",
        "SUSPENDED", "On hold, for example franchise fees unpaid. Nobody at the branch can sign in and alerts stop; all data is kept. Reactivate at any time.",
        "INACTIVE", "Closed or left the franchise. Same as suspended, and it is no longer offered to families on the website. Data is kept; it can be reopened.");

    /** "mgps son" → "MGPS-SON". Letters, digits and dashes, 3–16 long. */
    public static String code(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String c = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s_]+", "-").replaceAll("-{2,}", "-");
        if (!c.matches("[A-Z0-9](?:[A-Z0-9-]{1,14})[A-Z0-9]")) {
            throw new BusinessLogicException("The school code should be 3–16 letters or digits, e.g. MGPS-SON");
        }
        return c;
    }

    /** MGPS- plus the first three letters of the city, with a number added until it is free. */
    public static String suggestCode(String city, String name, Predicate<String> taken) {
        String base = letters(city);
        if (base.length() < 3) base = letters(name);
        if (base.length() < 3) base = "SCH";
        String stem = "MGPS-" + base.substring(0, 3);
        if (!taken.test(stem)) return stem;
        for (int i = 2; i < 1000; i++) {
            String c = stem + i;
            if (!taken.test(c)) return c;
        }
        return stem + System.currentTimeMillis() % 100000;
    }

    private static String letters(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    /** 15-character GSTIN: 2-digit state, PAN, entity number, Z, check character. */
    public static String gstin(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String g = raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\s", "");
        if (!g.matches("\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]")) throw new BusinessLogicException("The GSTIN doesn't look right (15 characters, e.g. 09ABCDE1234F1Z5)");
        int state = Integer.parseInt(g.substring(0, 2));
        if (state < 1 || state > 38) throw new BusinessLogicException("The GSTIN's state code should be between 01 and 38");
        return g;
    }

    public static Integer capacity(Integer c) {
        if (c == null) return null;
        if (c < 1 || c > 5000) throw new BusinessLogicException("Capacity should be between 1 and 5000 children");
        return c;
    }

    public static String timezone(String tz) {
        if (tz == null || tz.isBlank()) return DEFAULT_TIMEZONE;
        try {
            return ZoneId.of(tz.trim()).getId();
        } catch (DateTimeException ex) {
            throw new BusinessLogicException("Unknown time zone: " + tz);
        }
    }

    public static String language(String lang) {
        if (lang == null || lang.isBlank()) return DEFAULT_LANGUAGE;
        String l = lang.trim().toLowerCase(Locale.ROOT);
        if (!LANGUAGES.contains(l)) throw new BusinessLogicException("Language should be English or Hindi");
        return l;
    }

    /** A 10-digit Indian mobile, or null when blank. */
    public static String phone(String raw, String label) {
        if (raw == null || raw.isBlank()) return null;
        String d = raw.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        if (!d.matches("[6-9]\\d{9}")) throw new BusinessLogicException(label + " should be a 10-digit mobile number");
        return d;
    }

    public static String email(String raw, String label) {
        if (raw == null || raw.isBlank()) return null;
        String e = raw.trim().toLowerCase(Locale.ROOT);
        if (!e.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw new BusinessLogicException(label + " doesn't look like an email address");
        return e;
    }

    public static String text(String raw, int max) {
        if (raw == null || raw.isBlank()) return null;
        String t = raw.trim().replaceAll("\\s+", " ");
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** Suspending or closing a branch locks everyone there out, so the reason is required. */
    public static String statusReason(String status, String reason) {
        if ("ACTIVE".equals(status)) return null;
        String r = text(reason, 300);
        if (r == null || r.length() < 5) throw new BusinessLogicException("Say why the branch is being " + ("SUSPENDED".equals(status) ? "suspended" : "closed") + " (at least a few words)");
        return r;
    }

    /** The Indian school session that a date falls in: 1 April to 31 March. */
    public static LocalDate[] sessionFor(LocalDate day) {
        int y = day.getMonthValue() >= 4 ? day.getYear() : day.getYear() - 1;
        return new LocalDate[]{LocalDate.of(y, 4, 1), LocalDate.of(y + 1, 3, 31)};
    }

    /** "2026-27" for 1 Apr 2026 – 31 Mar 2027. */
    public static String sessionName(LocalDate start, LocalDate end) {
        if (start.getYear() == end.getYear()) return String.valueOf(start.getYear());
        return start.getYear() + "-" + String.format("%02d", end.getYear() % 100);
    }

    public static void checkSession(LocalDate start, LocalDate end) {
        if (start == null || end == null) throw new BusinessLogicException("Give the first session's start and end dates");
        if (!end.isAfter(start)) throw new BusinessLogicException("The session must end after it starts");
        if (start.plusMonths(18).isBefore(end)) throw new BusinessLogicException("A session can't be longer than 18 months");
    }
}
