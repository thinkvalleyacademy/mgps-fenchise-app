package com.mgps.portal;

import com.mgps.access.AccessAdminService;
import com.mgps.access.AccessScopeService;
import com.mgps.examination.repository.ExamProgressReportRepository;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.examination.service.MarksService;
import com.mgps.fee.service.FeeService;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParentPortalServiceTest {

    @Mock private AccessScopeService accessScope;
    @Mock private AccessAdminService accessAdminService;
    @Mock private StudentRepository studentRepository;
    @Mock private StudentAttendanceRepository attendanceRepository;
    @Mock private FeeService feeService;
    @Mock private ExamProgressReportRepository progressReportRepository;
    @Mock private ExamRepository examRepository;
    @Mock private MarksService marksService;

    @InjectMocks
    private ParentPortalService service;

    private Student child;
    private Student otherChild;

    @BeforeEach
    void setUp() {
        UUID school = UUID.randomUUID();
        UUID classId = UUID.randomUUID();
        child = new Student(UUID.randomUUID(), school, "ADM-1", "Ira", "Sen", null, Gender.FEMALE, null, null, null,
            "P", "9", null, null, UUID.randomUUID(), classId, null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
        otherChild = new Student(UUID.randomUUID(), school, "ADM-2", "Kabir", "Das", null, Gender.MALE, null, null, null,
            "P", "9", null, null, UUID.randomUUID(), classId, null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
        when(accessScope.currentScope()).thenReturn(
            new AccessScopeService.Scope(false, UserRole.PARENT, Set.of(UserRole.PARENT), Set.of(classId), Set.of(child.getId())));
    }

    @Test
    void attendanceForOwnChildHasCountsAndPercent() {
        LocalDate d1 = LocalDate.of(2026, 11, 2);
        LocalDate d2 = LocalDate.of(2026, 11, 3);
        when(studentRepository.findById(child.getId())).thenReturn(Optional.of(child));
        when(attendanceRepository.findByStudentIdAndAttendanceDateBetween(any(), any(), any())).thenReturn(List.of(
            new StudentAttendance(UUID.randomUUID(), child.getId(), d2, AttendanceStatus.ABSENT, "fever", null, null),
            new StudentAttendance(UUID.randomUUID(), child.getId(), d1, AttendanceStatus.PRESENT, null, null, null)));

        ParentPortalService.PortalAttendance result = service.attendance(child.getId(), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

        assertThat(result.presentDays()).isEqualTo(1);
        assertThat(result.absentDays()).isEqualTo(1);
        assertThat(result.attendancePercent()).isEqualTo(50.0);
        assertThat(result.days()).extracting(ParentPortalService.PortalAttendanceDay::date).containsExactly(d1, d2);
    }

    @Test
    void cannotReadAnotherChildsFees() {
        when(studentRepository.findById(otherChild.getId())).thenReturn(Optional.of(otherChild));

        assertThatThrownBy(() -> service.fees(otherChild.getId())).isInstanceOf(AccessDeniedException.class);
        verify(feeService, never()).getStudentFees(any(), any());
    }
}
