package com.mgps.student.leave;

import com.mgps.access.AccessScopeService;
import com.mgps.access.TeacherClassAssignment;
import com.mgps.access.TeacherClassAssignmentRepository;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.audit.ActivityLogService;
import com.mgps.calendar.SchoolCalendarService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.Attachment;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.storage.FileStorageService;
import com.mgps.student.attendance.AttendanceRules;
import com.mgps.student.attendance.AttendanceTracker;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.UserRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Parents ask for leave and explain absences; class teachers (or the principal) approve (#84). */
@Service
@Transactional
public class LeaveService {

    static final String FILE_CATEGORY = "leave-private";
    static final String CATEGORY = "ATTENDANCE";
    static final String LINK_STAFF = "/attendance/leave";
    static final String LINK_PARENT = "/my-child/attendance";
    private static final Set<String> FILE_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private final LeaveRequestRepository requests;
    private final StudentRepository students;
    private final StudentAttendanceRepository marks;
    private final AcademicClassRepository classes;
    private final TeacherClassAssignmentRepository teachers;
    private final AccessScopeService scope;
    private final AttendanceTracker tracker;
    private final NotificationService notifications;
    private final ActivityLogService activityLog;
    private final TenantGuard tenantGuard;

    @Autowired(required = false) private SchoolCalendarService calendar;
    @Autowired(required = false) private FileStorageService files;

    public LeaveService(LeaveRequestRepository requests, StudentRepository students, StudentAttendanceRepository marks,
                        AcademicClassRepository classes, TeacherClassAssignmentRepository teachers, AccessScopeService scope,
                        AttendanceTracker tracker, NotificationService notifications, ActivityLogService activityLog, TenantGuard tenantGuard) {
        this.requests = requests;
        this.students = students;
        this.marks = marks;
        this.classes = classes;
        this.teachers = teachers;
        this.scope = scope;
        this.tracker = tracker;
        this.notifications = notifications;
        this.activityLog = activityLog;
        this.tenantGuard = tenantGuard;
    }

    // ---------------------------------------------------------------- DTOs

    public record RequestView(UUID requestId, UUID studentId, String studentName, String className, String parentName, String kind,
                              LocalDate fromDate, LocalDate toDate, int schoolDays, String reason, String reasonLabel, String note,
                              boolean hasAttachment, String attachmentName, String status, String decidedByName, LocalDateTime decidedAt,
                              String decisionNote, LocalDateTime createdAt, boolean canCancel) {}
    public record AbsentDay(LocalDate date, String teacherNote) {}
    public record ParentView(UUID studentId, String studentName, List<RequestView> requests, List<AbsentDay> toExplain,
                             List<String> reasons) {}
    public record Apply(LocalDate fromDate, LocalDate toDate, String reason, String note, Attachment attachment) {}
    public record Explain(LocalDate date, String reason, String note) {}
    public record Decision(String note) {}
    /** What the register shows for a child with leave asked for that day. */
    public record LeaveBrief(UUID requestId, String status, String reason, String reasonLabel, String note, LocalDate fromDate,
                             LocalDate toDate, String parentName, boolean hasAttachment) {}

    // ---------------------------------------------------------------- parent

    @Transactional(readOnly = true)
    public ParentView parentView(UUID studentId) {
        Student s = myChild(studentId);
        LocalDate today = tracker.today();
        List<LeaveRequest> mine = requests.findByStudentIdOrderByFromDateDesc(studentId);
        Set<LocalDate> explained = mine.stream().filter(r -> LeaveRequest.EXPLANATION.equals(r.getKind()))
            .map(LeaveRequest::getFromDate).collect(Collectors.toSet());
        List<AbsentDay> toExplain = marks.findByStudentIdAndAttendanceDateBetween(studentId, today.minusDays(LeaveRules.EXPLAIN_DAYS_BACK), today).stream()
            .filter(a -> a.getStatus() == AttendanceStatus.ABSENT)
            .filter(a -> a.getAbsenceReason() == null || "NOT_INFORMED".equals(a.getAbsenceReason()))
            .filter(a -> !explained.contains(a.getAttendanceDate()))
            .sorted(Comparator.comparing(StudentAttendance::getAttendanceDate).reversed())
            .map(a -> new AbsentDay(a.getAttendanceDate(), a.getRemarks())).toList();
        List<RequestView> views = views(mine.stream().limit(20).toList(), today);
        List<String> reasons = AttendanceRules.REASONS.stream().filter(r -> !"NOT_INFORMED".equals(r)).toList();
        return new ParentView(studentId, name(s), views, toExplain, reasons);
    }

    public RequestView apply(UUID studentId, Apply req) {
        Student s = myChild(studentId);
        if (req == null) throw new BusinessLogicException("Fill in the leave form");
        LocalDate today = tracker.today();
        LeaveRules.checkDates(req.fromDate(), req.toDate(), today);
        String reason = LeaveRules.reason(req.reason());
        String note = LeaveRules.note(req.note(), "OTHER".equals(reason));
        boolean hasFile = req.attachment() != null && req.attachment().dataUrl() != null && !req.attachment().dataUrl().isBlank();
        if (hasFile) checkFileType(req.attachment().dataUrl());
        int days = schoolDays(s.getSchoolId(), req.fromDate(), req.toDate());
        if (days == 0) throw new BusinessLogicException("The school is closed on " + (req.fromDate().equals(req.toDate()) ? "that day" : "all those days") + ", so no leave is needed");
        if (!requests.overlapping(studentId, req.fromDate(), req.toDate()).isEmpty()) {
            throw new BusinessLogicException("Leave has already been asked for some of these days. Cancel that request first to change it.");
        }
        UUID me = scope.currentUserId();
        LeaveRequest r = new LeaveRequest(s.getSchoolId(), studentId, s.getClassId(), me, tracker.myName(), LeaveRequest.LEAVE,
            req.fromDate(), req.toDate(), reason, note, LocalDateTime.now(AttendanceTracker.ZONE));
        if (hasFile) {
            r.attach(store(s.getSchoolId(), req.attachment()), cleanName(req.attachment().name()));
        }
        requests.save(r);
        String when = span(r.getFromDate(), r.getToDate());
        notifyTeachers(s, "Leave asked: " + name(s), r.getParentName() + " asked for leave for " + first(s) + " (" + when + "): "
            + AttendanceRules.reasonLabel(reason) + (note == null ? "." : ". “" + note + "”"));
        activityLog.recordByCurrentUser(s.getSchoolId(), "LEAVE_REQUESTED", "STUDENT", studentId,
            Map.of("from", r.getFromDate().toString(), "to", r.getToDate().toString(), "reason", reason));
        return view(r, s, days, today);
    }

    /** The parent gives the reason for a day the child was marked absent. It goes straight into the record. */
    public RequestView explain(UUID studentId, Explain req) {
        Student s = myChild(studentId);
        if (req == null) throw new BusinessLogicException("Choose the day and the reason");
        LocalDate today = tracker.today();
        LeaveRules.checkExplainDate(req.date(), today);
        String reason = LeaveRules.reason(req.reason());
        String note = LeaveRules.note(req.note(), "OTHER".equals(reason));
        StudentAttendance a = marks.findByStudentIdAndAttendanceDate(studentId, req.date())
            .filter(m -> m.getStatus() == AttendanceStatus.ABSENT)
            .orElseThrow(() -> new BusinessLogicException(first(s) + " isn't marked absent on " + req.date().format(DAY)));
        boolean already = requests.findByStudentIdOrderByFromDateDesc(studentId).stream()
            .anyMatch(r -> LeaveRequest.EXPLANATION.equals(r.getKind()) && r.getFromDate().equals(req.date()));
        if (already) throw new BusinessLogicException("You have already given the reason for " + req.date().format(DAY));
        UUID me = scope.currentUserId();
        String parentName = tracker.myName();
        LeaveRequest r = new LeaveRequest(s.getSchoolId(), studentId, s.getClassId(), me, parentName, LeaveRequest.EXPLANATION,
            req.date(), req.date(), reason, note, LocalDateTime.now(AttendanceTracker.ZONE));
        requests.save(r);
        // Keep the teacher's mark; record the reason the parent gave, and log it as a change with the parent's name.
        AttendanceRules.Mark mark = new AttendanceRules.Mark(AttendanceStatus.ABSENT, reason, null, a.getRemarks());
        tracker.apply(s.getSchoolId(), a, false, mark, "Reason given by parent" + (note == null ? "" : ": " + note), false, me,
            parentName == null ? "Parent" : parentName + " (parent)");
        marks.save(a);
        notifyTeachers(s, "Absence explained: " + name(s), (parentName == null ? "The parent" : parentName) + " says " + first(s)
            + " was away on " + req.date().format(DAY) + ": " + AttendanceRules.reasonLabel(reason) + (note == null ? "." : ". “" + note + "”"));
        activityLog.recordByCurrentUser(s.getSchoolId(), "ABSENCE_EXPLAINED", "STUDENT", studentId, Map.of("date", req.date().toString(), "reason", reason));
        return view(r, s, 1, today);
    }

    public RequestView cancel(UUID requestId) {
        LeaveRequest r = find(requestId);
        if (!Objects.equals(r.getParentUserId(), scope.currentUserId())) throw new AccessDeniedException("Only the parent who asked can cancel it");
        LocalDate today = tracker.today();
        if (!canCancel(r, today)) throw new BusinessLogicException("This leave can't be cancelled any more");
        r.decide(LeaveRequest.CANCELLED, scope.currentUserId(), r.getParentName(), null, LocalDateTime.now(AttendanceTracker.ZONE));
        requests.save(r);
        Student s = students.findById(r.getStudentId()).orElse(null);
        if (s != null) notifyTeachers(s, "Leave cancelled: " + name(s), "The leave for " + first(s) + " (" + span(r.getFromDate(), r.getToDate()) + ") was cancelled by the parent.");
        activityLog.recordByCurrentUser(r.getSchoolId(), "LEAVE_CANCELLED", "STUDENT", r.getStudentId(), Map.of("from", r.getFromDate().toString()));
        return view(r, s, schoolDays(r.getSchoolId(), r.getFromDate(), r.getToDate()), today);
    }

    static boolean canCancel(LeaveRequest r, LocalDate today) {
        return LeaveRequest.LEAVE.equals(r.getKind()) && (LeaveRequest.PENDING.equals(r.getStatus())
            || (LeaveRequest.APPROVED.equals(r.getStatus()) && r.getFromDate().isAfter(today)));
    }

    // ---------------------------------------------------------------- staff

    @Transactional(readOnly = true)
    public List<RequestView> staffList(UUID schoolId, String which) {
        tenantGuard.assertSchoolAccessible(schoolId);
        requireStaff();
        AccessScopeService.Scope sc = scope.currentScope();
        List<LeaveRequest> list = "recent".equalsIgnoreCase(which)
            ? requests.findTop100BySchoolIdAndKindAndStatusNotOrderByDecidedAtDesc(schoolId, LeaveRequest.LEAVE, LeaveRequest.PENDING)
            : requests.findBySchoolIdAndStatusOrderByFromDateAsc(schoolId, LeaveRequest.PENDING);
        return views(list.stream().filter(r -> sc.canSeeClass(r.getClassId())).toList(), tracker.today());
    }

    @Transactional(readOnly = true)
    public long pendingCount(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        requireStaff();
        AccessScopeService.Scope sc = scope.currentScope();
        if (tracker.isLead()) return requests.countBySchoolIdAndStatus(schoolId, LeaveRequest.PENDING);
        return sc.classIds().isEmpty() ? 0 : requests.countBySchoolIdAndStatusAndClassIdIn(schoolId, LeaveRequest.PENDING, sc.classIds());
    }

    /** Approving marks the days that have already come (and were absent or not marked) as Leave. */
    public RequestView approve(UUID requestId, Decision d) {
        LeaveRequest r = decidable(requestId);
        String note = LeaveRules.note(d == null ? null : d.note(), false);
        UUID me = scope.currentUserId();
        String myName = tracker.myName();
        r.decide(LeaveRequest.APPROVED, me, myName, note, LocalDateTime.now(AttendanceTracker.ZONE));
        requests.save(r);
        Student s = students.findById(r.getStudentId()).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        LocalDate today = tracker.today();
        int marked = 0;
        for (LocalDate day = r.getFromDate(); !day.isAfter(today) && !day.isAfter(r.getToDate()); day = day.plusDays(1)) {
            if (calendar != null && !calendar.day(s.getSchoolId(), day).open()) continue;
            final LocalDate d0 = day;
            Optional<StudentAttendance> found = marks.findByStudentIdAndAttendanceDate(s.getId(), day);
            if (found.isPresent() && found.get().getStatus() != AttendanceStatus.ABSENT) continue;
            StudentAttendance a = found.orElseGet(() -> new StudentAttendance(UUID.randomUUID(), s.getId(), d0, AttendanceStatus.LEAVE, null, null, null));
            tracker.apply(s.getSchoolId(), a, found.isEmpty(), new AttendanceRules.Mark(AttendanceStatus.LEAVE, r.getReason(), null, a.getRemarks()),
                "Leave approved", !AttendanceRules.withinWindow(day, today), me, myName);
            marks.save(a);
            marked++;
        }
        notifyParent(r, "Leave approved: " + name(s), "Leave for " + first(s) + " (" + span(r.getFromDate(), r.getToDate()) + ") was approved"
            + (myName == null ? "" : " by " + myName) + "." + (note == null ? "" : " “" + note + "”"));
        activityLog.recordByCurrentUser(r.getSchoolId(), "LEAVE_APPROVED", "STUDENT", r.getStudentId(),
            Map.of("from", r.getFromDate().toString(), "to", r.getToDate().toString(), "daysMarked", marked));
        return view(r, s, schoolDays(s.getSchoolId(), r.getFromDate(), r.getToDate()), today);
    }

    public RequestView decline(UUID requestId, Decision d) {
        LeaveRequest r = decidable(requestId);
        String note = LeaveRules.note(d == null ? null : d.note(), true);
        String myName = tracker.myName();
        r.decide(LeaveRequest.DECLINED, scope.currentUserId(), myName, note, LocalDateTime.now(AttendanceTracker.ZONE));
        requests.save(r);
        Student s = students.findById(r.getStudentId()).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        notifyParent(r, "Leave not approved: " + name(s), "Leave for " + first(s) + " (" + span(r.getFromDate(), r.getToDate()) + ") was not approved"
            + (myName == null ? "" : " by " + myName) + ": “" + note + "”. Please talk to the class teacher.");
        activityLog.recordByCurrentUser(r.getSchoolId(), "LEAVE_DECLINED", "STUDENT", r.getStudentId(), Map.of("from", r.getFromDate().toString()));
        return view(r, s, schoolDays(s.getSchoolId(), r.getFromDate(), r.getToDate()), tracker.today());
    }

    /** The doctor's note or letter: the parent who sent it, or staff of that class. */
    @Transactional(readOnly = true)
    public LeaveRequest attachmentOf(UUID requestId) {
        LeaveRequest r = find(requestId);
        boolean mine = Objects.equals(r.getParentUserId(), scope.currentUserId());
        if (!mine) {
            requireStaff();
            if (!scope.currentScope().canSeeClass(r.getClassId())) throw new AccessDeniedException("This class is not assigned to you");
        }
        if (r.getAttachmentRef() == null) throw new ResourceNotFoundException("No file with this request");
        return r;
    }

    /** For the register: open leave (pending or approved) of these children on the day. */
    @Transactional(readOnly = true)
    public Map<UUID, LeaveBrief> openOn(Collection<UUID> studentIds, LocalDate day) {
        if (studentIds.isEmpty()) return Map.of();
        Map<UUID, LeaveBrief> out = new HashMap<>();
        requests.openOn(studentIds, day).stream()
            .sorted(Comparator.comparing((LeaveRequest r) -> !LeaveRequest.APPROVED.equals(r.getStatus())))
            .forEach(r -> out.putIfAbsent(r.getStudentId(), new LeaveBrief(r.getId(), r.getStatus(), r.getReason(),
                AttendanceRules.reasonLabel(r.getReason()), r.getNote(), r.getFromDate(), r.getToDate(), r.getParentName(), r.getAttachmentRef() != null)));
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private LeaveRequest decidable(UUID requestId) {
        LeaveRequest r = find(requestId);
        requireStaff();
        if (!scope.currentScope().canSeeClass(r.getClassId())) throw new AccessDeniedException("This class is not assigned to you");
        if (!LeaveRequest.LEAVE.equals(r.getKind()) || !LeaveRequest.PENDING.equals(r.getStatus())) {
            throw new BusinessLogicException("This request has already been " + r.getStatus().toLowerCase(Locale.ROOT));
        }
        return r;
    }

    /** Class teachers and school leads (not the accountant or office staff); a parent's class access does not count. */
    private void requireStaff() {
        AccessScopeService.Scope sc = scope.currentScope();
        boolean staff = tracker.isLead() || sc.hasRole(UserRole.TEACHER);
        if (!staff) throw new AccessDeniedException("Only the class teacher or the principal can see leave requests");
    }

    private LeaveRequest find(UUID id) {
        LeaveRequest r = requests.findById(id).orElseThrow(() -> new ResourceNotFoundException("Leave request not found"));
        tenantGuard.assertSchoolAccessible(r.getSchoolId());
        return r;
    }

    private Student myChild(UUID studentId) {
        Student s = students.findById(studentId).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        AccessScopeService.Scope sc = scope.currentScope();
        if (!sc.isChildScoped() || !sc.studentIds().contains(studentId)) throw new AccessDeniedException("This child is not linked to your account");
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        return s;
    }

    private int schoolDays(UUID schoolId, LocalDate from, LocalDate to) {
        if (calendar == null) return (int) (java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1);
        Set<LocalDate> closed = calendar.closedDays(schoolId, from, to).keySet();
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (!closed.contains(d)) n++;
        return n;
    }

    private static void checkFileType(String dataUrl) {
        int comma = dataUrl.indexOf(',');
        String mime = dataUrl.startsWith("data:") && comma > 5 ? dataUrl.substring(5, comma).split(";")[0] : "";
        if (!FILE_TYPES.contains(mime)) throw new BusinessLogicException("Attach a photo (JPG, PNG) or a PDF");
    }

    private String store(UUID schoolId, Attachment a) {
        String dataUrl = a.dataUrl();
        checkFileType(dataUrl);
        if (files == null) throw new BusinessLogicException("File storage is not available");
        return files.storeDataUrl(schoolId, FILE_CATEGORY, dataUrl);
    }

    private void notifyTeachers(Student s, String title, String body) {
        if (s.getClassId() == null) return;
        teachers.findByClassId(s.getClassId()).stream().map(TeacherClassAssignment::getTeacherUserId).distinct()
            .forEach(t -> notifications.notify(new NotificationMessage(s.getSchoolId(), t, title, body, CATEGORY, LINK_STAFF)));
    }

    private void notifyParent(LeaveRequest r, String title, String body) {
        notifications.notify(new NotificationMessage(r.getSchoolId(), r.getParentUserId(), title, body, CATEGORY, LINK_PARENT));
    }

    private List<RequestView> views(List<LeaveRequest> list, LocalDate today) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Student> kids = students.findAllById(list.stream().map(LeaveRequest::getStudentId).collect(Collectors.toSet())).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        return list.stream().map(r -> view(r, kids.get(r.getStudentId()), schoolDays(r.getSchoolId(), r.getFromDate(), r.getToDate()), today)).toList();
    }

    private RequestView view(LeaveRequest r, Student s, int days, LocalDate today) {
        String className = r.getClassId() == null ? null : classes.findById(r.getClassId()).map(AcademicClass::getName).orElse(null);
        return new RequestView(r.getId(), r.getStudentId(), s == null ? "Student" : name(s), className, r.getParentName(), r.getKind(),
            r.getFromDate(), r.getToDate(), days, r.getReason(), AttendanceRules.reasonLabel(r.getReason()), r.getNote(),
            r.getAttachmentRef() != null, r.getAttachmentName(), r.getStatus(), r.getDecidedByName(), r.getDecidedAt(), r.getDecisionNote(),
            r.getCreatedAt(), canCancel(r, today));
    }

    static String span(LocalDate from, LocalDate to) {
        return from.equals(to) ? from.format(DAY) : from.format(DAY) + " – " + to.format(DAY);
    }

    private static String name(Student s) {
        return ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
    }

    private static String first(Student s) {
        return s.getFirstName() == null ? "the child" : s.getFirstName().trim();
    }

    private static String cleanName(String n) {
        String c = n == null ? "" : n.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        if (c.isEmpty()) c = "note";
        return c.length() > 120 ? c.substring(c.length() - 120) : c;
    }
}
