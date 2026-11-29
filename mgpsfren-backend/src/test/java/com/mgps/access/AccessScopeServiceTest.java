package com.mgps.access;

import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessScopeServiceTest {

    @Mock private TeacherClassAssignmentRepository teacherClassRepository;
    @Mock private ParentStudentLinkRepository parentStudentRepository;
    @Mock private StudentRepository studentRepository;

    @InjectMocks
    private AccessScopeService service;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID nursery = UUID.randomUUID();
    private final UUID lkg = UUID.randomUUID();

    @AfterEach
    void tearDown() {
        SecurityTestSupport.logout();
    }

    @Test
    void schoolAdminIsUnrestricted() {
        SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, schoolId);
        AccessScopeService.Scope scope = service.currentScope();
        assertThat(scope.unrestricted()).isTrue();
        assertThat(scope.canSeeClass(lkg)).isTrue();
    }

    @Test
    void teacherSeesOnlyAssignedClasses() {
        AppUser teacher = SecurityTestSupport.loginAs(UserRole.TEACHER, schoolId);
        when(teacherClassRepository.findByTeacherUserId(teacher.getId()))
            .thenReturn(List.of(new TeacherClassAssignment(UUID.randomUUID(), teacher.getId(), nursery)));

        service.assertClassAccessible(nursery);
        assertThatThrownBy(() -> service.assertClassAccessible(lkg)).isInstanceOf(AccessDeniedException.class);
        assertThat(service.filterByClass(List.of(nursery, lkg), id -> id)).containsExactly(nursery);
    }

    @Test
    void teacherWithNoAssignmentsSeesNothing() {
        SecurityTestSupport.loginAs(UserRole.TEACHER, schoolId);
        when(teacherClassRepository.findByTeacherUserId(any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.assertClassAccessible(nursery)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void parentSeesOnlyLinkedChildAndThatChildsClass() {
        AppUser parent = SecurityTestSupport.loginAs(UserRole.PARENT, schoolId);
        Student child = student(nursery);
        Student classmate = student(nursery);
        when(parentStudentRepository.findByParentUserId(parent.getId()))
            .thenReturn(List.of(new ParentStudentLink(UUID.randomUUID(), parent.getId(), child.getId(), "Mother")));
        when(studentRepository.findAllById(any())).thenReturn(List.of(child));

        AccessScopeService.Scope scope = service.currentScope();
        assertThat(scope.isChildScoped()).isTrue();
        assertThat(scope.canSeeStudent(child)).isTrue();
        assertThat(scope.canSeeStudent(classmate)).isFalse();
        assertThat(scope.canSeeClass(nursery)).isTrue();
        assertThat(scope.canSeeClass(lkg)).isFalse();
    }

    @Test
    void noLoginMeansInternalCallAndIsUnrestricted() {
        assertThat(service.currentScope().unrestricted()).isTrue();
    }

    private Student student(UUID classId) {
        return new Student(UUID.randomUUID(), schoolId, "ADM", "A", "B", null, Gender.FEMALE, null, null, null,
            "P", "9", null, null, UUID.randomUUID(), classId, null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
    }
}
