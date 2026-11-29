package com.mgps.student.service;

import com.mgps.academic.entity.AcademicSection;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.fee.service.FeeService;
import com.mgps.student.dto.StudentDtos.*;
import com.mgps.student.entity.*;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentDocumentRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClassAttendanceServiceTest {

    @Mock private StudentRepository studentRepository;
    @Mock private StudentDocumentRepository documentRepository;
    @Mock private StudentAttendanceRepository attendanceRepository;
    @Mock private AcademicYearRepository academicYearRepository;
    @Mock private AcademicClassRepository academicClassRepository;
    @Mock private AcademicSectionRepository academicSectionRepository;
    @Mock private FeeService feeService;
    @Mock private TenantGuard tenantGuard;

    @InjectMocks
    private StudentService studentService;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID classId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final LocalDate today = LocalDate.now();

    private Student aarav;
    private Student bela;
    private Student leftSchool;

    @BeforeEach
    void setUp() {
        aarav = student("Aarav", StudentStatus.ACTIVE);
        bela = student("Bela", StudentStatus.ADMITTED);
        leftSchool = student("Chirag", StudentStatus.TRANSFERRED);
    }

    @Test
    void registerListsCurrentStudentsWithTodaysMarksAndCounts() {
        when(studentRepository.findBySchoolIdAndClassId(schoolId, classId)).thenReturn(List.of(bela, leftSchool, aarav));
        when(academicSectionRepository.findAllById(any()))
            .thenReturn(List.of(new AcademicSection(sectionId, schoolId, classId, "A", 25, true, null, null)));
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today)))
            .thenReturn(List.of(new StudentAttendance(UUID.randomUUID(), aarav.getId(), today, AttendanceStatus.PRESENT, null, null, null)));

        ClassAttendanceSheet sheet = studentService.getClassAttendance(schoolId, classId, today);

        assertThat(sheet.getRows()).extracting(ClassAttendanceRow::getStudentName).containsExactly("Aarav Kumar", "Bela Kumar");
        assertThat(sheet.getRows().get(0).getStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(sheet.getRows().get(1).getStatus()).isNull();
        assertThat(sheet.getRows().get(0).getSectionName()).isEqualTo("A");
        assertThat(sheet.getPresentCount()).isEqualTo(1);
        assertThat(sheet.getUnmarkedCount()).isEqualTo(1);
        verify(tenantGuard).assertSchoolAccessible(schoolId);
    }

    @Test
    void markingClassCreatesNewRecordsAndOverwritesExistingOnes() {
        StudentAttendance earlier = new StudentAttendance(UUID.randomUUID(), aarav.getId(), today, AttendanceStatus.ABSENT, "late", null, null);
        when(studentRepository.findBySchoolIdAndClassId(schoolId, classId)).thenReturn(List.of(aarav, bela));
        when(attendanceRepository.findByStudentIdInAndAttendanceDate(anyCollection(), eq(today))).thenReturn(List.of(earlier));

        ClassAttendanceRequest request = request(
            entry(aarav.getId(), AttendanceStatus.PRESENT),
            entry(bela.getId(), AttendanceStatus.LEAVE));

        studentService.markClassAttendance(request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StudentAttendance>> saved = ArgumentCaptor.forClass(List.class);
        verify(attendanceRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2);
        assertThat(saved.getValue().get(0)).isSameAs(earlier);
        assertThat(earlier.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(saved.getValue().get(1).getStudentId()).isEqualTo(bela.getId());
        assertThat(saved.getValue().get(1).getStatus()).isEqualTo(AttendanceStatus.LEAVE);
    }

    @Test
    void rejectsStudentFromAnotherClass() {
        when(studentRepository.findBySchoolIdAndClassId(schoolId, classId)).thenReturn(List.of(aarav));

        ClassAttendanceRequest request = request(entry(UUID.randomUUID(), AttendanceStatus.PRESENT));

        assertThatThrownBy(() -> studentService.markClassAttendance(request))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("not in this class");
        verify(attendanceRepository, never()).saveAll(any());
    }

    @Test
    void rejectsFutureDate() {
        ClassAttendanceRequest request = request(entry(aarav.getId(), AttendanceStatus.PRESENT));
        request.setAttendanceDate(today.plusDays(1));

        assertThatThrownBy(() -> studentService.markClassAttendance(request))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("future");
    }

    @Test
    void rejectsOtherSchoolBeforeTouchingData() {
        doThrow(new AccessDeniedException("Not permitted")).when(tenantGuard).assertSchoolAccessible(schoolId);

        assertThatThrownBy(() -> studentService.markClassAttendance(request(entry(aarav.getId(), AttendanceStatus.PRESENT))))
            .isInstanceOf(AccessDeniedException.class);
        verify(studentRepository, never()).findBySchoolIdAndClassId(any(), any());
    }

    @Test
    void teacherCannotOpenRegisterOfUnassignedClass() {
        com.mgps.access.AccessScopeService scope = org.mockito.Mockito.mock(com.mgps.access.AccessScopeService.class);
        doThrow(new AccessDeniedException("This class is not assigned to you")).when(scope).assertClassAccessible(classId);
        org.springframework.test.util.ReflectionTestUtils.setField(studentService, "accessScope", scope);

        assertThatThrownBy(() -> studentService.getClassAttendance(schoolId, classId, today))
            .isInstanceOf(AccessDeniedException.class);
        verify(studentRepository, never()).findBySchoolIdAndClassId(any(), any());
    }

    private Student student(String firstName, StudentStatus status) {
        return new Student(UUID.randomUUID(), schoolId, "ADM-" + firstName, firstName, "Kumar", null, Gender.MALE,
            null, null, null, "Parent", "9999999999", null, null,
            UUID.randomUUID(), classId, sectionId, today, null, status, null, null);
    }

    private ClassAttendanceRequest request(ClassAttendanceEntry... entries) {
        ClassAttendanceRequest request = new ClassAttendanceRequest();
        request.setSchoolId(schoolId);
        request.setClassId(classId);
        request.setAttendanceDate(today);
        request.setEntries(List.of(entries));
        return request;
    }

    private ClassAttendanceEntry entry(UUID studentId, AttendanceStatus status) {
        ClassAttendanceEntry entry = new ClassAttendanceEntry();
        entry.setStudentId(studentId);
        entry.setStatus(status);
        return entry;
    }
}
