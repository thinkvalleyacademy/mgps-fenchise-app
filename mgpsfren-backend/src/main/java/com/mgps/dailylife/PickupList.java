package com.mgps.dailylife;

import com.mgps.dailylife.DailyDtos.ApprovedPerson;
import com.mgps.privacy.PersonalData;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the people allowed to collect a child. The pickup list is free text, one person a
 * line, as parents write it: "Sita Devi (Grandmother) 98765 00000".
 */
final class PickupList {

    private static final Pattern LINE = Pattern.compile("^\\s*([^()\\d+]+?)\\s*(?:\\(([^)]*)\\))?\\s*([+\\d][\\d\\s-]{5,})?\\s*$");

    private PickupList() {
    }

    static ApprovedPerson parseLine(String line) {
        String t = line == null ? "" : line.trim();
        if (t.isEmpty()) return null;
        Matcher m = LINE.matcher(t);
        if (m.matches()) {
            String phone = m.group(3) == null ? null : m.group(3).replaceAll("[\\s-]", "");
            return new ApprovedPerson(m.group(1).trim(), blankToNull(m.group(2)), phone == null ? null : PersonalData.maskPhone(phone), "LIST");
        }
        // Anything else: keep the words before the first digit as the name.
        String name = t.replaceAll("[\\d+][\\d\\s-]*$", "").replaceAll("\\(.*?\\)", "").trim();
        return name.isEmpty() ? null : new ApprovedPerson(name, null, null, "LIST");
    }

    /** Parents first, then the second guardian, then the pickup list; one entry per name. */
    static List<ApprovedPerson> merge(List<ApprovedPerson> parents, ApprovedPerson guardian, String pickupText) {
        Map<String, ApprovedPerson> byName = new LinkedHashMap<>();
        for (ApprovedPerson p : parents) add(byName, p);
        add(byName, guardian);
        if (pickupText != null) pickupText.lines().map(PickupList::parseLine).forEach(p -> add(byName, p));
        return new ArrayList<>(byName.values());
    }

    private static void add(Map<String, ApprovedPerson> byName, ApprovedPerson p) {
        if (p == null || p.name() == null || p.name().isBlank()) return;
        // The same person listed twice (a parent login and the admission form): keep the first, fill its gaps.
        byName.merge(key(p.name()), p, (a, b) -> new ApprovedPerson(a.name(), a.relation() != null ? a.relation() : b.relation(),
            a.phone() != null ? a.phone() : b.phone(), a.source()));
    }

    /** Names match ignoring case, spacing and titles like Mr / Mrs / Smt / Shri. */
    static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\s]", " ")
            .replaceAll("\\b(mr|mrs|ms|smt|shri|sri|dr)\\b", " ").replaceAll("\\s+", " ").trim();
    }

    static boolean isApproved(List<ApprovedPerson> approved, String collectedBy) {
        String k = key(collectedBy == null ? "" : collectedBy);
        return !k.isEmpty() && approved.stream().anyMatch(p -> key(p.name()).equals(k));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
