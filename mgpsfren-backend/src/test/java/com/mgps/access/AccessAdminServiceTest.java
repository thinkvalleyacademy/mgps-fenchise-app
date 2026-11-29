package com.mgps.access;

import com.mgps.access.AccessDtos.*;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessAdminServiceTest {

    @Mock private TeacherClassAssignmentRepository teacherClassRepository;
    @Mock private ParentStudentLinkRepository parentStudentRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private AcademicClassRepository classRepository;
    @Mock private StudentRepository studentRepository;
    @Mock private TenantGuard tenantGuard;
    @Mock private AccessScopeService scopeService;

    @InjectMocks
    private AccessAdminService service;

    private final UUID schoolId = UUID.randomUUID();

    @Test
    void replacesTeacherClasses() {
        AppUser teacher = user(UserRole.TEACHER);
        AcademicClass play = clazz("Play", schoolId);
        AcademicClass nursery = clazz("Nursery", schoolId);
        when(appUserRepository.findById(teacher.getId())).thenReturn(Optional.of(teacher));
        when(classRepository.findAllById(any())).thenReturn(List.of(nursery, play));

        List<ClassRef> result = service.setTeacherClasses(teacher.getId(),
            new TeacherClassesRequest(List.of(play.getId(), nursery.getId(), play.getId())));

        verify(teacherClassRepository).deleteByTeacherUserId(teacher.getId());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TeacherClassAssignment>> saved = ArgumentCaptor.forClass(List.class);
        verify(teacherClassRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2);
        assertThat(result).extracting(ClassRef::className).containsExactly("Nursery", "Play");
        verify(tenantGuard).assertSchoolAccessible(schoolId);
    }

    @Test
    void rejectsNonTeacherAndForeignClass() {
        AppUser parent = user(UserRole.PARENT);
        when(appUserRepository.findById(parent.getId())).thenReturn(Optional.of(parent));
        assertThatThrownBy(() -> service.setTeacherClasses(parent.getId(), new TeacherClassesRequest(List.of())))
            .isInstanceOf(BusinessLogicException.class).hasMessageContaining("teacher");

        AppUser teacher = user(UserRole.TEACHER);
        AcademicClass foreign = clazz("LKG", UUID.randomUUID());
        when(appUserRepository.findById(teacher.getId())).thenReturn(Optional.of(teacher));
        when(classRepository.findAllById(any())).thenReturn(List.of(foreign));
        assertThatThrownBy(() -> service.setTeacherClasses(teacher.getId(), new TeacherClassesRequest(List.of(foreign.getId()))))
            .isInstanceOf(BusinessLogicException.class).hasMessageContaining("another school");
        verify(teacherClassRepository, never()).saveAll(any());
    }

    @Test
    void rejectsUnknownStudentForParent() {
        AppUser parent = user(UserRole.PARENT);
        when(appUserRepository.findById(parent.getId())).thenReturn(Optional.of(parent));
        when(studentRepository.findAllById(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.setParentStudents(parent.getId(),
            new ParentStudentsRequest(List.of(new ParentLinkItem(UUID.randomUUID(), "Father")))))
            .isInstanceOf(BusinessLogicException.class).hasMessageContaining("do not exist");
        verify(parentStudentRepository, never()).saveAll(any());
    }

    private AppUser user(UserRole role) {
        AppUser user = new AppUser();
        user.setId(UUID.randomUUID());
        user.setSchoolId(schoolId);
        user.setRole(role);
        return user;
    }

    private AcademicClass clazz(String name, UUID school) {
        return new AcademicClass(UUID.randomUUID(), school, UUID.randomUUID(), name, name, null, true, null, null);
    }
}
