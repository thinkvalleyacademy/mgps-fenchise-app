package com.mgps.report;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.report.ReportDtos.*;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.service.DatabaseProvisioningService;
import com.mgps.student.entity.*;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantContext;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock private FeeService feeService;
    @Mock private StudentRepository studentRepository;
    @Mock private StudentAttendanceRepository attendanceRepository;
    @Mock private AcademicClassRepository classRepository;
    @Mock private AcademicYearRepository academicYearRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private TenantExecutionService tenantExecution;
    @Mock private TenantGuard tenantGuard;
    @Mock private DatabaseProvisioningService databaseProvisioning;

    @InjectMocks
    private ReportService reportService;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID nursery = UUID.randomUUID();
    private final UUID lkg = UUID.randomUUID();
    private final LocalDate today = LocalDate.now();

    private Student asha;
    private Student dev;
    private AcademicYear year;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    /** Signs in as a school office user, who may see individual children. */
    private static void signInWith(String... authorities) {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("office@example.com", null,
                java.util.Arrays.stream(authorities)
                    .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new).toList()));
    }

    @BeforeEach
    void setUp() {
        TenantContext.setTenant(schoolId.toString());
        signInWith("FEE_MANAGE", "PERSONAL_DATA_VIEW");
        asha = student("Asha", nursery);
        dev = student("Dev", lkg);
        year = new AcademicYear();
        year.setId(UUID.randomUUID());
        year.setSchoolId(schoolId);
        year.setName("2026-27");
        lenient().when(classRepository.findBySchoolId(schoolId)).thenReturn(List.of(
            klass(nursery, "Nursery"), klass(lkg, "LKG")));
    }

    @Test
    void feeReportIncludesFinesInOutstandingAndListsLargestDuesFirst() {
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.of(year));
        when(feeService.getSchoolFeeLines(schoolId, year.getId())).thenReturn(List.of(
            fee(asha, "5000", "3000", "0", "200", "2200", today.minusDays(20)),
            fee(asha, "1000", "1000", "0", "0", "0", today.minusDays(40)),
            fee(dev, "6000", "1000", "500", "0", "4500", today.minusDays(5))));
        when(studentRepository.findAllById(any())).thenReturn(List.of(asha, dev));

        FeeReport report = reportService.feeReport(schoolId, null);

        assertThat(report.academicYearName()).isEqualTo("2026-27");
        assertThat(report.expected()).isEqualByComparingTo("12000");
        assertThat(report.collected()).isEqualByComparingTo("5000");
        assertThat(report.fines()).isEqualByComparingTo("200");
        assertThat(report.outstanding()).isEqualByComparingTo("6700");
        assertThat(report.dues()).extracting(FeeDueRow::studentName).containsExactly("Dev Sharma", "Asha Sharma");
        assertThat(report.dues().get(1).oldestDueDate()).isEqualTo(today.minusDays(20));
        // Phones leave the server masked; the full number is revealed one child at a time.
        assertThat(report.dues().get(1).parentPhone()).isEqualTo("••••••0000");
        assertThat(report.individualsHidden()).isFalse();
        assertThat(report.classes()).extracting(ClassFeeRow::className).containsExactly("LKG", "Nursery");
        verify(tenantGuard).assertSchoolAccessible(schoolId);
    }

    @Test
    void feeReportRejectsYearOfAnotherSchool() {
        AcademicYear other = new AcademicYear();
        other.setId(UUID.randomUUID());
        other.setSchoolId(UUID.randomUUID());
        when(academicYearRepository.findById(other.getId())).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> reportService.feeReport(schoolId, other.getId()))
            .isInstanceOf(BusinessLogicException.class);
        verifyNoInteractions(feeService);
    }

    @Test
    void attendanceReportComputesClassPercentAndLowAttendanceList() {
        when(studentRepository.findBySchoolIdAndStatusIn(eq(schoolId), anyCollection())).thenReturn(List.of(asha, dev));
        LocalDate d1 = today.minusDays(2);
        LocalDate d2 = today.minusDays(1);
        when(attendanceRepository.findByStudentIdInAndAttendanceDateBetween(anyCollection(), any(), any())).thenReturn(List.of(
            mark(asha, d1, AttendanceStatus.PRESENT), mark(asha, d2, AttendanceStatus.PRESENT),
            mark(dev, d1, AttendanceStatus.ABSENT), mark(dev, d2, AttendanceStatus.PRESENT)));

        AttendanceReport report = reportService.attendanceReport(schoolId, today.minusDays(7), today, 80);

        assertThat(report.overallPercent()).isEqualTo(75.0);
        assertThat(report.classes()).extracting(ClassAttendanceSummary::className).containsExactly("LKG", "Nursery");
        assertThat(report.classes().get(0).attendancePercent()).isEqualTo(50.0);
        assertThat(report.classes().get(1).daysMarked()).isEqualTo(2);
        assertThat(report.lowAttendance()).extracting(StudentAttendanceSummary::studentName).containsExactly("Dev Sharma");
        assertThat(report.lowAttendanceCount()).isEqualTo(1);
    }

    @Test
    void withoutPersonalDataPermissionReportsKeepTotalsButHideChildren() {
        signInWith("FEE_MANAGE", "ATTENDANCE_VIEW");
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.of(year));
        when(feeService.getSchoolFeeLines(schoolId, year.getId())).thenReturn(List.of(
            fee(asha, "5000", "3000", "0", "200", "2200", today.minusDays(20))));
        when(studentRepository.findAllById(any())).thenReturn(List.of(asha));
        when(studentRepository.findBySchoolIdAndStatusIn(eq(schoolId), anyCollection())).thenReturn(List.of(asha));
        when(attendanceRepository.findByStudentIdInAndAttendanceDateBetween(anyCollection(), any(), any())).thenReturn(List.of(
            mark(asha, today.minusDays(1), AttendanceStatus.ABSENT)));

        FeeReport fees = reportService.feeReport(schoolId, null);
        assertThat(fees.individualsHidden()).isTrue();
        assertThat(fees.dues()).isEmpty();
        assertThat(fees.studentsWithDues()).isEqualTo(1);
        assertThat(fees.outstanding()).isEqualByComparingTo("2200");

        AttendanceReport attendance = reportService.attendanceReport(schoolId, today.minusDays(7), today, 80);
        assertThat(attendance.individualsHidden()).isTrue();
        assertThat(attendance.lowAttendance()).isEmpty();
        assertThat(attendance.lowAttendanceCount()).isEqualTo(1);
    }

    @Test
    void attendanceReportRejectsReversedOrOverlongRange() {
        assertThatThrownBy(() -> reportService.attendanceReport(schoolId, today, today.minusDays(1), null))
            .isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> reportService.attendanceReport(schoolId, today.minusYears(2), today, null))
            .isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void reportsCheckTenantBeforeReadingData() {
        doThrow(new AccessDeniedException("no")).when(tenantGuard).assertSchoolAccessible(schoolId);

        assertThatThrownBy(() -> reportService.attendanceReport(schoolId, null, null, null))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reportService.feeReport(schoolId, null))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(studentRepository, feeService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void franchiseReportKeepsGoingWhenOneSchoolFails() {
        School good = School.builder().id(schoolId).name("Alpha").city("Pune").databaseName("db_alpha").build();
        School broken = School.builder().id(UUID.randomUUID()).name("Beta").databaseName("db_beta").build();
        School orphan = School.builder().id(UUID.randomUUID()).name("Gamma").databaseName("db_gone").build();
        when(tenantExecution.inMaster(any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
        when(schoolRepository.findAllWithSubscriptionPlan()).thenReturn(List.of(broken, good, orphan));
        when(databaseProvisioning.databaseExists(anyString())).thenAnswer(inv -> !"db_gone".equals(inv.getArgument(0)));
        when(tenantExecution.inTenant(eq(good), any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
        when(tenantExecution.inTenant(eq(broken), any(Supplier.class))).thenThrow(new IllegalStateException("db down"));
        when(studentRepository.findBySchoolIdAndStatusIn(eq(schoolId), anyCollection())).thenReturn(List.of(asha));
        when(academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)).thenReturn(Optional.of(year));
        when(feeService.getSchoolFeeLines(schoolId, year.getId())).thenReturn(List.of(
            fee(asha, "5000", "3000", "0", "0", "2000", null)));
        when(attendanceRepository.findByStudentIdInAndAttendanceDateBetween(anyCollection(), any(), any()))
            .thenReturn(List.of(mark(asha, today, AttendanceStatus.PRESENT)));

        FranchiseReport report = reportService.franchiseReport();

        assertThat(report.rows()).extracting(FranchiseSchoolRow::schoolName).containsExactly("Alpha", "Beta", "Gamma");
        // A school with no database is reported without ever trying to connect to it.
        assertThat(report.rows().get(2).error()).isEqualTo("School database not found");
        verify(tenantExecution, never()).inTenant(eq(orphan), any(Supplier.class));
        assertThat(report.rows().get(0).feeOutstanding()).isEqualByComparingTo("2000");
        assertThat(report.rows().get(0).attendancePercent30d()).isEqualTo(100.0);
        assertThat(report.rows().get(1).error()).isNotNull();
        assertThat(report.activeStudents()).isEqualTo(1);
        assertThat(report.feeCollected()).isEqualByComparingTo("3000");
    }

    @Test
    @SuppressWarnings("unchecked")
    void superAdminWithoutTenantReadsInsideTheSchoolDatabase() {
        TenantContext.clear();
        School school = School.builder().id(schoolId).name("Alpha").build();
        when(tenantExecution.inMaster(any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(tenantExecution.inTenant(eq(school), any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
        when(studentRepository.findBySchoolIdAndStatusIn(eq(schoolId), anyCollection())).thenReturn(List.of());

        AttendanceReport report = reportService.attendanceReport(schoolId, null, null, null);

        assertThat(report.classes()).isEmpty();
        verify(tenantExecution).inTenant(eq(school), any(Supplier.class));
    }

    private Student student(String firstName, UUID classId) {
        return new Student(UUID.randomUUID(), schoolId, "ADM-" + firstName, firstName, "Sharma", null, Gender.FEMALE,
            null, null, null, "Parent", "9000000000", null, null,
            UUID.randomUUID(), classId, null, today, null, StudentStatus.ACTIVE, null, null);
    }

    private AcademicClass klass(UUID id, String name) {
        AcademicClass c = new AcademicClass();
        c.setId(id);
        c.setSchoolId(schoolId);
        c.setName(name);
        return c;
    }

    private StudentFeeDTO fee(Student s, String due, String paid, String discount, String fine, String outstanding, LocalDate dueDate) {
        StudentFeeDTO dto = new StudentFeeDTO();
        dto.setId(UUID.randomUUID());
        dto.setStudentId(s.getId());
        dto.setStudentName(s.getFirstName());
        dto.setTotalDueTillDate(new BigDecimal(due));
        dto.setAmountPaid(new BigDecimal(paid));
        dto.setDiscountAmount(new BigDecimal(discount));
        dto.setFineAccrued(new BigDecimal(fine));
        dto.setOutstandingBalance(new BigDecimal(outstanding));
        dto.setDueDate(dueDate);
        return dto;
    }

    private StudentAttendance mark(Student s, LocalDate date, AttendanceStatus status) {
        return new StudentAttendance(UUID.randomUUID(), s.getId(), date, status, null, null, null);
    }
}
