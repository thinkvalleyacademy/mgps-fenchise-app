package com.mgps.headoffice.branch;

import com.mgps.common.exception.BusinessLogicException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** Rules for head office's read-only support view of a branch (#40). */
public final class SupportRules {
    public static final List<Integer> DURATIONS = List.of(15, 30, 60);
    public static final int MIN_REASON = 15;
    public static final int MAX_REASON = 500;
    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private SupportRules() {}

    /** The reason, trimmed; refuses a missing or token one and a length outside the offered list. */
    public static String check(String reason, Integer minutes) {
        String r = reason == null ? "" : reason.trim().replaceAll("\\s+", " ");
        if (r.length() < MIN_REASON) throw new BusinessLogicException("Say why you need to see this branch (at least " + MIN_REASON + " characters). It is kept in the audit log and shown to the branch.");
        if (r.length() > MAX_REASON) throw new BusinessLogicException("Keep the reason under " + MAX_REASON + " characters");
        if (minutes == null || !DURATIONS.contains(minutes)) throw new BusinessLogicException("Choose 15, 30 or 60 minutes");
        return r;
    }

    /** Support access only reads; anything that would change the branch is refused. */
    public static boolean isRead(String method) {
        return method != null && READ_METHODS.contains(method.toUpperCase());
    }

    public static boolean active(LocalDateTime endedAt, LocalDateTime expiresAt, LocalDateTime now) {
        return endedAt == null && expiresAt != null && now.isBefore(expiresAt);
    }
}
