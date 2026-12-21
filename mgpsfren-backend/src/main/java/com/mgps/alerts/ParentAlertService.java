package com.mgps.alerts;

import com.mgps.student.attendance.AttendanceRules;
import java.time.LocalDateTime;
import java.util.Collection;

import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.access.ParentStudentLink;
import com.mgps.access.ParentStudentLinkRepository;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sends automatic notices to the parents linked to a child (parent_student_links):
 * <ul>
 *   <li><b>Absence</b>: the child was marked absent today.</li>
 *   <li><b>Fee due soon</b>: a fee with a due date falls due within {@code dueSoonDays}.</li>
 *   <li><b>Fees pending</b>: the child has an outstanding balance; at most once per
 *       {@code reminderIntervalDays}.</li>
 * </ul>
 * Every notice goes through {@link NotificationService}, so it reaches the in-app inbox
 * today and any email/SMS channel added later. Each notice is recorded in
 * parent_alert_log first, so running the job twice never sends a duplicate.
 */
@Service
@Transactional
public class ParentAlertService {

    public static final String CATEGORY_ATTENDANCE = "ATTENDANCE";
    public static final String CATEGORY_FEES = "FEES";
    /** Where the parent acts on each alert in the app. */
    static final String LINK_FEES = "/my-child/fees";
    static final String LINK_ATTENDANCE = "/my-child/attendance";

