package com.mgps.headoffice.branch;

import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Supplier;

/**
 * Read-only picture of how a branch is running (#40), for head office: classes, registers, lessons, timetable,
 * fees, questions and leave. Figures only, no children's or parents' names. Each part is read on its own, so a
 * table a branch hasn't set up yet just leaves that part out.
 */
@Service
public class BranchOperationsService {
    private static final Logger log = LoggerFactory.getLogger(BranchOperationsService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final String ACTIVE_STUDENT = " COALESCE(st.is_active, true) AND COALESCE(st.status, 'ADMITTED') NOT IN ('TRANSFERRED', 'WITHDRAWN', 'LEFT', 'ALUMNI')";

    private final JdbcTemplate jdbc;
    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    /** The branch being read; each part runs in that branch's database, in its own transaction. */
    private final ThreadLocal<School> school = new ThreadLocal<>();

    public BranchOperationsService(JdbcTemplate jdbc, SchoolRepository schools, TenantExecutionService tenants) {
        this.jdbc = jdbc;
        this.schools = schools;
        this.tenants = tenants;
    }

    public Map<String, Object> operations(UUID schoolId) {
        School school = tenants.inMaster(() -> schools.findById(schoolId)).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        LocalDate today = LocalDate.now(IST);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schoolId", schoolId);
        out.put("schoolName", school.getName());
        out.put("today", today);
        out.put("enquiries", safe("enquiries", () -> tenants.inMaster(() -> jdbc.queryForMap("""
            SELECT count(*) FILTER (WHERE COALESCE(status, 'NEW') NOT IN ('ADMITTED', 'CLOSED', 'LOST')) AS open,
                   count(*) FILTER (WHERE next_follow_up IS NOT NULL AND next_follow_up < ? AND COALESCE(status, 'NEW') NOT IN ('ADMITTED', 'CLOSED', 'LOST')) AS overdue,
                   count(*) FILTER (WHERE created_at >= ?) AS last30
            FROM enquiries WHERE school_id = ?""", Date.valueOf(today), Date.valueOf(today.minusDays(30)), schoolId))));
        this.school.set(school);
        try { fill(out, schoolId, today); } finally { this.school.remove(); }
        return out;
    }

    private void fill(Map<String, Object> out, UUID schoolId, LocalDate today) {
        Date d0 = Date.valueOf(today), d7 = Date.valueOf(today.minusDays(6)), d30 = Date.valueOf(today.minusDays(29));
        out.put("session", safe("session", () -> jdbc.queryForList("SELECT name FROM academic_years WHERE school_id = ? AND is_active LIMIT 1", String.class, schoolId)
            .stream().findFirst().orElse(null)));

        out.put("people", safe("people", () -> jdbc.queryForMap("""
            SELECT (SELECT count(*) FROM students st WHERE st.school_id = ? AND """ + ACTIVE_STUDENT + """
                   ) AS children,
                   (SELECT count(*) FROM staff_members WHERE school_id = ? AND COALESCE(status, 'ACTIVE') = 'ACTIVE') AS staff,
                   (SELECT count(*) FROM app_users WHERE school_id = ? AND status = 'ACTIVE' AND (role = 'TEACHER' OR additional_roles LIKE '%TEACHER%')) AS teachers,
                   (SELECT count(DISTINCT parent_user_id) FROM parent_student_links) AS parents""", schoolId, schoolId, schoolId)));

        // Registers: the last day any register was taken, and the last 7 days' rate.
        out.put("attendance", safe("attendance", () -> {
            Map<String, Object> a = new LinkedHashMap<>(jdbc.queryForMap("""
                SELECT max(r.attendance_date) AS "lastDay",
                       count(*) FILTER (WHERE r.attendance_date >= ? AND r.status = 'PRESENT') AS present7,
                       count(*) FILTER (WHERE r.attendance_date >= ?) AS marked7
                FROM student_attendance_records r JOIN students st ON st.id = r.student_id WHERE st.school_id = ?""", d7, d7, schoolId));
            long marked = num(a.get("marked7"));
            a.put("rate7", marked == 0 ? null : Math.round(num(a.get("present7")) * 1000.0 / marked) / 10.0);
            return a;
        }));

        List<Map<String, Object>> classes = safe("classes", () -> jdbc.queryForList("""
            SELECT c.id, c.name,
              (SELECT count(*) FROM academic_sections s WHERE s.class_id = c.id AND COALESCE(s.is_active, true)) AS sections,
              (SELECT count(*) FROM students st WHERE st.class_id = c.id AND """ + ACTIVE_STUDENT + """
              ) AS children,
              (SELECT string_agg(trim(u.first_name || ' ' || COALESCE(u.last_name, '')), ', ' ORDER BY u.first_name)
                 FROM teacher_class_assignments t JOIN app_users u ON u.id = t.teacher_user_id WHERE t.class_id = c.id) AS teachers
            FROM academic_classes c WHERE c.school_id = ? AND COALESCE(c.is_active, true)
            ORDER BY CASE lower(c.name) WHEN 'playgroup' THEN 1 WHEN 'nursery' THEN 2 WHEN 'lkg' THEN 3 WHEN 'ukg' THEN 4 ELSE 9 END, c.name""", schoolId));
        if (classes == null) classes = List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> c : classes) {
            UUID classId = (UUID) c.get("id");
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("classId", classId);
            r.put("name", c.get("name"));
            r.put("sections", num(c.get("sections")));
            r.put("children", num(c.get("children")));
            r.put("teachers", c.get("teachers"));
            r.put("register", safe("register", () -> jdbc.queryForMap("""
                SELECT max(r.attendance_date) AS "lastDay",
                  count(*) FILTER (WHERE r.attendance_date = (SELECT max(r2.attendance_date) FROM student_attendance_records r2 JOIN students s2 ON s2.id = r2.student_id WHERE s2.class_id = ?) AND r.status = 'PRESENT') AS present,
                  count(*) FILTER (WHERE r.attendance_date = (SELECT max(r2.attendance_date) FROM student_attendance_records r2 JOIN students s2 ON s2.id = r2.student_id WHERE s2.class_id = ?)) AS marked
                FROM student_attendance_records r JOIN students st ON st.id = r.student_id WHERE st.class_id = ?""", classId, classId, classId)));
            r.put("lessons30", safe("lessons", () -> jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE p.done) AS done, count(*) AS planned
                FROM curriculum_periods p JOIN curriculum_day_plans d ON d.id = p.day_plan_id
                WHERE d.class_id = ? AND d.plan_date BETWEEN ? AND ?""", classId, d30, d0)));
            r.put("timetable", safe("timetable", () -> jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM timetable_lessons l JOIN academic_sections s ON s.id = l.section_id WHERE s.class_id = ?) AS lessons,
                       (SELECT count(*) FROM timetable_lessons l JOIN academic_sections s ON s.id = l.section_id WHERE s.class_id = ? AND l.teacher_user_id IS NULL) AS "noTeacher\"""", classId, classId)));
            r.put("diary7", safe("diary", () -> jdbc.queryForObject("SELECT count(*) FROM daily_diary WHERE class_id = ? AND diary_date >= ?", Long.class, classId, d7)));
            r.put("dues", safe("dues", () -> jdbc.queryForMap("""
                SELECT count(DISTINCT f.student_id) AS children,
                       COALESCE(sum(GREATEST(f.amount_due - COALESCE(f.amount_paid, 0) - COALESCE(f.discount_amount, 0), 0)), 0) AS amount
                FROM student_fees f JOIN students st ON st.id = f.student_id
                WHERE st.class_id = ? AND f.status <> 'PAID' AND f.amount_due - COALESCE(f.amount_paid, 0) - COALESCE(f.discount_amount, 0) > 0""", classId)));
            rows.add(r);
        }
        out.put("classes", rows);

        out.put("fees", safe("fees", () -> jdbc.queryForMap("""
            SELECT (SELECT COALESCE(sum(GREATEST(amount_due - COALESCE(amount_paid, 0) - COALESCE(discount_amount, 0), 0)), 0) FROM student_fees WHERE status <> 'PAID') AS outstanding,
                   (SELECT count(DISTINCT student_id) FROM student_fees WHERE status <> 'PAID' AND amount_due - COALESCE(amount_paid, 0) - COALESCE(discount_amount, 0) > 0) AS "childrenWithDues",
                   (SELECT count(DISTINCT student_id) FROM student_fees WHERE status <> 'PAID' AND due_date < ? AND amount_due - COALESCE(amount_paid, 0) - COALESCE(discount_amount, 0) > 0) AS "childrenOverdue",
                   (SELECT COALESCE(sum(amount_paid), 0) FROM fee_payments WHERE NOT COALESCE(reversed, false) AND payment_date >= date_trunc('month', ?::date)) AS "collectedThisMonth",
                   (SELECT count(*) FROM fee_payment_claims WHERE status = 'PENDING') AS "upiToCheck\"""", d0, d0)));

        out.put("queries", safe("queries", () -> jdbc.queryForMap("""
            SELECT count(*) FILTER (WHERE status <> 'RESOLVED') AS open,
                   count(*) FILTER (WHERE status <> 'RESOLVED' AND school_unread) AS unanswered,
                   min(created_at) FILTER (WHERE status <> 'RESOLVED') AS "oldestOpen",
                   count(*) FILTER (WHERE created_at >= ?) AS last30
            FROM parent_queries""", d30)));

        out.put("leave", safe("leave", () -> jdbc.queryForMap("""
            SELECT (SELECT count(*) FROM staff_leave_applications WHERE status = 'APPROVED' AND ? BETWEEN start_date AND end_date) AS "staffOnLeaveToday",
                   (SELECT count(*) FROM staff_leave_applications WHERE status = 'PENDING') AS "staffPending",
                   (SELECT count(*) FROM leave_requests WHERE status = 'PENDING') AS "childPending\"""", d0)));

        out.put("communication", safe("communication", () -> jdbc.queryForMap("""
            SELECT (SELECT count(*) FROM announcements WHERE COALESCE(published, true) AND NOT COALESCE(archived, false) AND created_at >= ?) AS "notices30",
                   (SELECT count(*) FROM daily_diary WHERE diary_date >= ?) AS "diary7",
                   (SELECT max(created_at) FROM app_activity_logs) AS "lastActivity",
                   (SELECT count(*) FROM app_activity_logs WHERE created_at >= ?) AS "actions7\"""", d30, d7, d7)));

        out.put("exams", safe("exams", () -> jdbc.queryForMap("""
            SELECT count(*) FILTER (WHERE status = 'SCHEDULED' AND COALESCE(start_date, exam_date) >= ?) AS upcoming,
                   min(COALESCE(start_date, exam_date)) FILTER (WHERE status = 'SCHEDULED' AND COALESCE(start_date, exam_date) >= ?) AS "nextOn",
                   count(*) FILTER (WHERE status = 'COMPLETED') AS completed
            FROM exams WHERE COALESCE(is_active, true)""", d0, d0)));
    }

    private <T> T safe(String part, Supplier<T> read) {
        try {
            School s = school.get();
            return s == null ? read.get() : tenants.inTenant(s, read);
        } catch (RuntimeException ex) {
            log.warn("Branch operations: could not read {}: {}", part, ex.getMessage());
            return null;
        }
    }

    private static long num(Object o) {
        if (o == null) return 0;
        if (o instanceof BigDecimal b) return b.longValue();
        return ((Number) o).longValue();
    }
}
