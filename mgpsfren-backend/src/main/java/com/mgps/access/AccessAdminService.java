package com.mgps.access;

import com.mgps.access.AccessDtos.*;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.student.entity.Student;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** School admin operations: which classes a teacher has, which children a parent has. */
@Service
@Transactional
public class AccessAdminService {

    private static final int MAX_LINKS = 50;

    private final TeacherClassAssignmentRepository teacherClassRepository;
    private final ParentStudentLinkRepository parentStudentRepository;
    private final AppUserRepository appUserRepository;
    private final AcademicClassRepository classRepository;
    private final StudentRepository studentRepository;
    private final TenantGuard tenantGuard;
    private final AccessScopeService scopeService;

    public AccessAdminService(TeacherClassAssignmentRepository teacherClassRepository,
                              ParentStudentLinkRepository parentStudentRepository,
                              AppUserRepository appUserRepository,
                              AcademicClassRepository classRepository,
                              StudentRepository studentRepository,
                              TenantGuard tenantGuard,
                              AccessScopeService scopeService) {
        this.teacherClassRepository = teacherClassRepository;
        this.parentStudentRepository = parentStudentRepository;
        this.appUserRepository = appUserRepository;
        this.classRepository = classRepository;
        this.studentRepository = studentRepository;
        this.tenantGuard = tenantGuard;
        this.scopeService = scopeService;
    }

