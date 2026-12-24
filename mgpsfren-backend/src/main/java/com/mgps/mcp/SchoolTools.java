package com.mgps.mcp;

import com.mgps.calendar.SchoolCalendarService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.report.PeopleReportService;
import com.mgps.report.ReportDtos;
import com.mgps.report.ReportService;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.UserRole;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.security.ExternalApp;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * The school's read-only tools for AI assistants, served over MCP by {@link McpServerConfig}.
 *
 * Each tool is a thin wrapper over a service the app's own screens already use, and needs
 * the same roles as that screen, so an assistant can only read what the signed-in person
 * could read in the app. The services keep doing their own checks (branch access, totals
 * only for head office), and every tool leaves out phone numbers, parent names and
 * admission numbers: an assistant never needs them to answer a question.
 */
@Component
public class SchoolTools {

    /** One tool: what the model is told about it, who may use it, and what it does. */
    public record Tool(String name, String title, String description, Map<String, Object> inputSchema,
                       Set<UserRole> roles, BiFunction<AuthenticatedUser, Map<String, Object>, Object> handler) {
        public boolean allowedFor(AuthenticatedUser user) {
            return user != null && (roles.isEmpty() || user.getRoles().stream().anyMatch(roles::contains));
        }
    }

    static final Set<UserRole> HEAD_OFFICE = EnumSet.of(UserRole.SUPER_ADMIN, UserRole.HO_READONLY, UserRole.HO_FINANCE, UserRole.HO_REGIONAL);
    // Same roles as GET /reports/attendance and /reports/people.
    static final Set<UserRole> REPORT_READERS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.SUPER_ADMIN,
        UserRole.HO_READONLY, UserRole.HO_REGIONAL);
    // GET /reports/fees: FEE_MANAGE (branch admin, accountant) or head office.
    static final Set<UserRole> FEE_READERS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.ACCOUNTANT, UserRole.SUPER_ADMIN,
        UserRole.HO_READONLY, UserRole.HO_FINANCE, UserRole.HO_REGIONAL);
    private static final int MAX_RANGE_DAYS = 400;

    private final ReportService reports;
    private final PeopleReportService people;
    private final SchoolCalendarService calendar;
    private final SchoolRepository schools;
    private final HeadOfficeAccess headOffice;
    private final TenantExecutionService tenants;
    private final List<Tool> tools;

    public SchoolTools(ReportService reports, PeopleReportService people, SchoolCalendarService calendar,
                       SchoolRepository schools, HeadOfficeAccess headOffice, TenantExecutionService tenants) {
        this.reports = reports;
        this.people = people;
        this.calendar = calendar;
        this.schools = schools;
        this.headOffice = headOffice;
        this.tenants = tenants;
        this.tools = List.of(whoami(), listBranches(), closedDays(), attendanceSummary(), feeSummary(), admissionsSummary(), franchiseOverview());
    }

    public List<Tool> all() {
        return tools;
    }

    // ------------------------------------------------------------------ tools

    private Tool whoami() {
        return new Tool("whoami", "Who am I",
            "The signed-in person's name, roles and branch. Call it first if you need to know whose questions you are answering.",
            schema(Map.of()), Set.of(),
            (user, args) -> {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("roles", user.getRoles().stream().map(UserRole::name).sorted().toList());
                out.put("headOffice", user.getSchoolId() == null);
                if (user.getSchoolId() != null) {
                    out.put("branchId", user.getSchoolId().toString());
                    schoolName(user.getSchoolId()).ifPresent(n -> out.put("branch", n));
                }
                out.put("today", LocalDate.now().toString());
                return out;
            });
    }

    private Tool listBranches() {
        return new Tool("list_branches", "Branches",
            "The branches this head-office user can see, with their ids. Use an id as schoolId in the other tools.",
            schema(Map.of()), HEAD_OFFICE,
            (user, args) -> {
                var visible = headOffice.visibleSchools();
                List<Map<String, Object>> rows = tenants.inMaster(() -> schools.findAll()).stream()
                    .filter(s -> visible.isEmpty() || visible.get().contains(s.getId()))
                    .sorted(Comparator.comparing(School::getName))
                    .map(s -> row("schoolId", s.getId().toString(), "name", s.getName(), "city", s.getCity(),
                        "status", s.getStatus() == null ? null : s.getStatus().name()))
                    .toList();
                return Map.of("branches", rows);
            });
    }

    private Tool closedDays() {
        return new Tool("closed_days", "Closed days",
            "Every day the school is closed between two dates (holidays, vacations, weekly off days), with the reason, "
                + "plus each holiday or break touching the range with its real first and last day. "
                + "Days not listed are open. Use it for 'is school open on ...' and 'when does school reopen' (look a few weeks ahead).",
            schema(Map.of("from", DATE_FROM, "to", DATE_TO, "schoolId", SCHOOL_ID), "from", "to"), Set.of(),
            (user, args) -> {
                UUID school = school(user, args);
                LocalDate from = date(args, "from", null), to = date(args, "to", null);
                range(from, to, 400);
                var view = calendar.calendar(school, from, to);
                List<Map<String, Object>> closed = view.days().stream().filter(d -> !d.open())
                    .map(d -> row("date", d.date().toString(), "reason", d.reason())).toList();
                // Whole holidays and breaks that touch the range, with their real first and last days: a notice
                // drafted from "closed days from today" otherwise says a break starts today.
                List<Map<String, Object>> spans = view.events().stream()
                    .filter(e -> e.kind() != null && !"TERM".equals(e.kind().name()))
                    .filter(e -> !e.endDate().isBefore(from) && !e.startDate().isAfter(to))
                    .map(e -> row("kind", e.kind().name(), "title", e.title(), "firstDay", e.startDate().toString(), "lastDay", e.endDate().toString()))
                    .toList();
                return row("from", from.toString(), "to", to.toString(),
                    "weeklyOff", view.weeklyOff().stream().map(Enum::name).toList(), "closed", closed, "holidaysAndBreaks", spans);
            });
    }

    /** Why a list of children is left out: head office gets totals, and outside AI apps never get names (step 8). */
    private static String namesNote() {
        return ExternalApp.isCurrent()
            ? "Children's names are not shared with outside AI apps. Open the app to see who they are."
            : "Children's names are shown to the branch's own staff only.";
    }

    private Tool attendanceSummary() {
        return new Tool("attendance_summary", "Attendance summary",
            "Attendance for each class and the school average over a date range (default: this month so far), "
                + "children below 75%, and children absent 3+ marked days in a row. "
                + "Names of children are included only for the branch's own staff; head office gets totals.",
            schema(Map.of("from", DATE_FROM_OPT, "to", DATE_TO_OPT, "className", CLASS_NAME, "schoolId", SCHOOL_ID)), REPORT_READERS,
            (user, args) -> {
                UUID school = school(user, args);
                LocalDate to = date(args, "to", LocalDate.now());
                LocalDate from = date(args, "from", to.withDayOfMonth(1));
                range(from, to, MAX_RANGE_DAYS);
                ReportDtos.AttendanceReport r = reports.attendanceReport(school, from, to, 75);
                String only = text(args, "className");
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("from", r.from().toString());
                out.put("to", r.to().toString());
                out.put("schoolAveragePercent", r.overallPercent());
                out.put("classes", r.classes().stream().filter(c -> matches(only, c.className()))
                    .map(c -> row("class", c.className(), "children", c.students(), "daysMarked", c.daysMarked(),
                        "present", c.present(), "absent", c.absent(), "leave", c.leave(),
                        "attendancePercent", c.daysMarked() > 0 ? c.attendancePercent() : null)).toList());
                out.put("belowThresholdCount", r.lowAttendanceCount());
                out.put("absentStreakCount", r.absentStreakCount());
                if (!r.individualsHidden() && !ExternalApp.isCurrent()) {
                    out.put("belowThreshold", r.lowAttendance().stream().filter(s -> matches(only, s.className()))
                        .map(s -> row("child", s.studentName(), "class", s.className(), "attendancePercent", s.attendancePercent(),
                            "absentDays", s.absent())).toList());
                    out.put("absentStreaks", r.absentStreaks().stream().filter(s -> matches(only, s.className()))
                        .map(s -> row("child", s.studentName(), "class", s.className(), "absentInARow", s.currentAbsentStreak())).toList());
                } else {
                    out.put("note", namesNote());
                }
                return out;
            });
    }

    private Tool feeSummary() {
        return new Tool("fee_summary", "Fee summary",
            "Fees for the current session: expected, collected and still due, per class, and the children with the most still due "
                + "(branch staff only; head office gets totals). Amounts are in rupees.",
            schema(Map.of("className", CLASS_NAME, "schoolId", SCHOOL_ID)), FEE_READERS,
            (user, args) -> {
                UUID school = school(user, args);
                ReportDtos.FeeReport r = reports.feeReport(school, null);
                String only = text(args, "className");
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("session", r.academicYearName());
                out.put("expected", r.expected());
                out.put("collected", r.collected());
                out.put("stillDue", r.outstanding());
                out.put("discounts", r.discounted());
                out.put("lateFees", r.fines());
                out.put("childrenWithDues", r.studentsWithDues());
                out.put("classes", r.classes().stream().filter(c -> matches(only, c.className()))
                    .map(c -> row("class", c.className(), "children", c.students(), "expected", c.expected(),
                        "collected", c.collected(), "stillDue", c.outstanding())).toList());
                if (!r.individualsHidden() && !ExternalApp.isCurrent()) {
                    out.put("mostStillDue", r.dues().stream()
                        .filter(d -> d.outstanding() != null && d.outstanding().signum() > 0 && matches(only, d.className()))
                        .sorted(Comparator.comparing(ReportDtos.FeeDueRow::outstanding, Comparator.nullsLast(Comparator.reverseOrder())))
                        .limit(10)
                        .map(d -> row("child", d.studentName(), "class", d.className(), "stillDue", d.outstanding(),
                            "dueSince", d.oldestDueDate() == null ? null : d.oldestDueDate().toString())).toList());
                } else {
                    out.put("note", namesNote());
                }
                return out;
            });
    }

    private Tool admissionsSummary() {
        return new Tool("admissions_summary", "Admissions and enquiries",
            "Children on roll by class (boys/girls), who joined and left, month by month admissions, and the enquiry pipeline "
                + "(stages, sources, conversion) over a date range (default: the last six months). Totals only, no names.",
            schema(Map.of("from", DATE_FROM_OPT, "to", DATE_TO_OPT, "schoolId", SCHOOL_ID)), REPORT_READERS,
            (user, args) -> {
                UUID school = school(user, args);
                LocalDate to = date(args, "to", LocalDate.now());
                LocalDate from = date(args, "from", to.minusMonths(6).plusDays(1));
                range(from, to, MAX_RANGE_DAYS);
                var p = people.report(school, from, to);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("from", p.from().toString());
                out.put("to", p.to().toString());
                out.put("childrenOnRoll", p.children());
                out.put("boys", p.boys());
                out.put("girls", p.girls());
                out.put("joined", p.joined());
                out.put("left", p.left());
                out.put("classes", p.classes().stream().map(c -> row("class", c.className(), "children", c.children(),
                    "boys", c.boys(), "girls", c.girls(), "joined", c.joined(), "left", c.left())).toList());
                out.put("months", p.months().stream().map(m -> row("month", m.month(), "admitted", m.admitted(),
                    "left", m.left(), "enquiries", m.enquiries())).toList());
                out.put("enquiries", p.enquiries());
                out.put("enquiriesAdmitted", p.enquiriesAdmitted());
                out.put("enquiriesLost", p.enquiriesLost());
                out.put("conversionPercent", p.conversionPercent());
                out.put("stages", p.stages().stream().map(s -> row("stage", s.label(), "count", s.count())).toList());
                out.put("sources", p.sources().stream().map(s -> row("source", s.source(), "enquiries", s.enquiries(),
                    "admitted", s.admitted())).toList());
                out.put("lostReasons", p.lostReasons());
                return out;
            });
    }

    private Tool franchiseOverview() {
        return new Tool("franchise_overview", "All branches",
            "One row per branch this head-office user can see: children on roll, fees collected and still due this session, "
                + "attendance over the range (default: last 30 days) and fees received in it. Totals only.",
            schema(Map.of("from", DATE_FROM_OPT, "to", DATE_TO_OPT)), HEAD_OFFICE,
            (user, args) -> {
                LocalDate to = date(args, "to", null), from = date(args, "from", null);
                if (from != null && to != null) range(from, to, MAX_RANGE_DAYS);
                ReportDtos.FranchiseReport r = reports.franchiseReport(from, to);
                var visible = headOffice.visibleSchools();
                List<Map<String, Object>> rows = r.rows().stream()
                    .filter(x -> visible.isEmpty() || visible.get().contains(x.schoolId()))
                    .map(x -> row("branch", x.schoolName(), "schoolId", x.schoolId().toString(), "city", x.city(),
                        "status", x.status(), "childrenOnRoll", x.activeStudents(), "feeCollected", x.feeCollected(),
                        "feeStillDue", x.feeOutstanding(), "attendancePercent", x.attendancePercent30d(),
                        "feesReceivedInRange", x.collectedInRange(), "error", x.error()))
                    .toList();
                return row("from", r.from() == null ? null : r.from().toString(), "to", r.to() == null ? null : r.to().toString(),
                    "branches", rows,
                    "childrenOnRoll", rows.stream().mapToInt(x -> (Integer) x.get("childrenOnRoll")).sum(),
                    "feeCollected", sum(rows, "feeCollected"), "feeStillDue", sum(rows, "feeStillDue"));
            });
    }

    // ------------------------------------------------------------------ helpers

    private static final Map<String, Object> DATE_FROM = Map.of("type", "string", "format", "date", "description", "First day, YYYY-MM-DD");
    private static final Map<String, Object> DATE_TO = Map.of("type", "string", "format", "date", "description", "Last day, YYYY-MM-DD");
    private static final Map<String, Object> DATE_FROM_OPT = Map.of("type", "string", "format", "date", "description", "First day, YYYY-MM-DD (optional)");
    private static final Map<String, Object> DATE_TO_OPT = Map.of("type", "string", "format", "date", "description", "Last day, YYYY-MM-DD (optional)");
    private static final Map<String, Object> CLASS_NAME = Map.of("type", "string", "description", "Only this class, e.g. UKG (optional)");
    private static final Map<String, Object> SCHOOL_ID = Map.of("type", "string",
        "description", "Branch id. Branch staff can leave it out (their own branch). Head office: take it from list_branches.");

    static Map<String, Object> schema(Map<String, Object> properties, String... required) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "object");
        s.put("properties", properties);
        if (required.length > 0) s.put("required", List.of(required));
        s.put("additionalProperties", false);
        return s;
    }

    /**
     * Head office asked about one branch without saying which. The MCP server turns this into a
     * branch picker for clients that support elicitation; others read the message and call list_branches.
     */
    public static class BranchNeeded extends BusinessLogicException {
        public BranchNeeded() {
            super("Say which branch: call list_branches and pass its schoolId.");
        }
    }

    /** The branches this head-office user can see, as (schoolId, name) pairs, for a picker. */
    List<Map<String, Object>> branchChoices(AuthenticatedUser user) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) ((Map<String, Object>) listBranches().handler().apply(user, Map.of())).get("branches");
        return rows;
    }

    /** The branch a call is about: the caller's own, or (head office) the one asked for and visible to them. */
    UUID school(AuthenticatedUser user, Map<String, Object> args) {
        String asked = text(args, "schoolId");
        if (user.getSchoolId() != null) {
            if (asked != null && !asked.equalsIgnoreCase(user.getSchoolId().toString())) {
                throw new AccessDeniedException("You can only ask about your own branch.");
            }
            return user.getSchoolId();
        }
        if (asked == null) {
            throw new BranchNeeded();
        }
        UUID id;
        try {
            id = UUID.fromString(asked);
        } catch (IllegalArgumentException e) {
            throw new BusinessLogicException("schoolId is not a branch id. Call list_branches to get one.");
        }
        if (!headOffice.canSee(id)) {
            throw new AccessDeniedException("That branch is not one of yours.");
        }
        return id;
    }

    private java.util.Optional<String> schoolName(UUID id) {
        return tenants.inMaster(() -> schools.findById(id)).map(School::getName);
    }

    static String text(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v == null || v.toString().isBlank() ? null : v.toString().trim();
    }

    static LocalDate date(Map<String, Object> args, String key, LocalDate fallback) {
        String v = text(args, key);
        if (v == null) return fallback;
        try {
            return LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            throw new BusinessLogicException("Give '" + key + "' as YYYY-MM-DD, like 2026-12-01");
        }
    }

    static void range(LocalDate from, LocalDate to, int maxDays) {
        if (from == null || to == null) throw new BusinessLogicException("Give both 'from' and 'to' as YYYY-MM-DD");
        if (to.isBefore(from)) throw new BusinessLogicException("'from' must be on or before 'to'");
        if (java.time.temporal.ChronoUnit.DAYS.between(from, to) > maxDays) {
            throw new BusinessLogicException("Pick a range of at most " + maxDays + " days");
        }
    }

    static boolean matches(String only, String className) {
        return only == null || (className != null && className.equalsIgnoreCase(only));
    }

    /** An ordered map that keeps nulls out, from key/value pairs. */
    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static BigDecimal sum(List<Map<String, Object>> rows, String key) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> r : rows) {
            if (r.get(key) instanceof BigDecimal b) total = total.add(b);
        }
        return total;
    }
}
