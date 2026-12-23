package com.mgps.mail;

import com.mgps.report.PeopleReportService;
import com.mgps.report.ReportDtos.AttendanceReport;
import com.mgps.report.ReportDtos.FeeReport;
import com.mgps.report.ReportService;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * On the 1st of each month: a short email to each branch's admins and principal about last
 * month, and one to head office covering every branch. Totals only, never a child's name,
 * so nothing personal leaves the app by email.
 */
@Service
public class MonthlyReportMailer {

    private static final Logger log = LoggerFactory.getLogger(MonthlyReportMailer.class);
    private static final Set<UserRole> BRANCH_READERS = Set.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL);
    private static final Set<UserRole> HO_READERS = Set.of(UserRole.SUPER_ADMIN, UserRole.HO_READONLY, UserRole.HO_FINANCE);

    private final MailService mail;
    private final SchoolRepository schools;
    private final AppUserRepository users;
    private final ReportService reports;
    private final PeopleReportService people;
    private final TenantExecutionService tenants;

    public MonthlyReportMailer(MailService mail, SchoolRepository schools, AppUserRepository users, ReportService reports,
                               PeopleReportService people, TenantExecutionService tenants) {
        this.mail = mail;
        this.schools = schools;
        this.users = users;
        this.reports = reports;
        this.people = people;
        this.tenants = tenants;
    }

    /** One branch's month, in plain words. */
    public record BranchMonth(String school, int children, int joined, int left, Double attendancePercent,
                              BigDecimal collected, BigDecimal expected, BigDecimal stillDue, int childrenWithDues,
                              int enquiries, int enquiriesAdmitted) {}

    @Scheduled(cron = "${app.mail.monthly-report-cron:0 0 8 1 * *}", zone = "Asia/Kolkata")
    public void monthly() {
        if (!mail.enabled()) return;
        Map<String, Integer> r = send(YearMonth.now().minusMonths(1));
        log.info("Monthly report emails: {}", r);
    }

    /** Sends last month's emails now; returns how many went to branches and to head office. */
    public Map<String, Integer> send(YearMonth month) {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("branchEmails", 0);
        result.put("headOfficeEmails", 0);
        if (!mail.enabled()) return result;

        List<School> active = tenants.inMaster(() -> schools.findAllWithSubscriptionPlan()).stream()
            .filter(s -> s.getStatus() == SchoolStatus.ACTIVE).toList();
        List<BranchMonth> all = new ArrayList<>();
        for (School s : active) {
            BranchMonth m;
            try {
                m = summarise(s, month);
            } catch (RuntimeException ex) {
                log.warn("Monthly summary for {} failed: {}", s.getId(), ex.getMessage());
                continue;
            }
            all.add(m);
            List<AppUser> to = tenants.inMaster(() -> users.findBySchoolId(s.getId())).stream()
                .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getRoles().stream().anyMatch(BRANCH_READERS::contains)).toList();
            for (AppUser u : to) {
                if (mail.send(u.getEmail(), label(month) + " at " + s.getName(), branchBody(m, month), "Open reports", mail.url("/reports"))) {
                    result.merge("branchEmails", 1, Integer::sum);
                }
            }
        }
        if (!all.isEmpty()) {
            List<AppUser> ho = tenants.inMaster(() -> users.findAll()).stream()
                .filter(u -> u.getSchoolId() == null && u.getStatus() == UserStatus.ACTIVE
                    && u.getRoles().stream().anyMatch(HO_READERS::contains)).toList();
            List<String> body = headOfficeBody(all, month);
            for (AppUser u : ho) {
                if (mail.send(u.getEmail(), label(month) + " across " + all.size() + " branch" + (all.size() == 1 ? "" : "es"), body,
                    "Open reports", mail.url("/reports"))) {
                    result.merge("headOfficeEmails", 1, Integer::sum);
                }
            }
        }
        return result;
    }

    BranchMonth summarise(School s, YearMonth month) {
        LocalDate from = month.atDay(1), to = month.atEndOfMonth();
        PeopleReportService.PeopleReport p = people.report(s.getId(), from, to);
        AttendanceReport a = reports.attendanceReport(s.getId(), from, to, 75);
        FeeReport f = reports.feeReport(s.getId(), null);
        boolean marked = a.classes() != null && a.classes().stream().anyMatch(c -> c.daysMarked() > 0);
        return new BranchMonth(s.getName(), p.children(), p.joined(), p.left(), marked ? a.overallPercent() : null,
            f.collected(), f.expected(), f.outstanding(), f.studentsWithDues(), p.enquiries(), p.enquiriesAdmitted());
    }

    static List<String> branchBody(BranchMonth m, YearMonth month) {
        List<String> out = new ArrayList<>();
        out.add("Here is " + label(month) + " at " + m.school() + ".");
        out.add("Children: " + m.children() + " on roll" + (m.joined() > 0 || m.left() > 0 ? " (" + m.joined() + " joined, " + m.left() + " left)" : "") + ".");
        out.add("Attendance: " + (m.attendancePercent() == null ? "no registers were taken." : pct(m.attendancePercent()) + " across the month."));
        out.add("Fees this session: " + inr(m.collected()) + " collected of " + inr(m.expected())
            + (m.stillDue() != null && m.stillDue().signum() > 0 ? "; " + inr(m.stillDue()) + " still due from " + m.childrenWithDues() + " " + (m.childrenWithDues() == 1 ? "child" : "children") + "." : "; nothing still due."));
        out.add("Enquiries: " + m.enquiries() + (m.enquiriesAdmitted() > 0 ? ", " + m.enquiriesAdmitted() + " admitted." : "."));
        out.add("Names and details are in the app, not in this email.");
        return out;
    }

    static List<String> headOfficeBody(List<BranchMonth> all, YearMonth month) {
        List<String> out = new ArrayList<>();
        out.add("Here is " + label(month) + " for every active branch.");
        BigDecimal due = BigDecimal.ZERO, collected = BigDecimal.ZERO;
        int children = 0;
        for (BranchMonth m : all) {
            children += m.children();
            if (m.collected() != null) collected = collected.add(m.collected());
            if (m.stillDue() != null) due = due.add(m.stillDue());
            out.add(m.school() + ": " + m.children() + " children · attendance "
                + (m.attendancePercent() == null ? "not taken" : pct(m.attendancePercent())) + " · "
                + inr(m.collected()) + " collected · " + inr(m.stillDue()) + " still due · " + m.enquiries() + " enquiries");
        }
        out.add(1, "All branches: " + children + " children · " + inr(collected) + " collected this session · " + inr(due) + " still due.");
        return out;
    }

    static String label(YearMonth month) {
        return month.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear();
    }

    /** ₹8,68,400: Indian grouping (last three digits, then pairs). */
    static String inr(BigDecimal v) {
        long n = (v == null ? BigDecimal.ZERO : v).setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        String sign = n < 0 ? "-" : "";
        String d = Long.toString(Math.abs(n));
        if (d.length() <= 3) return "₹" + sign + d;
        String last = d.substring(d.length() - 3), rest = d.substring(0, d.length() - 3);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < rest.length(); i++) {
            if (i > 0 && (rest.length() - i) % 2 == 0) b.append(',');
            b.append(rest.charAt(i));
        }
        return "₹" + sign + b + "," + last;
    }

    static String pct(double v) {
        return (Math.round(v * 10) / 10.0 + "%").replace(".0%", "%");
    }
}
