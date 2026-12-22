package com.mgps.setup;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicSection;
import com.mgps.academic.entity.AcademicSubject;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicSubjectRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.access.TeacherClassAssignment;
import com.mgps.access.TeacherClassAssignmentRepository;
import com.mgps.fee.entity.FeeStructure;
import com.mgps.fee.repository.FeeStructureRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SchoolSetupServiceTest {

    private final UUID school = UUID.randomUUID();
    private final AcademicYearRepository years = mock(AcademicYearRepository.class);
    private final AcademicClassRepository classes = mock(AcademicClassRepository.class);
    private final AcademicSectionRepository sections = mock(AcademicSectionRepository.class);
    private final AcademicSubjectRepository subjects = mock(AcademicSubjectRepository.class);
    private final FeeStructureRepository fees = mock(FeeStructureRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final TeacherClassAssignmentRepository assignments = mock(TeacherClassAssignmentRepository.class);
    private SchoolSetupService service;

    @BeforeEach
    void setUp() {
        service = new SchoolSetupService(mock(TenantGuard.class), years, classes, sections, subjects, fees, users, assignments);
        when(sections.findBySchoolId(school)).thenReturn(List.of());
        when(subjects.findBySchoolId(school)).thenReturn(List.of());
        when(users.findBySchoolId(school)).thenReturn(List.of());
        when(fees.findBySchoolIdAndAcademicYearId(any(), any())).thenReturn(List.of());
    }

    @Test
    void newSchoolStartsAtSessionAndLaterStepsAreBlocked() {
        when(years.findBySchoolIdAndIsActiveTrue(school)).thenReturn(Optional.empty());
        var s = service.status(school);
        assertThat(s.percent()).isZero();
        assertThat(s.nextStep()).isEqualTo("session");
        assertThat(s.steps()).extracting(SchoolSetupService.Step::key)
            .containsExactly("session", "classes", "sections", "subjects", "fees", "people", "sizes");
        assertThat(s.steps().get(1).blocked()).isTrue();
        assertThat(s.steps().get(2).blocked()).isTrue();
    }

    @Test
    void partialSetupNamesTheClassesStillMissingEachThing() {
        AcademicYear y = new AcademicYear();
        y.setId(UUID.randomUUID());
        y.setName("2027-28");
        when(years.findBySchoolIdAndIsActiveTrue(school)).thenReturn(Optional.of(y));
        AcademicClass lkg = cls("LKG"), ukg = cls("UKG");
        when(classes.findBySchoolIdAndAcademicYearId(school, y.getId())).thenReturn(List.of(lkg, ukg));
        AcademicSection a = new AcademicSection();
        a.setClassId(lkg.getId());
        when(sections.findBySchoolId(school)).thenReturn(List.of(a));
        AcademicSubject sub1 = new AcademicSubject(), sub2 = new AcademicSubject();
        sub1.setClassId(lkg.getId());
        sub2.setClassId(ukg.getId());
        when(subjects.findBySchoolId(school)).thenReturn(List.of(sub1, sub2));
        FeeStructure inactive = new FeeStructure();
        inactive.setClassId(ukg.getId());
        inactive.setActive(false);
        when(fees.findBySchoolIdAndAcademicYearId(school, y.getId())).thenReturn(List.of(inactive));
        AppUser t = new AppUser();
        t.setId(UUID.randomUUID());
        t.setRole(UserRole.TEACHER);
        t.setStatus(UserStatus.ACTIVE);
        when(users.findBySchoolId(school)).thenReturn(List.of(t));
        when(assignments.findByTeacherUserId(t.getId())).thenReturn(List.of(new TeacherClassAssignment(UUID.randomUUID(), t.getId(), ukg.getId())));

        var s = service.status(school);
        var byKey = s.steps().stream().collect(java.util.stream.Collectors.toMap(SchoolSetupService.Step::key, x -> x));
        assertThat(s.sessionName()).isEqualTo("2027-28");
        assertThat(byKey.get("sections").missing()).containsExactly("UKG");
        assertThat(byKey.get("subjects").done()).isTrue();
        assertThat(byKey.get("fees").missing()).containsExactly("LKG", "UKG");
        assertThat(byKey.get("people").missing()).containsExactly("LKG");
        assertThat(s.nextStep()).isEqualTo("sections");
        // session 1 + classes 1 + sections .5 + subjects 1 + fees 0 + people .5 + sizes 0 (no sizes set) = 4 of 7
        assertThat(s.percent()).isEqualTo(57);
        assertThat(byKey.get("sizes").done()).isFalse();
        assertThat(s.stepsDone()).isEqualTo(3);
    }

    @Test
    void noTeacherLoginsIsCalledOut() {
        AcademicYear y = new AcademicYear();
        y.setId(UUID.randomUUID());
        when(years.findBySchoolIdAndIsActiveTrue(school)).thenReturn(Optional.of(y));
        when(classes.findBySchoolIdAndAcademicYearId(school, y.getId())).thenReturn(List.of(cls("Nursery")));
        var people = service.status(school).steps().get(5);
        assertThat(people.done()).isFalse();
        assertThat(people.missing()).first().isEqualTo("No teacher logins yet");
    }

    private AcademicClass cls(String name) {
        AcademicClass c = new AcademicClass();
        c.setId(UUID.randomUUID());
        c.setName(name);
        c.setIsActive(true);
        return c;
    }
}
