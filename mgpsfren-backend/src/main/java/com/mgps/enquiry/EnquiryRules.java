package com.mgps.enquiry;

import com.mgps.common.exception.BusinessLogicException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** The admissions pipeline's fixed lists and timings, free of Spring so they can be tested directly (#56, #42). */
public final class EnquiryRules {
    private EnquiryRules() {
    }

    public static final List<String> STAGES = List.of("NEW", "CONTACTED", "VISIT_SCHEDULED", "VISITED", "ADMITTED", "CLOSED");
    public static final Map<String, String> STAGE_LABEL = Map.of("NEW", "New", "CONTACTED", "Contacted", "VISIT_SCHEDULED", "Visit booked",
        "VISITED", "Visited", "ADMITTED", "Admitted", "CLOSED", "Closed (lost)");
    public static final List<String> SOURCES = List.of("WEBSITE", "WALK_IN", "PHONE", "WHATSAPP", "REFERRAL", "SOCIAL", "EVENT", "OTHER");
    /** The classes a play school admits into, by the names used in the school app and on the website. */
    public static final List<String> CLASSES = List.of("Playgroup", "Nursery", "LKG", "UKG");
    public static final List<String> LOST_REASONS = List.of("Chose another school", "Fees too high", "Too far / transport", "Child too young",
        "Not reachable", "Only asking", "Other");

    /** A new enquiry should be answered within a day. */
    public static final Duration FIRST_RESPONSE = Duration.ofHours(24);
    /** Enquiries from the same number within this window are flagged as repeats. */
    public static final int REPEAT_DAYS = 180;

    public static boolean isOpen(String stage) {
        String s = stage(stage);
        return !"ADMITTED".equals(s) && !"CLOSED".equals(s);
    }

    public static String stage(String stage) {
        return stage == null || stage.isBlank() ? "NEW" : stage;
    }

    public static String checkStage(String stage) {
        String s = stage == null ? "" : stage.trim().toUpperCase(Locale.ROOT);
        if (!STAGES.contains(s)) throw new BusinessLogicException("Unknown stage: " + stage);
        return s;
    }

    public static String source(String source) {
        if (source == null || source.isBlank()) return "WEBSITE";
        String s = source.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (!SOURCES.contains(s)) throw new BusinessLogicException("Unknown source: " + source);
        return s;
    }

    /** The class name as the school uses it, or null when it isn't a class a play school admits into. */
    public static String className(String value) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim();
        return CLASSES.stream().filter(c -> c.equalsIgnoreCase(v)).findFirst().orElse(null);
    }

    /** Ten-digit Indian mobile, or null if it doesn't look like one. */
    public static String mobileDigits(String raw) {
        if (raw == null) return null;
        String d = raw.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return d.matches("[6-9]\\d{9}") ? d : null;
    }

    /** Still new and older than a day: the branch hasn't called back in time. */
    public static boolean firstResponseOverdue(String stage, LocalDateTime createdAt, LocalDateTime firstContactAt, LocalDateTime now) {
        if (createdAt == null) return false;
        if (firstContactAt != null) return Duration.between(createdAt, firstContactAt).compareTo(FIRST_RESPONSE) > 0;
        return "NEW".equals(stage(stage)) && Duration.between(createdAt, now).compareTo(FIRST_RESPONSE) > 0;
    }

    public static boolean followUpDue(String stage, LocalDate next, LocalDate today) {
        return isOpen(stage) && next != null && !next.isAfter(today);
    }

    public static long ageDays(LocalDateTime createdAt, LocalDate today) {
        return createdAt == null ? 0 : Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(createdAt.toLocalDate(), today));
    }

    /** Hours from the enquiry to the first conversation, or null if nobody has spoken to the family yet. */
    public static Double responseHours(LocalDateTime createdAt, LocalDateTime firstContactAt) {
        if (createdAt == null || firstContactAt == null) return null;
        return Math.max(0, Duration.between(createdAt, firstContactAt).toMinutes()) / 60.0;
    }

    public static Double median(List<Double> values) {
        List<Double> v = values.stream().filter(Objects::nonNull).sorted().toList();
        if (v.isEmpty()) return null;
        int n = v.size();
        return n % 2 == 1 ? v.get(n / 2) : (v.get(n / 2 - 1) + v.get(n / 2)) / 2;
    }

    /** Leaving New (or logging a call) counts as the first conversation. */
    public static boolean countsAsContact(String fromStage, String toStage) {
        return "NEW".equals(stage(fromStage)) && !"NEW".equals(toStage);
    }
}