    @Transactional(readOnly = true)
    public List<ClassRef> getTeacherClasses(UUID teacherUserId) {
        requireUser(teacherUserId, UserRole.TEACHER);
        return toClassRefs(teacherClassRepository.findByTeacherUserId(teacherUserId).stream()
            .map(TeacherClassAssignment::getClassId).collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    /** Replaces the teacher's class list with exactly {@code classIds}. */
    public List<ClassRef> setTeacherClasses(UUID teacherUserId, TeacherClassesRequest request) {
        AppUser teacher = requireUser(teacherUserId, UserRole.TEACHER);
        Set<UUID> classIds = new LinkedHashSet<>(request != null && request.classIds() != null ? request.classIds() : List.of());
        if (classIds.size() > MAX_LINKS) {
            throw new BusinessLogicException("Too many classes in one request");
        }
        List<AcademicClass> classes = classRepository.findAllById(classIds);
        if (classes.size() != classIds.size()) {
            throw new BusinessLogicException("One or more classes do not exist");
        }
        for (AcademicClass clazz : classes) {
            if (teacher.getSchoolId() != null && !teacher.getSchoolId().equals(clazz.getSchoolId())) {
                throw new BusinessLogicException("Class " + clazz.getName() + " belongs to another school");
            }
        }
        teacherClassRepository.deleteByTeacherUserId(teacherUserId);
        teacherClassRepository.flush();
        teacherClassRepository.saveAll(classIds.stream()
            .map(id -> new TeacherClassAssignment(UUID.randomUUID(), teacherUserId, id))
            .collect(Collectors.toList()));
        return toClassRefs(classIds);
    }

    @Transactional(readOnly = true)
    public List<ChildRef> getParentStudents(UUID parentUserId) {
        requireUser(parentUserId, UserRole.PARENT);
        return toChildRefs(parentStudentRepository.findByParentUserId(parentUserId));
    }

    /** Replaces the parent's linked students with exactly the given list. */
    public List<ChildRef> setParentStudents(UUID parentUserId, ParentStudentsRequest request) {
        AppUser parent = requireUser(parentUserId, UserRole.PARENT);
        List<ParentLinkItem> items = request != null && request.students() != null ? request.students() : List.of();
        if (items.size() > MAX_LINKS) {
            throw new BusinessLogicException("Too many students in one request");
        }
        Map<UUID, ParentLinkItem> byStudent = new java.util.LinkedHashMap<>();
        for (ParentLinkItem item : items) {
            if (item.studentId() == null) {
                throw new BusinessLogicException("studentId is required");
            }
            byStudent.put(item.studentId(), item);
        }
        List<Student> students = studentRepository.findAllById(byStudent.keySet());
        if (students.size() != byStudent.size()) {
            throw new BusinessLogicException("One or more students do not exist");
        }
        for (Student student : students) {
            if (parent.getSchoolId() != null && !parent.getSchoolId().equals(student.getSchoolId())) {
                throw new BusinessLogicException("Student belongs to another school");
            }
        }
        parentStudentRepository.deleteByParentUserId(parentUserId);
        parentStudentRepository.flush();
        List<ParentStudentLink> links = byStudent.values().stream()
            .map(i -> new ParentStudentLink(UUID.randomUUID(), parentUserId, i.studentId(), trimToNull(i.relationship())))
            .collect(Collectors.toList());
        parentStudentRepository.saveAll(links);
        return toChildRefs(links);
    }

    /** The current caller's own scope, with names, for the frontend. */
    @Transactional(readOnly = true)
    public MyAccessResponse getMyAccess() {
        AccessScopeService.Scope scope = scopeService.currentScope();
        String role = scope.role() != null ? scope.role().name() : null;
        if (scope.unrestricted()) {
            return new MyAccessResponse(role, true, List.of(), List.of());
        }
        List<ChildRef> children = scope.isChildScoped()
            ? toChildRefs(parentStudentRepository.findByParentUserId(scopeService.currentUserId()))
            : List.of();
        return new MyAccessResponse(role, false, toClassRefs(scope.classIds()), children);
    }

    private AppUser requireUser(UUID userId, UserRole expectedRole) {
        AppUser user = appUserRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        tenantGuard.assertSchoolAccessible(user.getSchoolId());
        if (!user.hasRole(expectedRole)) {
            throw new BusinessLogicException("User is not a " + expectedRole.name().toLowerCase());
        }
        return user;
    }

    private List<ClassRef> toClassRefs(Set<UUID> classIds) {
        if (classIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, AcademicClass> byId = classRepository.findAllById(classIds).stream()
            .collect(Collectors.toMap(AcademicClass::getId, Function.identity()));
        List<ClassRef> refs = new ArrayList<>();
        for (UUID id : classIds) {
            AcademicClass clazz = byId.get(id);
            refs.add(new ClassRef(id, clazz != null ? clazz.getName() : null));
        }
        refs.sort(java.util.Comparator.comparing(r -> r.className() == null ? "" : r.className()));
        return refs;
    }

    private List<ChildRef> toChildRefs(List<ParentStudentLink> links) {
        if (links.isEmpty()) {
            return List.of();
        }
        Map<UUID, Student> students = studentRepository.findAllById(
                links.stream().map(ParentStudentLink::getStudentId).collect(Collectors.toList())).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Set<UUID> classIds = students.values().stream().map(Student::getClassId)
            .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> classNames = classIds.isEmpty() ? Map.of() : classRepository.findAllById(classIds).stream()
            .collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName));
        List<ChildRef> refs = new ArrayList<>();
        for (ParentStudentLink link : links) {
            Student s = students.get(link.getStudentId());
            if (s == null) {
                continue;
            }
            String name = ((s.getFirstName() == null ? "" : s.getFirstName()) + " "
                + (s.getLastName() == null ? "" : s.getLastName())).trim();
            refs.add(new ChildRef(s.getId(), name, s.getAdmissionNumber(), s.getClassId(),
                s.getClassId() != null ? classNames.get(s.getClassId()) : null, link.getRelationship()));
        }
        return refs;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Children in this school (admitted or active) against their parents' logins. */
    @Transactional(readOnly = true)
    public FamilyCoverage familyCoverage(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        List<Student> children = studentRepository.findBySchoolIdAndStatusIn(schoolId,
            List.of(com.mgps.student.entity.StudentStatus.ACTIVE, com.mgps.student.entity.StudentStatus.ADMITTED));
        List<UUID> ids = children.stream().map(Student::getId).toList();
        Map<UUID, List<UUID>> parentsOf = parentStudentRepository.findByStudentIdIn(ids).stream()
            .collect(Collectors.groupingBy(ParentStudentLink::getStudentId,
                Collectors.mapping(ParentStudentLink::getParentUserId, Collectors.toList())));
        Set<UUID> parentIds = parentsOf.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<UUID, AppUser> parents = appUserRepository.findAllById(parentIds).stream()
            .filter(u -> u.getStatus() == null || u.getStatus() == com.mgps.user.entity.UserStatus.ACTIVE)
            .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        java.time.LocalDateTime monthAgo = java.time.LocalDateTime.now().minusDays(30);
        Map<UUID, String> classNames = classRepository.findAllById(children.stream().map(Student::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet())).stream()
            .collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName, (a, b) -> a));

        int withLogin = 0, signedIn = 0, recent = 0;
        List<ChildRef> missing = new ArrayList<>();
        for (Student child : children) {
            List<AppUser> theirs = parentsOf.getOrDefault(child.getId(), List.of()).stream()
                .map(parents::get).filter(java.util.Objects::nonNull).toList();
            if (theirs.isEmpty()) {
                missing.add(new ChildRef(child.getId(), studentName(child), child.getAdmissionNumber(), child.getClassId(),
                    classNames.get(child.getClassId()), null));
                continue;
            }
            withLogin++;
            if (theirs.stream().anyMatch(u -> u.getLastLoginAt() != null)) signedIn++;
            if (theirs.stream().anyMatch(u -> u.getLastLoginAt() != null && u.getLastLoginAt().isAfter(monthAgo))) recent++;
        }
        missing.sort(java.util.Comparator.comparing((ChildRef c) -> c.className() == null ? "" : c.className())
            .thenComparing(ChildRef::studentName));
        return new FamilyCoverage(children.size(), withLogin, signedIn, recent, missing);
    }

    private static String studentName(Student s) {
        return ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
    }
}
