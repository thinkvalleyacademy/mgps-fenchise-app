package com.mgps.ai;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Swaps known names in a question for placeholders before it leaves for the model (free-tier
 * requests may be used by Google, so no names go there). Children become "[Child n]", adults
 * "[Person n]". The agent puts the names back in the answer.
 */
public final class NameShield {

    public record Name(String text, boolean child) {
    }

    /** The question with names swapped, and the pairs used (name → placeholder), for the agent. */
    public record Result(String text, Map<String, String> pairs) {
    }

    private static final int SHORTEST = 3;

    private NameShield() {
    }

    public static Result shield(String question, Collection<Name> names) {
        if (question == null || question.isBlank() || names == null || names.isEmpty()) return new Result(question, Map.of());
        // Longest first, so "Aarav Sharma" is swapped before a lone "Aarav".
        Map<String, Name> unique = new LinkedHashMap<>();
        for (Name n : names) {
            if (n == null || n.text() == null) continue;
            String t = n.text().trim().replaceAll("\\s+", " ");
            if (t.length() >= SHORTEST) unique.merge(t.toLowerCase(Locale.ROOT), new Name(t, n.child()), (a, b) -> a.child() ? a : b);
        }
        List<Name> ordered = new ArrayList<>(unique.values());
        ordered.sort(Comparator.comparingInt((Name n) -> n.text().length()).reversed());

        Map<String, String> pairs = new LinkedHashMap<>();
        String text = question;
        int next = 1;
        for (Name n : ordered) {
            Matcher m = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(n.text()) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
            if (!m.find()) continue;
            String placeholder = "[" + (n.child() ? "Child " : "Person ") + next++ + "]";
            pairs.put(n.text(), placeholder);
            text = m.replaceAll(Matcher.quoteReplacement(placeholder));
        }
        return new Result(text, pairs);
    }

    /** "Aarav Sharma" and "Aarav" for a child; the full name for an adult. */
    public static List<Name> forChild(String first, String last) {
        List<Name> out = new ArrayList<>();
        String full = ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
        if (!full.isEmpty()) out.add(new Name(full, true));
        if (first != null && !first.isBlank()) out.add(new Name(first.trim(), true));
        return out;
    }
}
