package com.mgps.student.service;

import com.mgps.academic.entity.AcademicClass;

import java.time.LocalDate;
import java.time.Period;
import java.util.Locale;

/**
 * The order of classes in the school (Playgroup, Nursery, LKG, UKG, Class 1 to 12) and the
 * age each class takes. One definition, used by admission, import and promotion.
 */
public final class ClassLadder {

    private ClassLadder() { }

    public static final int UNKNOWN = 100;

    public static int rank(AcademicClass c) {
        return rank(c.getName(), c.getGradeLevel());
    }

    public static int rank(String name, String gradeLevel) {
        String s = ((name == null ? "" : name) + " " + (gradeLevel == null ? "" : gradeLevel)).toLowerCase(Locale.ROOT);
        if (s.contains("pre-nursery") || s.contains("pre nursery") || s.contains("playgroup") || s.contains("play group")) return 0;
        if (s.contains("nursery")) return 1;
        if (s.contains("lkg") || s.contains("kg-1") || s.contains("kg 1") || s.contains("junior kg")) return 2;
        if (s.contains("ukg") || s.contains("kg-2") || s.contains("kg 2") || s.contains("senior kg")) return 3;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:class|grade|std)\\s*(\\d{1,2})").matcher(s);
        if (m.find()) return 3 + Integer.parseInt(m.group(1));
        return UNKNOWN;
    }

    /**
     * Ages (in months, on the session's first day) a class takes: Playgroup 1½–3½ years,
     * Nursery 2½–4½, LKG 3½–5½, UKG 4½–6½, Class 1 5½–7½ and so on. Null when the class
     * is not on the ladder, so no check applies.
     */
    public static int[] ageRangeMonths(AcademicClass c) {
        int r = rank(c);
        if (r >= UNKNOWN) return null;
        int min = 18 + r * 12;
        return new int[] { min, min + 24 };
    }

    public static int ageInMonths(LocalDate dob, LocalDate on) {
        Period p = Period.between(dob, on);
        return p.getYears() * 12 + p.getMonths();
    }

    public static String years(int months) {
        int y = months / 12, m = months % 12;
        return y + "y" + (m > 0 ? " " + m + "m" : "");
    }

    private static String half(int months) {
        int y = months / 12;
        return months % 12 == 0 ? String.valueOf(y) : y + "½";
    }

    /** Null when the age suits the class (or cannot be checked); otherwise why not. */
    public static String eligibilityProblem(AcademicClass c, LocalDate dob, LocalDate sessionStart) {
        if (dob == null || c == null || sessionStart == null) return null;
        int[] range = ageRangeMonths(c);
        if (range == null) return null;
        int age = ageInMonths(dob, sessionStart);
        if (age >= range[0] && age < range[1]) return null;
        return "Age " + years(age) + " on " + sessionStart.getDayOfMonth() + " " + sessionStart.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
            + " " + sessionStart.getYear() + " does not suit " + c.getName() + " (" + half(range[0]) + " to " + half(range[1]) + " years)";
    }
}
