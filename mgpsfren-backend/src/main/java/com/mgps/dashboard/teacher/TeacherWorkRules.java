package com.mgps.dashboard.teacher;

import com.mgps.common.exception.BusinessLogicException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Plain rules behind the teacher's to-do list and leave requests (#73). */
public final class TeacherWorkRules {
    public static final int BACKDATE_DAYS = 7;
    public static final int MAX_DAYS = 30;
    public static final int AHEAD_DAYS = 180;

    private TeacherWorkRules() {}

    /** Marks are due once an exam has started (or its last day has passed), unless it was cancelled. */
    public static boolean marksDue(String status, LocalDate start, LocalDate end, LocalDate today) {
        if ("CANCELLED".equalsIgnoreCase(status)) return false;
        if ("ONGOING".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status) || "PUBLISHED".equalsIgnoreCase(status)) return true;
        LocalDate from = start != null ? start : end;
        return from != null && !from.isAfter(today);
    }

    /** Progress reports are written for term assessments, once their marks are due. */
    public static boolean reportsDue(String examType, String status, LocalDate start, LocalDate end, LocalDate today) {
        return "TERM".equalsIgnoreCase(examType) && marksDue(status, start, end, today);
    }

    /** Checks a teacher's own leave request; throws with a message the teacher can act on. */
    public static void checkLeave(String type, LocalDate start, LocalDate end, String reason, LocalDate today, boolean overlaps) {
        if (type == null || type.isBlank()) throw new BusinessLogicException("Choose the type of leave");
        if (start == null || end == null) throw new BusinessLogicException("Choose the first and last day of leave");
        if (end.isBefore(start)) throw new BusinessLogicException("The last day can't be before the first day");
        if (start.isBefore(today.minusDays(BACKDATE_DAYS))) throw new BusinessLogicException("Leave can be asked for up to " + BACKDATE_DAYS + " days back");
        if (start.isAfter(today.plusDays(AHEAD_DAYS))) throw new BusinessLogicException("Leave can be asked for up to six months ahead");
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) throw new BusinessLogicException("Ask for at most " + MAX_DAYS + " days at a time; talk to the office for longer leave");
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 3) throw new BusinessLogicException("Add a short reason");
        if (r.length() > 500) throw new BusinessLogicException("Keep the reason under 500 characters");
        if (overlaps) throw new BusinessLogicException("You already have leave asked for or approved on some of these days");
    }

    public static long days(LocalDate start, LocalDate end) {
        return ChronoUnit.DAYS.between(start, end) + 1;
    }
}
