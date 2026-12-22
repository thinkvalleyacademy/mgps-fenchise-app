package com.mgps.headoffice.comms;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.user.entity.UserRole;

import java.util.List;
import java.util.Locale;

/** What a head-office circular and a branch help request may say, and how a request moves between states (#41). */
public final class HoCommsRules {
    private HoCommsRules() {}

    public static final List<String> CATEGORIES = List.of("CIRCULAR", "ANNOUNCEMENT", "POLICY", "URGENT");
    /** Who at each branch a circular is for. Branch admins and principals always get it. */
    public static final List<String> AUDIENCES = List.of("BRANCH_ADMINS", "TEACHERS", "PARENTS", "EVERYONE");
    public static final List<String> TICKET_CATEGORIES = List.of("TECHNICAL", "BILLING", "ACADEMIC", "ADMISSIONS", "SUPPLIES", "OTHER");
    public static final String OPEN = "OPEN", ANSWERED = "ANSWERED", CLOSED = "CLOSED";

    public static final int TITLE_MIN = 3, TITLE_MAX = 200, BODY_MIN = 10, BODY_MAX = 5000;

    public static String title(String s, String what) {
        String t = s == null ? "" : s.trim().replaceAll("\\s+", " ");
        if (t.length() < TITLE_MIN) throw new BusinessLogicException("Give the " + what + " a title of at least " + TITLE_MIN + " characters.");
        if (t.length() > TITLE_MAX) throw new BusinessLogicException("Keep the " + what + " title under " + TITLE_MAX + " characters.");
        return t;
    }

    public static String body(String s, String what) {
        String t = s == null ? "" : s.trim();
        if (t.length() < BODY_MIN) throw new BusinessLogicException("Write at least " + BODY_MIN + " characters in the " + what + ".");
        if (t.length() > BODY_MAX) throw new BusinessLogicException("Keep the " + what + " under " + BODY_MAX + " characters.");
        return t;
    }

    public static String oneOf(String value, List<String> allowed, String fallback, String what) {
        if (value == null || value.isBlank()) {
            if (fallback != null) return fallback;
            throw new BusinessLogicException("Choose a " + what + ".");
        }
        String v = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(v)) throw new BusinessLogicException("Unknown " + what + ": " + value);
        return v;
    }

    /** The branch notice-board audience a circular becomes; admins see every notice on their board anyway. */
    public static UserRole boardAudience(String audience) {
        return switch (audience) {
            case "TEACHERS" -> UserRole.TEACHER;
            case "PARENTS" -> UserRole.PARENT;
            case "EVERYONE" -> null;
            default -> UserRole.SCHOOL_ADMIN;
        };
    }

    /** Whether a branch user with this main role, and these extra roles, is someone the circular is for. */
    public static boolean addressed(String audience, UserRole role, String additionalRoles) {
        String extra = additionalRoles == null ? "" : additionalRoles;
        boolean admin = role == UserRole.SCHOOL_ADMIN || role == UserRole.PRINCIPAL || extra.contains("PRINCIPAL");
        if (admin) return true;
        return switch (audience) {
            case "EVERYONE" -> true;
            case "TEACHERS" -> role == UserRole.TEACHER || extra.contains("TEACHER");
            case "PARENTS" -> role == UserRole.PARENT;
            default -> false;
        };
    }

    /** A new message reopens a closed request; head office answering leaves it with the branch. */
    public static String afterMessage(String status, boolean fromHeadOffice) {
        return fromHeadOffice ? ANSWERED : OPEN;
    }

    public static boolean canReply(String status, boolean fromHeadOffice) {
        // Head office doesn't reopen a request the branch closed; the branch can, by writing again.
        return !(CLOSED.equals(status) && fromHeadOffice);
    }
}
