package com.mgps.mcp;

import com.mgps.user.entity.UserRole;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;
import java.util.function.Function;

/**
 * MCP prompts (step 5): ready-made questions, each for the roles whose screens it covers. An MCP
 * client (Inspector, Claude Desktop, Gemini CLI) lists them with prompts/list and fills one in with
 * prompts/get; the app's Ask box shows the same ones as suggestions.
 */
@Component
public class SchoolPrompts {

    public record Arg(String name, String description, boolean required) {
    }

    public record Prompt(String name, String title, String description, List<Arg> args, Set<UserRole> roles,
                         Function<Map<String, String>, String> text) {

        public boolean allowedFor(AuthenticatedUser user) {
            return user != null && (roles.isEmpty() || user.getRoles().stream().anyMatch(roles::contains));
        }

        /** The prompt filled in; blank or missing arguments fall back to sensible defaults. */
        public String render(Map<String, String> values) {
            Map<String, String> v = new HashMap<>();
            if (values != null) values.forEach((k, val) -> { if (val != null && !val.isBlank()) v.put(k, val.trim()); });
            return text.apply(v);
        }
    }

    /** Staff who post notices: they get the drafting prompts. */
    static final Set<UserRole> NOTICE_WRITERS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.TEACHER);

    private final List<Prompt> prompts = List.of(
        new Prompt("attendance_review", "Attendance review",
            "Last month's attendance: the overall rate, the lowest classes and children absent several days in a row.",
            List.of(new Arg("month", "The month, e.g. November 2026. Default: last month.", false)),
            SchoolTools.REPORT_READERS,
            v -> "Review attendance for " + v.getOrDefault("month", lastMonth()) + ". Give the overall attendance rate, "
                + "the three classes with the lowest attendance, and any children absent several days in a row. "
                + "End with one practical suggestion for the school."),
        new Prompt("fee_followup", "Fee follow-up",
            "How much is still due this session and where, with a polite reminder notice for parents as a draft.",
            List.of(), SchoolTools.FEE_READERS,
            v -> "How much fee is still due this session, and which classes have the most due? Then draft a polite "
                + "notice to parents reminding them about pending fees, in English and Hindi, without naming any child."),
        new Prompt("holiday_notice", "Holiday notice",
            "A notice to parents about the next holiday or break, in English and Hindi, as a draft.",
            List.of(new Arg("occasion", "The holiday or break, e.g. winter break. Default: the next one.", false)),
            NOTICE_WRITERS,
            v -> "When is the school closed for " + v.getOrDefault("occasion", "the next holiday or break")
                + " and when does it reopen? Draft a short notice to parents about it, in English and Hindi."),
        new Prompt("branch_comparison", "Branch comparison",
            "Head office: the branches side by side this month, and the one that needs attention most.",
            List.of(), SchoolTools.HEAD_OFFICE,
            v -> "Compare the branches this month: children on roll, attendance, fees collected and still due. "
                + "Which branch needs attention most, and why?"),
        new Prompt("how_do_i", "How do I…",
            "How to do something in the app, from the how-to notes.",
            List.of(new Arg("task", "What you want to do, e.g. record a UPI payment.", true)),
            Set.of(),
            v -> "How do I " + v.getOrDefault("task", "use the app") + " in the app?")
    );

    public List<Prompt> all() {
        return prompts;
    }

    public List<Prompt> allowedFor(AuthenticatedUser user) {
        return prompts.stream().filter(p -> p.allowedFor(user)).toList();
    }

    public Optional<Prompt> find(String name) {
        return prompts.stream().filter(p -> p.name().equals(name)).findFirst();
    }

    private static String lastMonth() {
        LocalDate d = LocalDate.now().minusMonths(1);
        return d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear();
    }
}
