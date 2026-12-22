package com.mgps.portal;

import com.mgps.access.AccessAdminService;
import com.mgps.access.AccessDtos.ChildRef;
import com.mgps.access.AccessScopeService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.examination.dto.ExamDtos.StudentResultResponse;
import com.mgps.examination.entity.Exam;
import com.mgps.examination.entity.ExamProgressReport;
import com.mgps.examination.repository.ExamProgressReportRepository;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.examination.service.MarksService;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only views a parent needs for their own children: attendance, fees,
 * progress reports with marks. Every call checks the child is linked to the caller.
 */
@Service
@Transactional(readOnly = true)
public class ParentPortalService {

    private static final int MAX_ATTENDANCE_DAYS = 366;

    private final AccessScopeService accessScope;
    private final AccessAdminService accessAdminService;
    private final StudentRepository studentRepository;
    private final StudentAttendanceRepository attendanceRepository;
    private final FeeService feeService;
    private final ExamProgressReportRepository progressReportRepository;
    private final ExamRepository examRepository;
    private final MarksService marksService;

    /** Holiday/term calendar; optional so plain unit tests can build the service without it. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.calendar.SchoolCalendarService calendar;

    /** Per-subject marks; optional so plain unit tests can build the service without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.examination.repository.ExamMarkRepository markRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.examination.repository.ExamScheduleRepository scheduleRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.academic.repository.AcademicSubjectRepository subjectRepository;

    public void setCalendar(com.mgps.calendar.SchoolCalendarService calendar) {
        this.calendar = calendar;
    }

    public ParentPortalService(AccessScopeService accessScope, AccessAdminService accessAdminService,
                               StudentRepository studentRepository, StudentAttendanceRepository attendanceRepository,
                               FeeService feeService, ExamProgressReportRepository progressReportRepository,
                               ExamRepository examRepository, MarksService marksService) {
        this.accessScope = accessScope;
        this.accessAdminService = accessAdminService;
        this.studentRepository = studentRepository;
        this.attendanceRepository = attendanceRepository;
        this.feeService = feeService;
        this.progressReportRepository = progressReportRepository;
        this.examRepository = examRepository;
        this.marksService = marksService;
    }

    public List<ChildRef> myChildren() {
        return accessAdminService.getMyAccess().children();
    }

    public PortalAttendance attendance(UUID studentId, LocalDate from, LocalDate to) {
        requireMyChild(studentId);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        if (start.isAfter(end)) {
            throw new BusinessLogicException("from must be on or before to");
        }
        if (start.plusDays(MAX_ATTENDANCE_DAYS).isBefore(end)) {
            throw new BusinessLogicException("Ask for at most one year at a time");
        }
        List<StudentAttendance> records = attendanceRepository.findByStudentIdAndAttendanceDateBetween(studentId, start, end);
        List<PortalAttendanceDay> days = records.stream()
            .sorted(Comparator.comparing(StudentAttendance::getAttendanceDate))
            .map(r -> new PortalAttendanceDay(r.getAttendanceDate(), r.getStatus(), r.getRemarks(),
                com.mgps.student.attendance.AttendanceRules.reasonLabel(r.getAbsenceReason()), r.getArrivedAt()))
            .collect(Collectors.toList());
        long present = records.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count();
        long absent = records.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count();
        long leave = records.stream().filter(r -> r.getStatus() == AttendanceStatus.LEAVE).count();
        long late = records.stream().filter(r -> r.getStatus() == AttendanceStatus.LATE).count();
        long halfDay = records.stream().filter(r -> r.getStatus() == AttendanceStatus.HALF_DAY).count();
        double percent = com.mgps.student.attendance.AttendanceRules.percent(records.stream().map(StudentAttendance::getStatus).toList());
        UUID schoolId = studentRepository.findById(studentId).map(com.mgps.student.entity.Student::getSchoolId).orElse(null);
        List<PortalClosedDay> closed = calendar == null || schoolId == null ? List.of()
            // Closed days are known ahead, so cover the rest of the month even when attendance stops at today.
            : calendar.closedDays(schoolId, start, end.withDayOfMonth(end.lengthOfMonth())).values().stream()
                .map(d -> new PortalClosedDay(d.date(), d.reason(), d.kind() == null ? "WEEKLY_OFF" : d.kind().name()))
                .toList();
        return new PortalAttendance(start, end, (int) present, (int) absent, (int) leave, (int) late, (int) halfDay, percent, days, closed);
    }

    public List<StudentFeeDTO> fees(UUID studentId) {
        requireMyChild(studentId);
        return feeService.getStudentFees(studentId, null);
    }

    /**
     * Every assessment with something for this child: a written progress report, or marks in a
     * completed exam (term history, newest first), with the marks per subject.
     * Marks in an exam still being run stay with the teacher until it is completed.
     */
    public List<PortalProgress> progress(UUID studentId) {
        requireMyChild(studentId);
        List<ExamProgressReport> reports = progressReportRepository.findByStudentId(studentId);
        Map<UUID, ExamProgressReport> reportByExam = reports.stream()
            .collect(Collectors.toMap(ExamProgressReport::getExamId, Function.identity(), (a, b) -> a));
        List<com.mgps.examination.entity.ExamMark> myMarks = markRepository == null ? List.of() : markRepository.findByStudentId(studentId);
        java.util.Set<UUID> examIds = new java.util.HashSet<>(reportByExam.keySet());
        myMarks.forEach(m -> examIds.add(m.getExamId()));
        Map<UUID, Exam> exams = examRepository.findAllById(examIds).stream()
            .collect(Collectors.toMap(Exam::getId, Function.identity()));

        Map<UUID, String> subjectNames = new java.util.HashMap<>();
        if (subjectRepository != null) {
            subjectRepository.findAllById(myMarks.stream().map(com.mgps.examination.entity.ExamMark::getSubjectId)
                    .filter(java.util.Objects::nonNull).collect(Collectors.toSet()))
                .forEach(sub -> subjectNames.put(sub.getId(), sub.getName()));
        }
        Map<UUID, com.mgps.examination.entity.ExamSchedule> schedules = new java.util.HashMap<>();
        if (scheduleRepository != null) {
            scheduleRepository.findAllById(myMarks.stream().map(com.mgps.examination.entity.ExamMark::getExamScheduleId)
                    .filter(java.util.Objects::nonNull).collect(Collectors.toSet()))
                .forEach(sc -> schedules.put(sc.getId(), sc));
        }

        List<PortalProgress> result = new ArrayList<>();
        for (Exam exam : exams.values()) {
            ExamProgressReport report = reportByExam.get(exam.getId());
            boolean completed = exam.getStatus() == com.mgps.examination.entity.ExamStatus.COMPLETED;
            if (report == null && !completed) {
                continue;
            }
            List<PortalSubjectMark> subjects = new ArrayList<>();
            if (completed) {
                for (com.mgps.examination.entity.ExamMark m : myMarks) {
                    if (!exam.getId().equals(m.getExamId())) continue;
                    com.mgps.examination.entity.ExamSchedule sc = schedules.get(m.getExamScheduleId());
                    subjects.add(new PortalSubjectMark(subjectNames.getOrDefault(m.getSubjectId(), "Subject"),
                        m.isAbsent() ? null : m.getMarksObtained(), sc != null ? sc.getMaxMarks() : null, m.isAbsent(), m.getRemarks()));
                }
                subjects.sort(Comparator.comparing(PortalSubjectMark::subject));
            }
            StudentResultResponse marks = null;
            if (completed) {
                try {
                    marks = marksService.getExamResult(exam.getId(), studentId);
                } catch (AccessDeniedException e) {
                    // An exam from a class the child has since left: show the subjects without a total.
                }
            }
            boolean hasMarks = marks != null && marks.getTotalMaxMarks() != null && marks.getTotalMaxMarks().signum() > 0;
            result.add(new PortalProgress(
                exam.getId(), exam.getName(), exam.getStartDate(),
                report != null ? report.getOverallRemarks() : null,
                report != null ? report.getRatings().stream().map(r -> new PortalRating(r.getSkillArea(), r.getRating())).collect(Collectors.toList()) : List.of(),
                hasMarks ? marks.getTotalMarksObtained() : null,
                hasMarks ? marks.getTotalMaxMarks() : null,
                hasMarks ? marks.getGrade() : null,
                exam.getExamType() == null ? null : exam.getExamType().toString(),
                hasMarks ? marks.getPercentage() : null,
                subjects));
        }
        result.sort(Comparator.comparing(PortalProgress::examDate, Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    private Student requireMyChild(UUID studentId) {
        Student student = studentRepository.findById(studentId)
            .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.isChildScoped() || !scope.studentIds().contains(studentId)) {
            throw new AccessDeniedException("This child is not linked to your account");
        }
        return student;
    }

    public record PortalAttendanceDay(LocalDate date, AttendanceStatus status, String remarks, String reason, java.time.LocalTime arrivedAt) {
    }

    public record PortalAttendance(LocalDate from, LocalDate to, int presentDays, int absentDays, int leaveDays,
                                   int lateDays, int halfDays, double attendancePercent, List<PortalAttendanceDay> days,
                                   List<PortalClosedDay> closedDays) {
    }

    /** A day the school was closed (no attendance expected): kind is WEEKLY_OFF, HOLIDAY or BREAK. */
    public record PortalClosedDay(LocalDate date, String reason, String kind) {
    }

    public record PortalRating(String skillArea, String rating) {
    }

    public record PortalProgress(UUID examId, String examName, LocalDate examDate, String overallRemarks,
                                 List<PortalRating> ratings, java.math.BigDecimal marksObtained,
                                 java.math.BigDecimal maxMarks, String grade, String examType,
                                 java.math.BigDecimal percentage, List<PortalSubjectMark> subjects) {
        public PortalProgress(UUID examId, String examName, LocalDate examDate, String overallRemarks,
                              List<PortalRating> ratings, java.math.BigDecimal marksObtained,
                              java.math.BigDecimal maxMarks, String grade) {
            this(examId, examName, examDate, overallRemarks, ratings, marksObtained, maxMarks, grade, null, null, List.of());
        }
    }

    public record PortalSubjectMark(String subject, java.math.BigDecimal marks, java.math.BigDecimal maxMarks, boolean absent, String remarks) {
    }
}
