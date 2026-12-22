package com.mgps.student.leave;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.attendance.AttendanceRules;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Limits on what a parent can ask for, free of Spring so they can be tested directly. */
public final class LeaveRules {
    private LeaveRules() {
    }

    public static final int MAX_DAYS = 30;
    public static final int MAX_AHEAD = 90;
    /** How far back a parent can give the reason for an absence. */
    public static final int EXPLAIN_DAYS_BACK = 14;

    public static void checkDates(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null || to == null) throw new BusinessLogicException("Choose the first and last day of leave");
        if (to.isBefore(from)) throw new BusinessLogicException("The last day can't be before the first day");
        if (from.isBefore(today)) throw new BusinessLogicException("Leave is asked for today or later. For a day already missed, give the reason for the absence instead.");
        if (from.isAfter(today.plusDays(MAX_AHEAD))) throw new BusinessLogicException("Leave can be asked for up to " + MAX_AHEAD + " days ahead");
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw new BusinessLogicException("Ask for at most " + MAX_DAYS + " days at a time");
    }

    public static void checkExplainDate(LocalDate day, LocalDate today) {
        if (day == null) throw new BusinessLogicException("Choose the day");
        if (day.isAfter(today)) throw new BusinessLogicException("For a day that hasn't happened yet, apply for leave instead");
        if (day.isBefore(today.minusDays(EXPLAIN_DAYS_BACK))) throw new BusinessLogicException("For absences older than " + EXPLAIN_DAYS_BACK + " days, please talk to the class teacher");
    }

    /** A parent gives a real reason; "not informed" is only for the school to use. */
    public static String reason(String reason) {
        String r = reason == null ? "" : reason.trim().toUpperCase(Locale.ROOT);
        if (!AttendanceRules.REASONS.contains(r) || "NOT_INFORMED".equals(r)) throw new BusinessLogicException("Choose a reason");
        return r;
    }

    public static String note(String note, boolean required) {
        String n = note == null ? null : note.trim();
        if (n != null && n.isEmpty()) n = null;
        if (required && n == null) throw new BusinessLogicException("Add a short note");
        if (n != null && n.length() > 500) throw new BusinessLogicException("Keep the note under 500 characters");
        return n;
    }
}
