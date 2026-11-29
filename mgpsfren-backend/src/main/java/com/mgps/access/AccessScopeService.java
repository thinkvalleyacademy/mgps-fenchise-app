package com.mgps.access;

import com.mgps.student.entity.Student;
import com.mgps.student.repository.StudentRepository;
import com.mgps.user.entity.UserRole;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Narrows what a logged-in user can see inside their own school.
 *
 * <ul>
 *   <li>Admins, principal, accountant and general staff are school-wide (unrestricted).</li>
 *   <li>A TEACHER works only with classes assigned in {@code teacher_class_assignments}.
 *       A teacher with no assignments sees no classes.</li>
 *   <li>A PARENT (or STUDENT login) sees only students linked in {@code parent_student_links},
 *       and the classes those students are in.</li>
 * </ul>
 *
 * School-level isolation is still {@code TenantGuard}'s job; this is the layer under it.
 * Calls without an authenticated principal (startup jobs, tests) are unrestricted.
 */
@Service
@Transactional(readOnly = true)
public class AccessScopeService {

    private static final Set<UserRole> CLASS_SCOPED = EnumSet.of(UserRole.TEACHER);
    private static final Set<UserRole> CHILD_SCOPED = EnumSet.of(UserRole.PARENT, UserRole.STUDENT);

    private final TeacherClassAssignmentRepository teacherClassRepository;
    private final ParentStudentLinkRepository parentStudentRepository;
    private final StudentRepository studentRepository;

    public AccessScopeService(TeacherClassAssignmentRepository teacherClassRepository,
                              ParentStudentLinkRepository parentStudentRepository,
                              StudentRepository studentRepository) {
        this.teacherClassRepository = teacherClassRepository;
        this.parentStudentRepository = parentStudentRepository;
        this.studentRepository = studentRepository;
    }

    /** What the current caller may see. */
    public Scope currentScope() {
        AuthenticatedUser user = currentUser();
        if (user == null || user.getRole() == null) {
            return Scope.unrestricted(null);
        }
        if (CLASS_SCOPED.contains(user.getRole())) {
            Set<UUID> classIds = teacherClassRepository.findByTeacherUserId(user.getUserId()).stream()
                .map(TeacherClassAssignment::getClassId)
                .collect(Collectors.toSet());
            return new Scope(false, user.getRole(), classIds, Set.of());
        }
        if (CHILD_SCOPED.contains(user.getRole())) {
            Set<UUID> studentIds = parentStudentRepository.findByParentUserId(user.getUserId()).stream()
                .map(ParentStudentLink::getStudentId)
                .collect(Collectors.toSet());
            Set<UUID> classIds = studentIds.isEmpty() ? Set.of() : studentRepository.findAllById(studentIds).stream()
                .map(Student::getClassId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
            return new Scope(false, user.getRole(), classIds, studentIds);
        }
        return Scope.unrestricted(user.getRole());
    }

    public void assertClassAccessible(UUID classId) {
        Scope scope = currentScope();
        if (!scope.canSeeClass(classId)) {
            throw new AccessDeniedException("This class is not assigned to you");
        }
    }

    public void assertStudentAccessible(Student student) {
        Scope scope = currentScope();
        if (!scope.canSeeStudent(student)) {
            throw new AccessDeniedException("You do not have access to this student");
        }
    }

    /** Keeps only the items the caller may see; unrestricted callers get the list unchanged. */
    public <T> List<T> filterByClass(Collection<T> items, java.util.function.Function<T, UUID> classIdOf) {
        Scope scope = currentScope();
        return items.stream().filter(i -> scope.canSeeClass(classIdOf.apply(i))).collect(Collectors.toList());
    }

    /** Teachers assigned to the class plus parents with a child in it. */
    public Set<UUID> usersLinkedToClass(UUID classId) {
        Set<UUID> users = teacherClassRepository.findByClassId(classId).stream()
            .map(TeacherClassAssignment::getTeacherUserId)
            .collect(Collectors.toCollection(java.util.HashSet::new));
        studentRepository.findByClassId(classId).forEach(student ->
            parentStudentRepository.findByStudentId(student.getId())
                .forEach(link -> users.add(link.getParentUserId())));
        return users;
    }

    /** True for roles whose view is narrowed by class or child links. */
    public static boolean isScopedRole(UserRole role) {
        return role != null && (CLASS_SCOPED.contains(role) || CHILD_SCOPED.contains(role));
    }

    public UUID currentUserId() {
        AuthenticatedUser user = currentUser();
        return user != null ? user.getUserId() : null;
    }

    private static AuthenticatedUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        return null;
    }

    /**
     * @param unrestricted true for school-wide roles
     * @param classIds     classes a restricted caller may see
     * @param studentIds   for parents: the linked students; empty for teachers
     */
    public record Scope(boolean unrestricted, UserRole role, Set<UUID> classIds, Set<UUID> studentIds) {

        static Scope unrestricted(UserRole role) {
            return new Scope(true, role, Set.of(), Set.of());
        }

        public boolean isChildScoped() {
            return !unrestricted && role != null && CHILD_SCOPED.contains(role);
        }

        public boolean canSeeClass(UUID classId) {
            return unrestricted || (classId != null && classIds.contains(classId));
        }

        public boolean canSeeStudent(Student student) {
            if (unrestricted) {
                return true;
            }
            if (isChildScoped()) {
                return studentIds.contains(student.getId());
            }
            return canSeeClass(student.getClassId());
        }
    }
}
