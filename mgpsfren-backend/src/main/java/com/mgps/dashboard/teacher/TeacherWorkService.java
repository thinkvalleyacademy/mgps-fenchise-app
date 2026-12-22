package com.mgps.dashboard.teacher;

import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.staff.dto.StaffDtos.StaffLeaveRequest;
import com.mgps.staff.entity.StaffLeaveType;
import com.mgps.staff.service.StaffService;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * What a teacher has to do (#73): marks and progress reports still to enter for their classes, and their own
 * leave. Reads the branch database the request is routed to.
 */
@Service
public class TeacherWorkService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final String LEAVE_CATEGORY = "LEAVE";

    private final JdbcTemplate jdbc;
    private final AcademicYearRepository years;
    private final StaffService staff;
    @Autowired(required = false) private NotificationService notifications;

    public TeacherWorkService(JdbcTemplate jdbc, AcademicYearRepository years, StaffService staff) {
        this.jdbc = jdbc;
        this.years = years;
        this.staff = staff;
    }

    static LocalDate today() { return LocalDate.now(IST); }

    private static AuthenticatedUser me() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u) || u.getSchoolId() == null)
            throw new BusinessLogicException("Sign in to your school first");
        return u;
    }

    // ------------------------------------------------------------------ marks and reports

    public Map<String, Object> work() {
        AuthenticatedUser u = me();
        LocalDate today = today();
        UUID yearId = years.findBySchoolIdAndIsActiveTrue(u.getSchoolId()).map(y -> y.getId()).orElse(null);
        List<UUID> classIds = jdbc.queryForList("SELECT class_id FROM teacher_class_assignments WHERE teacher_user_id = ?", UUID.class, u.getUserId());
        List<Map<String, Object>> marks = new ArrayList<>(), reports = new ArrayList<>();
        int marksDone = 0;
        if (!classIds.isEmpty()) {
            String in = String.join(",", Collections.nCopies(classIds.size(), "?"));
            List<Object> args = new ArrayList<>(classIds);
            args.add(u.getSchoolId());
            String yearClause = "";
            if (yearId != null) { yearClause = " AND (e.academic_year_id = ? OR e.academic_year_id IS NULL)"; args.add(yearId); }
            List<Map<String, Object>> exams = jdbc.queryForList("""
                SELECT e.id, e.exam_name, e.exam_type, e.status, e.start_date, e.end_date, e.class_id, c.name AS class_name,
                  (SELECT count(*) FROM exam_schedules s WHERE s.exam_id = e.id) AS papers,
                  (SELECT count(*) FROM students st WHERE st.class_id = e.class_id AND COALESCE(st.is_active, true)
                     AND COALESCE(st.status, 'ADMITTED') NOT IN ('TRANSFERRED', 'WITHDRAWN', 'LEFT', 'ALUMNI')) AS children,
                  (SELECT count(*) FROM marks m JOIN exam_schedules s ON s.id = m.exam_schedule_id JOIN students st ON st.id = m.student_id
                     WHERE s.exam_id = e.id AND (m.marks_obtained IS NOT NULL OR COALESCE(m.is_absent, false))
                     AND st.class_id = e.class_id AND COALESCE(st.is_active, true)
                     AND COALESCE(st.status, 'ADMITTED') NOT IN ('TRANSFERRED', 'WITHDRAWN', 'LEFT', 'ALUMNI')) AS entered,
                  (SELECT count(*) FROM exam_progress_reports r JOIN students st ON st.id = r.student_id
                     WHERE r.exam_id = e.id AND st.class_id = e.class_id AND COALESCE(st.is_active, true)
                     AND COALESCE(st.status, 'ADMITTED') NOT IN ('TRANSFERRED', 'WITHDRAWN', 'LEFT', 'ALUMNI')) AS reports
                FROM exams e JOIN academic_classes c ON c.id = e.class_id
                WHERE e.class_id IN (""" + in + ") AND e.school_id = ? AND COALESCE(e.is_active, true)" + yearClause
                + " ORDER BY COALESCE(e.end_date, e.start_date, e.exam_date), c.name", args.toArray());
            for (Map<String, Object> e : exams) {
                LocalDate start = date(e.get("start_date")), end = date(e.get("end_date"));
                String status = (String) e.get("status");
                long papers = num(e.get("papers")), children = num(e.get("children"));
                if (papers == 0 || children == 0) continue;
                if (TeacherWorkRules.marksDue(status, start, end, today)) {
                    long expected = papers * children, entered = Math.min(num(e.get("entered")), expected);
                    if (entered < expected) marks.add(row(e, start, end, entered, expected));
                    else marksDone++;
                }
                if (TeacherWorkRules.reportsDue((String) e.get("exam_type"), status, start, end, today)) {
                    long done = Math.min(num(e.get("reports")), children);
                    if (done < children) reports.add(row(e, start, end, done, children));
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("classes", classIds.size());
        out.put("marks", marks);
        out.put("reports", reports);
        out.put("examsComplete", marksDone);
        return out;
    }

    private static Map<String, Object> row(Map<String, Object> e, LocalDate start, LocalDate end, long done, long expected) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("examId", e.get("id"));
        m.put("examName", e.get("exam_name"));
        m.put("classId", e.get("class_id"));
        m.put("className", e.get("class_name"));
        m.put("status", e.get("status"));
        m.put("startDate", start);
        m.put("endDate", end);
        m.put("done", done);
        m.put("expected", expected);
        return m;
    }

    private static long num(Object o) { return o == null ? 0 : ((Number) o).longValue(); }

    private static LocalDate date(Object o) {
        if (o instanceof Date d) return d.toLocalDate();
        if (o instanceof LocalDate d) return d;
        return null;
    }

    // ------------------------------------------------------------------ own leave

    private UUID myStaffId(AuthenticatedUser u) {
        List<UUID> ids = jdbc.queryForList("""
            SELECT m.id FROM staff_members m JOIN staff_details d ON d.staff_id = m.id
            WHERE d.user_id = ? AND (m.school_id = ? OR m.school_id IS NULL) LIMIT 1""", UUID.class, u.getUserId(), u.getSchoolId());
        return ids.isEmpty() ? null : ids.get(0);
    }

    public Map<String, Object> myLeave() {
        AuthenticatedUser u = me();
        UUID staffId = myStaffId(u);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("linked", staffId != null);
        out.put("today", today());
        out.put("types", Arrays.stream(StaffLeaveType.values()).map(Enum::name).toList());
        out.put("items", staffId == null ? List.of() : jdbc.queryForList("""
            SELECT id AS "leaveId", leave_type AS "leaveType", start_date AS "startDate", end_date AS "endDate", reason, status,
                   approved_by AS "approvedBy", remarks, created_at AS "createdAt"
            FROM staff_leave_applications WHERE staff_id = ? ORDER BY start_date DESC, created_at DESC LIMIT 20""", staffId));
        return out;
    }

    /** Not one transaction: the request is saved (and committed) first, so the list returned includes it. */
    public Map<String, Object> askLeave(String type, LocalDate start, LocalDate end, String reason) {
        AuthenticatedUser u = me();
        UUID staffId = myStaffId(u);
        if (staffId == null) throw new BusinessLogicException("Your login isn't linked to a staff record yet. Ask the school office to link it in Staff Management.");
        StaffLeaveType leaveType = null;
        if (type != null && !type.isBlank()) {
            try { leaveType = StaffLeaveType.valueOf(type.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ex) { throw new BusinessLogicException("Choose the type of leave"); }
        }
        boolean overlaps = start != null && end != null && Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM staff_leave_applications WHERE staff_id = ? AND status IN ('PENDING', 'APPROVED')
              AND start_date <= ? AND end_date >= ?)""", Boolean.class, staffId, Date.valueOf(end), Date.valueOf(start)));
        TeacherWorkRules.checkLeave(leaveType == null ? null : leaveType.name(), start, end, reason, today(), overlaps);

        StaffLeaveRequest req = new StaffLeaveRequest();
        req.setSchoolId(u.getSchoolId());
        req.setLeaveType(leaveType);
        req.setStartDate(start);
        req.setEndDate(end);
        req.setReason(reason.trim());
        staff.applyLeave(staffId, req);

        if (notifications != null) {
            String who = jdbc.queryForList("SELECT trim(first_name || ' ' || COALESCE(last_name, '')) FROM app_users WHERE id = ?", String.class, u.getUserId())
                .stream().findFirst().orElse(u.getUsername());
            long n = TeacherWorkRules.days(start, end);
            String when = start.equals(end) ? start.toString() : start + " to " + end;
            List<UUID> approvers = jdbc.queryForList("""
                SELECT id FROM app_users WHERE school_id = ? AND status = 'ACTIVE' AND id <> ?
                  AND (role IN ('SCHOOL_ADMIN', 'PRINCIPAL') OR additional_roles LIKE '%PRINCIPAL%')""", UUID.class, u.getSchoolId(), u.getUserId());
            for (UUID a : approvers) {
                try {
                    notifications.notify(new NotificationMessage(u.getSchoolId(), a, "Leave request from " + who,
                        who + " asked for " + n + " day" + (n == 1 ? "" : "s") + " of " + leaveType.name().toLowerCase(Locale.ROOT) + " leave (" + when + "): " + reason.trim(),
                        LEAVE_CATEGORY, "/staff-management/leave"));
                } catch (RuntimeException ignored) { }
            }
        }
        return myLeave();
    }
}
