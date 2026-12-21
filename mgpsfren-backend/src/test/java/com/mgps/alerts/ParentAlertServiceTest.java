package com.mgps.alerts;

import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.access.ParentStudentLink;
import com.mgps.access.ParentStudentLinkRepository;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.student.entity.*;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ParentAlertServiceTest {

    @Mock private StudentRepository studentRepository;
    @Mock private StudentAttendanceRepository attendanceRepository;
    @Mock private ParentStudentLinkRepository linkRepository;
    @Mock private ParentAlertLogRepository alertLogRepository;
    @Mock private AcademicYearRepository academicYearRepository;
    @Mock private FeeService feeService;
    @Mock private NotificationService notificationService;

    private ParentAlertService service;

    private final UUID schoolId = UUID.randomUUID();
    private final LocalDate today = LocalDate.of(2026, 12, 1);
    private final UUID mother = UUID.randomUUID();
    private final UUID father = UUID.randomUUID();
    private Student asha;
    private Student dev;
    private final Set<String> sentKeys = new HashSet<>();

    @BeforeEach
    void setUp() {
        service = new ParentAlertService(studentRepository, attendanceRepository, linkRepository, alertLogRepository,
            academicYearRepository, feeService, notificationService, new ParentAlertProperties(null, null, null, null));
        asha = student("Asha");
        dev = student("Dev");
        lenient().when(studentRepository.findBySchoolIdAndStatusIn(eq(schoolId), anyCollection())).thenReturn(List.of(asha, dev));
        lenient().when(linkRepository.findByStudentIdIn(anyCollection())).thenReturn(List.of(
            new ParentStudentLink(UUID.randomUUID(), mother, asha.getId(), "MOTHER"),
            new ParentStudentLink(UUID.randomUUID(), father, asha.getId(), "FATHER")));
        lenient().when(alertLogRepository.existsById(anyString())).thenAnswer(inv -> sentKeys.contains(inv.<String>getArgument(0)));
        lenient().when(alertLogRepository.save(any())).thenAnswer(inv -> {
            sentKeys.add(inv.<ParentAlertLog>getArgument(0).getAlertKey());
            return inv.getArgument(0);
        });
    }

    @Test
    void absentChildNotifiesEveryLinkedParentOnceEvenIfRunTwice() {
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today))).thenReturn(List.of(
            new StudentAttendance(UUID.randomUUID(), asha.getId(), today, AttendanceStatus.ABSENT, "fever", null, null),
            new StudentAttendance(UUID.randomUUID(), dev.getId(), today, AttendanceStatus.PRESENT, null, null, null)));

        ParentAlertService.AlertRunResult first = service.runForSchool(schoolId, today);
        ParentAlertService.AlertRunResult second = service.runForSchool(schoolId, today);

        assertThat(first.absenceNotices()).isEqualTo(1);
        assertThat(second.absenceNotices()).isZero();
        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService, times(2)).notify(sent.capture());
        assertThat(sent.getAllValues()).extracting(NotificationMessage::recipientUserId).containsExactlyInAnyOrder(mother, father);
        assertThat(sent.getValue().body()).contains("Asha was marked absent").contains("fever");
        assertThat(sent.getValue().category()).isEqualTo(ParentAlertService.CATEGORY_ATTENDANCE);
    }

    @Test
    void feeDueSoonAndPendingRemindersAreSentAndDeduplicated() {
        AcademicYear year = new AcademicYear();
        year.setId(UUID.randomUUID());
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.of(year));
        when(feeService.getSchoolFeeLines(schoolId, year.getId())).thenReturn(List.of(
            fee(asha, "Annual", "3000", "0", today.plusDays(2)),
            fee(asha, "Tuition", "2200", "200", today.minusDays(10)),
            fee(asha, "Transport", "0", "0", today.minusDays(10))));
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), any())).thenReturn(List.of());

        ParentAlertService.AlertRunResult first = service.runForSchool(schoolId, today);
        ParentAlertService.AlertRunResult nextDay = service.runForSchool(schoolId, today.plusDays(1));

        assertThat(first.feeDueSoonNotices()).isEqualTo(1);
        assertThat(first.feeReminderNotices()).isEqualTo(1);
        assertThat(nextDay.feeDueSoonNotices()).isZero();
        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService, times(4)).notify(sent.capture());
        NotificationMessage reminder = sent.getAllValues().stream()
            .filter(m -> m.title().startsWith("Fees pending")).findFirst().orElseThrow();
        assertThat(reminder.body()).contains("Tuition").contains("₹2,200").contains("late fine ₹200").doesNotContain("Transport");
    }

    @Test
    void childWithoutLinkedParentIsCountedNotNotified() {
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today))).thenReturn(List.of(
            new StudentAttendance(UUID.randomUUID(), dev.getId(), today, AttendanceStatus.ABSENT, null, null, null)));
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.empty());

        ParentAlertService.AlertRunResult result = service.runForSchool(schoolId, today);

        assertThat(result.absenceNotices()).isZero();
        assertThat(result.childrenWithoutLinkedParent()).isEqualTo(1);
        verifyNoInteractions(notificationService);
    }

    @Test
    void disabledNoticeTypesAreSkipped() {
        service = new ParentAlertService(studentRepository, attendanceRepository, linkRepository, alertLogRepository,
            academicYearRepository, feeService, notificationService, new ParentAlertProperties(false, false, null, null));

        assertThat(service.runForSchool(schoolId, today).absenceNotices()).isZero();
        verifyNoInteractions(attendanceRepository, feeService, notificationService);
    }

    @Test
    void lateArrivalAndAbsenceReasonAreInTheNotice() {
        StudentAttendance late = new StudentAttendance(UUID.randomUUID(), asha.getId(), today, AttendanceStatus.LATE, null, null, null);
        late.setArrivedAt(java.time.LocalTime.of(9, 25));
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today))).thenReturn(List.of(late));
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.empty());

        assertThat(service.runForSchool(schoolId, today).absenceNotices()).isEqualTo(1);
        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService, times(2)).notify(sent.capture());
        assertThat(sent.getValue().title()).startsWith("Late today");
        assertThat(sent.getValue().body()).contains("Asha arrived late").contains("9:25 AM");
        assertThat(service.noticeSent(asha.getId(), today, AttendanceStatus.LATE)).isTrue();
        assertThat(service.noticeSent(asha.getId(), today, AttendanceStatus.ABSENT)).isFalse();
    }

    @Test
    void savingAfterTheDailyRunSendsStraightAwayButNotBefore() {
        StudentAttendance absent = new StudentAttendance(UUID.randomUUID(), asha.getId(), today, AttendanceStatus.ABSENT, null, null, null);
        absent.setAbsenceReason("SICK");
        lenient().when(studentRepository.findAllById(anyCollection())).thenReturn(List.of(asha));
        lenient().when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today))).thenReturn(List.of(absent));

        assertThat(service.notifyNow(schoolId, today, List.of(asha.getId()), today.atTime(9, 30))).isZero();
        verifyNoInteractions(notificationService);
        assertThat(service.notifyNow(schoolId, today.minusDays(1), List.of(asha.getId()), today.atTime(12, 0))).isZero();

        assertThat(service.notifyNow(schoolId, today, List.of(asha.getId()), today.atTime(11, 30))).isEqualTo(1);
        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService, times(2)).notify(sent.capture());
        assertThat(sent.getValue().body()).contains("Reason noted: Unwell");
        // The daily run the next morning (or a second save) does not send it again.
        assertThat(service.notifyNow(schoolId, today, List.of(asha.getId()), today.atTime(15, 0))).isZero();
    }

    private Student student(String firstName) {
        return new Student(UUID.randomUUID(), schoolId, "ADM-" + firstName, firstName, "Rao", null, Gender.FEMALE,
            null, null, null, "Parent", "9000000000", null, null,
            UUID.randomUUID(), UUID.randomUUID(), null, today, null, StudentStatus.ACTIVE, null, null);
    }

    private StudentFeeDTO fee(Student s, String category, String outstanding, String fine, LocalDate due) {
        StudentFeeDTO dto = new StudentFeeDTO();
        dto.setId(UUID.randomUUID());
        dto.setStudentId(s.getId());
        dto.setFeeCategoryName(category);
        dto.setOutstandingBalance(new BigDecimal(outstanding));
        dto.setFineAccrued(new BigDecimal(fine));
        dto.setDueDate(due);
        return dto;
    }
}
