package com.mgps.student.attendance;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.entity.AttendanceStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The rules for marking attendance, kept free of Spring so they can be tested directly. */
public final class AttendanceRules {

    private AttendanceRules() {
    }

    /** Teachers can mark or change a day's register on that day and for this many days after it. */
    public static final int EDIT_DAYS_AFTER = 3;

    public static final List<String> REASONS = List.of("SICK", "FAMILY", "TRAVEL", "FESTIVAL", "OTHER", "NOT_INFORMED");
    public static final Map<String, String> REASON_LABEL = Map.of(
        "SICK", "Unwell", "FAMILY", "Family reason", "TRAVEL", "Travelling", "FESTIVAL", "Festival / function",
        "OTHER", "Other reason", "NOT_INFORMED", "Parents didn't inform");

    static final LocalTime EARLIEST_ARRIVAL = LocalTime.of(6, 0);
    static final LocalTime LATEST_ARRIVAL = LocalTime.of(18, 0);

    /** The last day a teacher can still change the register for {@code day}. */
    public static LocalDate editableUntil(LocalDate day) {
        return day.plusDays(EDIT_DAYS_AFTER);
    }

    public static boolean withinWindow(LocalDate day, LocalDate today) {
        return !day.isAfter(today) && !today.isAfter(editableUntil(day));
    }

    /** How much of a day the status counts as attended. */
    public static double attended(AttendanceStatus status) {
        if (status == null) return 0;
        return switch (status) {
            case PRESENT, LATE -> 1;
            case HALF_DAY -> 0.5;
            case ABSENT, LEAVE -> 0;
        };
    }

    public static boolean cameToSchool(AttendanceStatus status) {
        return status == AttendanceStatus.PRESENT || status == AttendanceStatus.LATE || status == AttendanceStatus.HALF_DAY;
    }

    public static boolean away(AttendanceStatus status) {
        return status == AttendanceStatus.ABSENT || status == AttendanceStatus.LEAVE;
    }

    /** Attended share of the marked days, as a percentage with one decimal. */
    public static double percent(Collection<AttendanceStatus> marks) {
        if (marks.isEmpty()) return 0;
        double sum = marks.stream().mapToDouble(AttendanceRules::attended).sum();
        return Math.round(sum * 1000.0 / marks.size()) / 10.0;
    }

    /** Cleaned-up mark: the reason only where it applies, the arrival time only for LATE. */
    public record Mark(AttendanceStatus status, String reason, LocalTime arrivedAt, String remarks) {
    }

    public static Mark normalise(AttendanceStatus status, String reason, LocalTime arrivedAt, String remarks) {
        if (status == null) throw new BusinessLogicException("Choose present, late, absent, leave or half day");
        String r = reason == null || reason.isBlank() ? null : reason.trim().toUpperCase(Locale.ROOT);
        if (r != null && !REASONS.contains(r)) throw new BusinessLogicException("Unknown absence reason: " + reason);
        boolean reasonApplies = away(status) || status == AttendanceStatus.HALF_DAY;
        if (!reasonApplies) r = null;
        LocalTime at = status == AttendanceStatus.LATE ? arrivedAt : null;
        if (at != null && (at.isBefore(EARLIEST_ARRIVAL) || at.isAfter(LATEST_ARRIVAL))) {
            throw new BusinessLogicException("The arrival time should be during the school day");
        }
        String note = remarks == null || remarks.isBlank() ? null : remarks.trim();
        if (note != null && note.length() > 300) throw new BusinessLogicException("Keep the note under 300 characters");
        return new Mark(status, r, at, note);
    }

    /** "Unwell", "Family reason"…; null for no reason. */
    public static String reasonLabel(String reason) {
        return reason == null ? null : REASON_LABEL.getOrDefault(reason, reason);
    }

    /** Digits a WhatsApp link needs: Indian mobiles get 91 in front. Null when there is no usable number. */
    public static String whatsappNumber(String phone) {
        if (phone == null) return null;
        String d = phone.replaceAll("\\D", "");
        if (d.startsWith("0") && d.length() == 11) d = d.substring(1);
        if (d.length() == 10) return "91" + d;
        if (d.length() == 12 && d.startsWith("91")) return d;
        return d.length() >= 11 && d.length() <= 15 ? d : null;
    }
}