    private static final Set<StudentStatus> CURRENT = EnumSet.of(StudentStatus.ADMITTED, StudentStatus.ACTIVE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    /** When the daily run sends absence notices (alerts.cron default, IST). */
    public static final java.time.LocalTime DAILY_RUN = java.time.LocalTime.of(11, 0);

    private final StudentRepository studentRepository;
    private final StudentAttendanceRepository attendanceRepository;
    private final ParentStudentLinkRepository linkRepository;
    private final ParentAlertLogRepository alertLogRepository;
    private final AcademicYearRepository academicYearRepository;
    private final FeeService feeService;
    private final NotificationService notificationService;
    private final ParentAlertProperties properties;

    public ParentAlertService(StudentRepository studentRepository, StudentAttendanceRepository attendanceRepository,
                              ParentStudentLinkRepository linkRepository, ParentAlertLogRepository alertLogRepository,
                              AcademicYearRepository academicYearRepository, FeeService feeService,
                              NotificationService notificationService, ParentAlertProperties properties) {
        this.studentRepository = studentRepository;
        this.attendanceRepository = attendanceRepository;
        this.linkRepository = linkRepository;
        this.alertLogRepository = alertLogRepository;
        this.academicYearRepository = academicYearRepository;
        this.feeService = feeService;
        this.notificationService = notificationService;
        this.properties = properties;
    }

    public record AlertRunResult(int absenceNotices, int feeDueSoonNotices, int feeReminderNotices,
                                 int childrenWithoutLinkedParent) {
    }

    /** Runs every enabled notice type for one school. Must run inside that school's database. */
    public AlertRunResult runForSchool(UUID schoolId, LocalDate today) {
        List<Student> students = studentRepository.findBySchoolIdAndStatusIn(schoolId, CURRENT);
        if (students.isEmpty()) {
            return new AlertRunResult(0, 0, 0, 0);
        }
        Map<UUID, Student> byId = students.stream().collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, Set<UUID>> parentsByStudent = linkRepository.findByStudentIdIn(byId.keySet()).stream()
            .collect(Collectors.groupingBy(ParentStudentLink::getStudentId,
                Collectors.mapping(ParentStudentLink::getParentUserId, Collectors.toCollection(LinkedHashSet::new))));

        Counter counter = new Counter();
        if (properties.absence()) {
            sendAbsenceNotices(schoolId, today, byId, parentsByStudent, counter);
        }
        if (properties.fees()) {
            sendFeeNotices(schoolId, today, byId, parentsByStudent, counter);
        }
        return new AlertRunResult(counter.absence, counter.dueSoon, counter.reminder, counter.unlinked.size());
    }

    private void sendAbsenceNotices(UUID schoolId, LocalDate today, Map<UUID, Student> students,
                                    Map<UUID, Set<UUID>> parents, Counter counter) {
        List<StudentAttendance> marks = attendanceRepository
            .findByStudentIdInAndAttendanceDate(students.keySet(), today);
        for (StudentAttendance mark : marks) {
            if (sendDayNotice(schoolId, today, students.get(mark.getStudentId()), mark, parents, counter)) {
                counter.absence++;
            }
        }
    }

    /** The absence (or late arrival) notice for one child's mark; false when not needed or already sent. */
    private boolean sendDayNotice(UUID schoolId, LocalDate day, Student child, StudentAttendance mark,
                                  Map<UUID, Set<UUID>> parents, Counter counter) {
        if (child == null) {
            return false;
        }
        String note = mark.getRemarks() != null && !mark.getRemarks().isBlank() ? " Teacher's note: " + mark.getRemarks().trim() + "." : "";
        if (mark.getStatus() == AttendanceStatus.ABSENT) {
            String reason = AttendanceRules.reasonLabel(mark.getAbsenceReason());
            String body = firstName(child) + " was marked absent today (" + day.format(DAY) + ")."
                + (reason != null && !"NOT_INFORMED".equals(mark.getAbsenceReason()) ? " Reason noted: " + reason + "." : "")
                + note + " If this is a mistake or your child is unwell, please let the school know.";
            return send(schoolId, "ABSENT:" + child.getId() + ":" + day, child, parents, "Absent today: " + fullName(child),
                body, CATEGORY_ATTENDANCE, LINK_ATTENDANCE, counter);
        }
        if (mark.getStatus() == AttendanceStatus.LATE) {
            String at = mark.getArrivedAt() == null ? "" : " at " + mark.getArrivedAt().format(TIME);
            String body = firstName(child) + " arrived late today (" + day.format(DAY) + ")" + at + "." + note;
            return send(schoolId, "LATE:" + child.getId() + ":" + day, child, parents, "Late today: " + fullName(child),
                body, CATEGORY_ATTENDANCE, LINK_ATTENDANCE, counter);
        }
        return false;
    }

    /**
     * Sends today's absence and late notices for these children straight away when the register is
     * saved after the daily run ({@link #DAILY_RUN}); before then the daily run sends them, which leaves
     * the teacher time to correct a wrong mark. Returns how many notices went out.
     */
    public int notifyNow(UUID schoolId, LocalDate day, Collection<UUID> studentIds, LocalDateTime now) {
        if (!properties.absence() || studentIds.isEmpty() || !day.equals(now.toLocalDate()) || now.toLocalTime().isBefore(DAILY_RUN)) {
            return 0;
        }
        Map<UUID, Student> byId = studentRepository.findAllById(studentIds).stream()
            .filter(s -> s.getStatus() == null || CURRENT.contains(s.getStatus()))
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, Set<UUID>> parents = linkRepository.findByStudentIdIn(byId.keySet()).stream()
            .collect(Collectors.groupingBy(ParentStudentLink::getStudentId,
                Collectors.mapping(ParentStudentLink::getParentUserId, Collectors.toCollection(LinkedHashSet::new))));
        Counter counter = new Counter();
        int sent = 0;
        for (StudentAttendance mark : attendanceRepository.findByStudentIdInAndAttendanceDate(byId.keySet(), day)) {
            if (sendDayNotice(schoolId, day, byId.get(mark.getStudentId()), mark, parents, counter)) sent++;
        }
        return sent;
    }

    /** Whether parents of this child have already had today's notice about this mark. */
    public boolean noticeSent(UUID studentId, LocalDate day, AttendanceStatus status) {
        String prefix = status == AttendanceStatus.ABSENT ? "ABSENT:" : status == AttendanceStatus.LATE ? "LATE:" : null;
        return prefix != null && alertLogRepository.existsById(prefix + studentId + ":" + day);
    }

    private void sendFeeNotices(UUID schoolId, LocalDate today, Map<UUID, Student> students,
                                Map<UUID, Set<UUID>> parents, Counter counter) {
        Optional<AcademicYear> year = academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId);
        if (year.isEmpty()) {
            return;
        }
        Map<UUID, List<StudentFeeDTO>> feesByStudent = feeService.getSchoolFeeLines(schoolId, year.get().getId()).stream()
            .filter(f -> students.containsKey(f.getStudentId()))
            .collect(Collectors.groupingBy(StudentFeeDTO::getStudentId));
        long bucket = today.toEpochDay() / properties.reminderInterval();
        LocalDate dueSoonLimit = today.plusDays(properties.dueSoon());

        feesByStudent.forEach((studentId, fees) -> {
            Student child = students.get(studentId);

            for (StudentFeeDTO fee : fees) {
                LocalDate due = fee.getDueDate();
                if (positive(fee.getOutstandingBalance()) && due != null && !due.isBefore(today) && !due.isAfter(dueSoonLimit)) {
                    String key = "FEE_DUE_SOON:" + fee.getId() + ":" + due;
                    String body = fee.getFeeCategoryName() + " fee of " + rupees(fee.getOutstandingBalance()) + " for "
                        + firstName(child) + " is due on " + due.format(DAY) + "."
                        + "\nOpen Fees in the app to see the details and how to pay.";
                    if (send(schoolId, key, child, parents, "Fee due " + (due.equals(today) ? "today" : "on " + due.format(DAY))
                            + ": " + rupees(fee.getOutstandingBalance()),
                        body, CATEGORY_FEES, LINK_FEES, counter)) {
                        counter.dueSoon++;
                    }
                }
            }

            List<StudentFeeDTO> overdue = fees.stream()
                .filter(f -> positive(f.getOutstandingBalance()))
                .filter(f -> f.getDueDate() == null || f.getDueDate().isBefore(today))
                .toList();
            if (!overdue.isEmpty()) {
                BigDecimal total = overdue.stream().map(StudentFeeDTO::getOutstandingBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
                String lines = overdue.stream()
                    .map(f -> "• " + f.getFeeCategoryName() + ": " + rupees(f.getOutstandingBalance())
                        + (f.getDueDate() != null ? ", was due " + f.getDueDate().format(DAY) : "")
                        + (positive(f.getFineAccrued()) ? " (includes late fine " + rupees(f.getFineAccrued()) + ")" : ""))
                    .collect(Collectors.joining("\n"));
                String key = "FEE_REMINDER:" + studentId + ":" + bucket;
                String body = "Fees pending for " + firstName(child) + ": " + rupees(total) + "\n" + lines
                    + "\nOpen Fees in the app to see the details and how to pay. Ignore this if you have paid in the last few days.";
                if (send(schoolId, key, child, parents, "Fees pending: " + rupees(total) + " for " + fullName(child), body, CATEGORY_FEES, LINK_FEES, counter)) {
                    counter.reminder++;
                }
            }
        });
    }

    /**
     * Sends one notice to every parent linked to the child, unless this key was already
     * sent. Returns true when it was sent now. Children with no linked parent are
     * counted so the admin can see who will never get notices.
     */
    private boolean send(UUID schoolId, String key, Student child, Map<UUID, Set<UUID>> parents,
                         String title, String body, String category, String link, Counter counter) {
        Set<UUID> recipients = parents.getOrDefault(child.getId(), Set.of());
        if (recipients.isEmpty()) {
            counter.unlinked.add(child.getId());
            return false;
        }
        if (alertLogRepository.existsById(key)) {
            return false;
        }
        alertLogRepository.save(new ParentAlertLog(key, schoolId, recipients.size()));
        for (UUID parentUserId : recipients) {
            notificationService.notify(new NotificationMessage(schoolId, parentUserId, title, body, category, link));
        }
        return true;
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static String rupees(BigDecimal amount) {
        NumberFormat format = NumberFormat.getNumberInstance(new Locale("en", "IN"));
        format.setMaximumFractionDigits(2);
        return "₹" + format.format(amount == null ? BigDecimal.ZERO : amount);
    }

    private static String firstName(Student s) {
        return s.getFirstName() != null ? s.getFirstName() : "Your child";
    }

    private static String fullName(Student s) {
        return (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim();
    }

    private static final class Counter {
        int absence;
        int dueSoon;
        int reminder;
        final Set<UUID> unlinked = new HashSet<>();
    }
}
