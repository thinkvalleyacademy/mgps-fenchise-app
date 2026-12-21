package com.mgps.student.attendance;

import com.mgps.access.AccessScopeService;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.audit.ActivityLogService;
import com.mgps.calendar.SchoolCalendarService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.tenant.TenantGuard;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Attendance history: a class's month, one child's record and changes, lead corrections and WhatsApp to parents (#71). */
@Service
@Transactional
public class AttendanceService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private final StudentRepository students;
    private final StudentAttendanceRepository marks;
    private final AttendanceChangeRepository changes;
    private final AcademicClassRepository classes;
    private final AccessScopeService scope;
    private final AttendanceTracker tracker;
    private final ActivityLogService activityLog;
    private final TenantGuard tenantGuard;

    @Autowired(required = false)
    private SchoolCalendarService calendar;

    public AttendanceService(StudentRepository students, StudentAttendanceRepository marks, AttendanceChangeRepository changes,
                             AcademicClassRepository classes, AccessScopeService scope, AttendanceTracker tracker,
                             ActivityLogService activityLog, TenantGuard tenantGuard) {
        this.students = students;
        this.marks = marks;
        this.changes = changes;
        this.classes = classes;
        this.scope = scope;
        this.tracker = tracker;
        this.activityLog = activityLog;
        this.tenantGuard = tenantGuard;
    }

    // ------------------------------------------------------------------ DTOs

    public record MonthDay(LocalDate date, boolean open, String closedReason) {}
    public record MonthRow(UUID studentId, String name, String admissionNumber, Map<LocalDate, String> marks,
                           int present, int late, int halfDay, int absent, int leave, int marked, double percent, int absentRun) {}
    public record ClassMonth(UUID classId, String className, String month, List<MonthDay> days, List<MonthRow> rows,
                             double classPercent, int schoolDays) {}
    public record DayMark(LocalDate date, AttendanceStatus status, String reason, String reasonLabel, LocalTime arrivedAt,
                          String remarks, String markedByName, LocalDateTime markedAt) {}
    public record ChangeView(LocalDate date, String oldStatus, String newStatus, String oldReason, String newReason, String note,
                             boolean afterWindow, String changedByName, LocalDateTime changedAt) {}
    public record ChildHistory(UUID studentId, String name, String className, LocalDate from, LocalDate to, List<DayMark> days,
                               List<ChangeView> changes, int present, int late, int halfDay, int absent, int leave, double percent) {}
    public record Correction(UUID studentId, LocalDate date, AttendanceStatus status, String absenceReason, LocalTime arrivedAt,
                             String remarks, String reason) {}
    public record WhatsApp(String link, String parentName, String message) {}

    // ------------------------------------------------------------------ class month

    @Transactional(readOnly = true)
    public ClassMonth classMonth(UUID schoolId, UUID classId, String month) {
        tenantGuard.assertSchoolAccessible(schoolId);
        scope.assertClassAccessible(classId);
        YearMonth ym = parseMonth(month);
        LocalDate from = ym.atDay(1), to = ym.atEndOfMonth();
        LocalDate today = tracker.today();
        Map<LocalDate, SchoolCalendarService.DayInfo> closed = calendar == null ? Map.of() : calendar.closedDays(schoolId, from, to);
        List<MonthDay> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            SchoolCalendarService.DayInfo c = closed.get(d);
            days.add(new MonthDay(d, c == null, c == null ? null : c.reason()));
        }
        int schoolDays = (int) days.stream().filter(d -> d.open() && !d.date().isAfter(today)).count();
        List<Student> kids = classKids(schoolId, classId);
        Map<UUID, List<StudentAttendance>> byKid = kids.isEmpty() ? Map.of()
            : marks.findByStudentIdInAndAttendanceDateBetween(kids.stream().map(Student::getId).toList(), from, to).stream()
                .collect(Collectors.groupingBy(StudentAttendance::getStudentId));
        List<MonthRow> rows = new ArrayList<>();
        List<AttendanceStatus> all = new ArrayList<>();
        for (Student k : kids) {
            List<StudentAttendance> list = byKid.getOrDefault(k.getId(), List.of()).stream()
                .sorted(Comparator.comparing(StudentAttendance::getAttendanceDate)).toList();
            Map<LocalDate, String> m = new TreeMap<>();
            list.forEach(a -> m.put(a.getAttendanceDate(), a.getStatus().name()));
            List<AttendanceStatus> st = list.stream().map(StudentAttendance::getStatus).toList();
            all.addAll(st);
            rows.add(new MonthRow(k.getId(), name(k), k.getAdmissionNumber(), m, count(st, AttendanceStatus.PRESENT),
                count(st, AttendanceStatus.LATE), count(st, AttendanceStatus.HALF_DAY), count(st, AttendanceStatus.ABSENT),
                count(st, AttendanceStatus.LEAVE), st.size(), AttendanceRules.percent(st), absentRun(list)));
        }
        String className = classes.findById(classId).map(AcademicClass::getName).orElse("Class");
        return new ClassMonth(classId, className, ym.toString(), days, rows, AttendanceRules.percent(all), schoolDays);
    }

    /** Absences in a row up to the latest mark (a child away for several days running is worth a call). */
    static int absentRun(List<StudentAttendance> sorted) {
        int run = 0;
        for (int i = sorted.size() - 1; i >= 0 && sorted.get(i).getStatus() == AttendanceStatus.ABSENT; i--) run++;
        return run;
    }

    // ------------------------------------------------------------------ one child

    @Transactional(readOnly = true)
    public ChildHistory childHistory(UUID studentId, LocalDate from, LocalDate to) {
        Student s = student(studentId);
        LocalDate end = to != null ? to : tracker.today();
        LocalDate start = from != null ? from : end.minusDays(60);
        if (start.isAfter(end)) throw new BusinessLogicException("The start date must be on or before the end date");
        if (start.plusDays(370).isBefore(end)) throw new BusinessLogicException("Ask for at most one year at a time");
        List<StudentAttendance> list = marks.findByStudentIdAndAttendanceDateBetween(studentId, start, end).stream()
            .sorted(Comparator.comparing(StudentAttendance::getAttendanceDate).reversed()).toList();
        List<DayMark> days = list.stream().map(a -> new DayMark(a.getAttendanceDate(), a.getStatus(), a.getAbsenceReason(),
            AttendanceRules.reasonLabel(a.getAbsenceReason()), a.getArrivedAt(), a.getRemarks(), a.getMarkedByName(), a.getUpdatedAt())).toList();
        List<ChangeView> ch = changes.findByStudentIdAndAttendanceDateBetweenOrderByChangedAtDesc(studentId, start, end).stream()
            .map(c -> new ChangeView(c.getAttendanceDate(), c.getOldStatus(), c.getNewStatus(), c.getOldReason(), c.getNewReason(),
                c.getNote(), c.isAfterWindow(), c.getChangedByName(), c.getChangedAt())).toList();
        List<AttendanceStatus> st = list.stream().map(StudentAttendance::getStatus).toList();
        String className = s.getClassId() == null ? null : classes.findById(s.getClassId()).map(AcademicClass::getName).orElse(null);
        return new ChildHistory(studentId, name(s), className, start, end, days, ch, count(st, AttendanceStatus.PRESENT),
            count(st, AttendanceStatus.LATE), count(st, AttendanceStatus.HALF_DAY), count(st, AttendanceStatus.ABSENT),
            count(st, AttendanceStatus.LEAVE), AttendanceRules.percent(st));
    }

    // ------------------------------------------------------------------ lead correction

    /** The principal or admin corrects a mark, on any past school day, with a reason that goes in the log. */
    public ChildHistory correct(Correction req) {
        if (req == null || req.studentId() == null || req.date() == null) throw new BusinessLogicException("Choose the child and the day");
        if (!tracker.isLead()) throw new AccessDeniedException("Only the principal or school admin can correct attendance");
        Student s = student(req.studentId());
        LocalDate today = tracker.today();
        if (req.date().isAfter(today)) throw new BusinessLogicException("Attendance cannot be marked for a future date");
        String why = req.reason() == null ? "" : req.reason().trim();
        if (why.length() < 5) throw new BusinessLogicException("Say why you are correcting it (at least 5 characters)");
        if (why.length() > 300) throw new BusinessLogicException("Keep the reason under 300 characters");
        if (calendar != null) calendar.assertOpen(s.getSchoolId(), req.date(), "Attendance isn't taken on closed days.");
        AttendanceRules.Mark mark = AttendanceRules.normalise(req.status(), req.absenceReason(), req.arrivedAt(), req.remarks());
        Optional<StudentAttendance> found = marks.findByStudentIdAndAttendanceDate(s.getId(), req.date());
        StudentAttendance rec = found.orElseGet(() -> new StudentAttendance(UUID.randomUUID(), s.getId(), req.date(), mark.status(), null, null, null));
        String before = found.map(a -> a.getStatus().name()).orElse(null);
        boolean afterWindow = !AttendanceRules.withinWindow(req.date(), today);
        // A lead's first mark on an unmarked day is a correction too, so it is always logged.
        tracker.apply(s.getSchoolId(), rec, false, mark, why, afterWindow, tracker.me(), tracker.myName());
        if (found.isEmpty()) rec.setStatus(mark.status());
        marks.save(rec);
        activityLog.recordByCurrentUser(s.getSchoolId(), "ATTENDANCE_CORRECTED", "STUDENT", s.getId(), Map.of(
            "date", req.date().toString(), "from", String.valueOf(before), "to", mark.status().name(), "reason", why));
        if (req.date().equals(today)) tracker.afterSave(s.getSchoolId(), today, List.of(s.getId()));
        return childHistory(s.getId(), req.date().minusDays(30), today);
    }

    // ------------------------------------------------------------------ WhatsApp to parents

    /**
     * A ready WhatsApp message to the parent about a child's absence or late arrival that day. The number is
     * inside the link, so each one is logged and the day is stamped as "parent contacted".
     */
    public WhatsApp whatsapp(UUID studentId, LocalDate date) {
        Student s = student(studentId);
        LocalDate day = date != null ? date : tracker.today();
        StudentAttendance a = marks.findByStudentIdAndAttendanceDate(studentId, day)
            .orElseThrow(() -> new BusinessLogicException("Save the register first"));
        if (a.getStatus() != AttendanceStatus.ABSENT && a.getStatus() != AttendanceStatus.LATE) {
            throw new BusinessLogicException("Messages to parents are for children marked absent or late");
        }
        String number = AttendanceRules.whatsappNumber(s.getParentPhone());
        if (number == null) throw new BusinessLogicException("There is no parent mobile number for " + name(s) + ". Add it in the child's profile.");
        String message = message(s, a, day);
        a.setParentContactedAt(LocalDateTime.now(AttendanceTracker.ZONE));
        marks.save(a);
        activityLog.recordByCurrentUser(s.getSchoolId(), "ATTENDANCE_PARENT_WHATSAPP", "STUDENT", studentId,
            Map.of("date", day.toString(), "status", a.getStatus().name()));
        return new WhatsApp("https://wa.me/" + number + "?text=" + URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20"),
            s.getParentName(), message);
    }

    static String message(Student s, StudentAttendance a, LocalDate day) {
        String first = s.getFirstName() == null ? "your child" : s.getFirstName().trim();
        String greet = "Namaste" + (s.getParentName() == null || s.getParentName().isBlank() ? "" : " " + s.getParentName().trim()) + ",\n";
        if (a.getStatus() == AttendanceStatus.LATE) {
            return greet + first + " reached school late today (" + day.format(DAY) + ")"
                + (a.getArrivedAt() == null ? "" : " at " + a.getArrivedAt().format(TIME))
                + ". School starts on time, so please help " + first + " arrive a little earlier.\n— Class teacher";
        }
        return greet + first + " is absent from school today (" + day.format(DAY) + ")."
            + " Please let us know the reason. We hope everything is all right.\n— Class teacher";
    }

    // ------------------------------------------------------------------ helpers

    private Student student(UUID id) {
        Student s = students.findById(id).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        scope.assertStudentAccessible(s);
        if (scope.currentScope().isChildScoped() && !scope.currentScope().unrestricted()
            && scope.currentScope().studentIds().contains(id)) {
            // Parents use the parent portal, not the staff history.
            throw new AccessDeniedException("Use My Child to see your child's attendance");
        }
        return s;
    }

    private List<Student> classKids(UUID schoolId, UUID classId) {
        return students.findBySchoolIdAndClassId(schoolId, classId).stream()
            .filter(s -> s.getStatus() == null || s.getStatus() == StudentStatus.ACTIVE || s.getStatus() == StudentStatus.ADMITTED)
            .sorted(Comparator.comparing(AttendanceService::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) return YearMonth.now(AttendanceTracker.ZONE);
        try {
            return YearMonth.parse(month.trim());
        } catch (Exception e) {
            throw new BusinessLogicException("Month should look like 2026-12");
        }
    }

    static String name(Student s) {
        return ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
    }

    private static int count(List<AttendanceStatus> list, AttendanceStatus st) {
        return (int) list.stream().filter(x -> x == st).count();
    }
}
