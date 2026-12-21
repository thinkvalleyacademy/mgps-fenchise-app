package com.mgps.student.service;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicSection;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.student.service.StudentBulkService.*;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StudentBulkServiceTest {

    @Mock StudentRepository students;
    @Mock AcademicClassRepository classes;
    @Mock AcademicSectionRepository sections;
    @Mock AcademicYearRepository years;
    @Mock StudentService studentService;
    @Mock TenantGuard guard;

    StudentBulkService service;
    final UUID school = UUID.randomUUID();
    AcademicYear y1, y2;
    final List<AcademicClass> allClasses = new ArrayList<>();
    final List<AcademicSection> allSections = new ArrayList<>();
    final Map<UUID, Student> byId = new HashMap<>();

    @BeforeEach
    void setUp() {
        service = new StudentBulkService(students, classes, sections, years, studentService, guard);
        y1 = year("2026-27", LocalDate.of(2026, 4, 1), true);
        y2 = year("2027-28", LocalDate.of(2027, 4, 1), false);
        for (AcademicYear y : List.of(y1, y2)) {
            cls(y, "Playgroup", "Pre-Nursery"); cls(y, "Nursery", "Nursery"); cls(y, "LKG", "KG-1"); cls(y, "UKG", "KG-2");
        }
        lenient().when(classes.findBySchoolId(school)).thenReturn(allClasses);
        lenient().when(classes.findBySchoolIdAndAcademicYearId(eq(school), any())).thenAnswer(i ->
            allClasses.stream().filter(c -> c.getAcademicYearId().equals(i.getArgument(1))).toList());
        lenient().when(sections.findBySchoolId(school)).thenReturn(allSections);
        lenient().when(years.findBySchoolId(school)).thenReturn(List.of(y1, y2));
        lenient().when(years.findBySchoolIdAndIsActiveTrue(school)).thenReturn(Optional.of(y1));
        lenient().when(students.findById(any())).thenAnswer(i -> Optional.ofNullable(byId.get(i.getArgument(0))));
        lenient().when(students.findBySchoolId(eq(school), any())).thenAnswer(i -> new PageImpl<>(new ArrayList<>(byId.values())));
    }

    @Test
    void ladderOrdersPreschoolThenNumberedClasses() {
        AcademicClass pg = classNamed("Playgroup", null), nur = classNamed("Nursery", null), lkg = classNamed("LKG", null),
            ukg = classNamed("UKG", null), c1 = classNamed("Class 1", null), c10 = classNamed("Class 10", null);
        assertThat(List.of(pg, nur, lkg, ukg, c1, c10)).isSortedAccordingTo(Comparator.comparingInt(StudentBulkService::rank));
    }

    @Test
    void promotePreviewMovesUpKeepsSectionLetterAndGraduatesTopClass() {
        Student a = kid("Aarav", "Nursery", "B");
        Student b = kid("Diya", "UKG", "A");
        Student c = kid("Kabir", "LKG", "A");
        c.setStatus(StudentStatus.TRANSFERRED);

        BulkPreview p = service.preview(new BulkRequest(school, Action.PROMOTE, List.of(a.getId(), b.getId(), c.getId()),
            y2.getId(), null, null, null, null));

        assertThat(p.ready()).isEqualTo(2);
        assertThat(p.blocked()).isEqualTo(1);
        assertThat(row(p, a).to()).isEqualTo("LKG · B");
        assertThat(row(p, b).to()).isEqualTo("Graduated");
        assertThat(row(p, c).problem()).isEqualTo("Has left the school");
        verify(students, never()).save(any());
    }

    @Test
    void applyPromotionChangesOnlyTheReadyChildren() {
        Student a = kid("Aarav", "Nursery", "A");
        Student b = kid("Diya", "UKG", "A");
        service.apply(new BulkRequest(school, Action.PROMOTE, List.of(a.getId(), b.getId()), y2.getId(), null, null, null, null));

        assertThat(a.getAcademicYearId()).isEqualTo(y2.getId());
        assertThat(className(a.getClassId())).isEqualTo("LKG");
        assertThat(b.getStatus()).isEqualTo(StudentStatus.GRADUATED);
        verify(students, times(2)).save(any());
    }

    @Test
    void promotingIntoTheSameSessionIsRefusedPerChild() {
        Student a = kid("Aarav", "Nursery", "A");
        BulkPreview p = service.preview(new BulkRequest(school, Action.PROMOTE, List.of(a.getId()), y1.getId(), null, null, null, null));
        assertThat(p.ready()).isZero();
        assertThat(p.rows().get(0).problem()).isEqualTo("Already in 2026-27");
        assertThatThrownBy(() -> service.apply(new BulkRequest(school, Action.PROMOTE, List.of(a.getId()), y1.getId(), null, null, null, null)))
            .isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void markLeftNeedsAReasonAndSkipsChildrenAlreadyGone() {
        Student a = kid("Aarav", "LKG", "A");
        Student b = kid("Diya", "LKG", "A");
        b.setStatus(StudentStatus.DROPPED_OUT);
        assertThatThrownBy(() -> service.preview(new BulkRequest(school, Action.MARK_LEFT, List.of(a.getId()), null, null, null, "EXPELLED", null)))
            .isInstanceOf(BusinessLogicException.class);
        BulkPreview p = service.apply(new BulkRequest(school, Action.MARK_LEFT, List.of(a.getId(), b.getId()), null, null, null,
            "TRANSFERRED", LocalDate.of(2026, 12, 20)));
        assertThat(p.ready()).isEqualTo(1);
        assertThat(a.getStatus()).isEqualTo(StudentStatus.TRANSFERRED);
        assertThat(a.getTransferDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    }

    @Test
    void importReportsRowErrorsAndDuplicates() {
        Student existing = kid("Aarav", "Nursery", "A");
        existing.setDateOfBirth(LocalDate.of(2022, 8, 14));

        ImportPreview p = service.previewImport(new ImportRequest(school, List.of(
            new ImportRow("Meera", "Singh", "03/02/2022", "F", "LKG", "A", "Ravi Singh", "+91 98765 43210", null, null, null),
            new ImportRow("Meera", "Singh", "03/02/2022", "Girl", "lkg", "A", "Ravi Singh", "9876543210", null, null, null),
            new ImportRow("", "X", "31/02/2022", "boy?", "Class 9", null, null, "12345", "not-an-email", null, null),
            new ImportRow("aarav", "kumar", "2022-08-14", "M", "NUR", null, null, "9000000000", null, null, null))));

        assertThat(p.ready()).isEqualTo(1);
        assertThat(p.rows().get(0).ok()).isTrue();
        assertThat(p.rows().get(1).errors()).containsExactly("Same child as row 2");
        assertThat(p.rows().get(2).errors()).contains("First name is missing", "Parent phone should have 10 digits",
            "Email 'not-an-email' is not valid");
        assertThat(p.rows().get(2).errors()).anyMatch(e -> e.startsWith("No class 'Class 9'"));
        assertThat(p.rows().get(2).errors()).anyMatch(e -> e.startsWith("Date of birth"));
        assertThat(p.rows().get(3).duplicateOf()).isEqualTo(existing.getAdmissionNumber());
    }

    @Test
    void importAdmitsOnlyGoodRows() {
        service.importStudents(new ImportRequest(school, List.of(
            new ImportRow("Meera", "Singh", "03/02/2022", "F", "LKG", "B", "Ravi Singh", "9876543210", null, null, null),
            new ImportRow("", "", null, null, null, null, null, null, null, null, null))));
        verify(studentService, times(1)).admitStudent(argThat(r -> r.getFirstName().equals("Meera")
            && r.getParentPhone().equals("9876543210") && r.getSectionId() != null));
    }

    /* ---------------------------------------------------------------- fixtures */

    private AcademicYear year(String name, LocalDate start, boolean active) {
        AcademicYear y = new AcademicYear();
        y.setId(UUID.randomUUID()); y.setSchoolId(school); y.setName(name); y.setStartDate(start); y.setEndDate(start.plusYears(1).minusDays(1));
        y.setIsActive(active);
        return y;
    }

    private void cls(AcademicYear y, String name, String grade) {
        AcademicClass c = classNamed(name, grade);
        c.setAcademicYearId(y.getId());
        allClasses.add(c);
        for (String letter : List.of("A", "B")) {
            AcademicSection s = new AcademicSection();
            s.setId(UUID.randomUUID()); s.setSchoolId(school); s.setClassId(c.getId()); s.setName(letter); s.setIsActive(true);
            allSections.add(s);
        }
    }

    private AcademicClass classNamed(String name, String grade) {
        AcademicClass c = new AcademicClass();
        c.setId(UUID.randomUUID()); c.setSchoolId(school); c.setName(name); c.setGradeLevel(grade); c.setIsActive(true);
        return c;
    }

    private Student kid(String first, String className, String section) {
        AcademicClass c = allClasses.stream().filter(x -> x.getAcademicYearId().equals(y1.getId()) && x.getName().equals(className)).findFirst().orElseThrow();
        AcademicSection s = allSections.stream().filter(x -> x.getClassId().equals(c.getId()) && x.getName().equals(section)).findFirst().orElseThrow();
        Student st = new Student(UUID.randomUUID(), school, "ADM-" + first, first, "Kumar", null, Gender.MALE,
            null, null, null, "Parent", "9999999999", null, null, y1.getId(), c.getId(), s.getId(), LocalDate.now(), null,
            StudentStatus.ACTIVE, null, null);
        byId.put(st.getId(), st);
        return st;
    }

    private String className(UUID id) {
        return allClasses.stream().filter(c -> c.getId().equals(id)).findFirst().map(AcademicClass::getName).orElse(null);
    }

    private static BulkRow row(BulkPreview p, Student s) {
        return p.rows().stream().filter(r -> r.studentId().equals(s.getId())).findFirst().orElseThrow();
    }
}
