package com.mgps.setup;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicSubjectRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.access.TeacherClassAssignmentRepository;
import com.mgps.fee.repository.FeeStructureRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Works out how far a school has got with its master data, in the order the rest of the
 * system depends on it: session, classes, sections, subjects, fee plans, people. Each step
 * names the screen that fixes it and the modules that stay empty until it is done.
 */
@Service
public class SchoolSetupService {

    public record Step(String key, String title, String why, boolean done, int complete, int total,
                       List<String> missing, String module, List<String> feeds, boolean blocked) {}

    public record SetupStatus(UUID schoolId, String sessionName, int percent, int stepsDone, int stepsTotal,
                              String nextStep, List<Step> steps) {}

    private final TenantGuard tenantGuard;
    private final AcademicYearRepository years;
    private final AcademicClassRepository classes;
    private final AcademicSectionRepository sections;
    private final AcademicSubjectRepository subjects;
    private final FeeStructureRepository feeStructures;
    private final AppUserRepository users;
    private final TeacherClassAssignmentRepository teacherClasses;

    public SchoolSetupService(TenantGuard tenantGuard, AcademicYearRepository years, AcademicClassRepository classes,
                              AcademicSectionRepository sections, AcademicSubjectRepository subjects,
                              FeeStructureRepository feeStructures, AppUserRepository users,
                              TeacherClassAssignmentRepository teacherClasses) {
        this.tenantGuard = tenantGuard;
        this.years = years;
        this.classes = classes;
        this.sections = sections;
        this.subjects = subjects;
        this.feeStructures = feeStructures;
        this.users = users;
        this.teacherClasses = teacherClasses;
    }

    @Transactional(readOnly = true)
    public SetupStatus status(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        AcademicYear year = years.findBySchoolIdAndIsActiveTrue(schoolId).orElse(null);
        List<AcademicClass> cls = year == null ? List.of()
            : classes.findBySchoolIdAndAcademicYearId(schoolId, year.getId()).stream()
                .filter(c -> !Boolean.FALSE.equals(c.getIsActive()))
                .sorted(Comparator.comparing(AcademicClass::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Set<UUID> classIds = cls.stream().map(AcademicClass::getId).collect(Collectors.toSet());

        Set<UUID> withSections = new HashSet<>();
        sections.findBySchoolId(schoolId).forEach(s -> withSections.add(s.getClassId()));
        Set<UUID> withSubjects = new HashSet<>();
        subjects.findBySchoolId(schoolId).forEach(s -> withSubjects.add(s.getClassId()));
        Set<UUID> withFees = new HashSet<>();
        if (year != null) {
            feeStructures.findBySchoolIdAndAcademicYearId(schoolId, year.getId()).stream()
                .filter(f -> !Boolean.FALSE.equals(f.getActive()))
                .forEach(f -> withFees.add(f.getClassId()));
        }
        List<AppUser> teachers = users.findBySchoolId(schoolId).stream()
            .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getRoles().contains(UserRole.TEACHER))
            .toList();
        Set<UUID> withTeacher = new HashSet<>();
        for (AppUser t : teachers) {
            teacherClasses.findByTeacherUserId(t.getId()).forEach(a -> withTeacher.add(a.getClassId()));
        }
        withTeacher.retainAll(classIds);

        List<Step> steps = new ArrayList<>();
        boolean hasYear = year != null;
        steps.add(new Step("session", "Academic session",
            "Every class, fee plan and attendance register belongs to a session.",
            hasYear, hasYear ? 1 : 0, 1, hasYear ? List.of() : List.of("No active session"),
            "Academic Session", List.of("Classes", "Fees", "Attendance", "Admissions"), false));
        boolean hasClasses = !cls.isEmpty();
        steps.add(new Step("classes", "Classes",
            "Children are admitted into a class in the active session.",
            hasClasses, hasClasses ? cls.size() : 0, Math.max(cls.size(), 1),
            hasClasses ? List.of() : List.of("No classes in " + (hasYear ? year.getName() : "the session")),
            "Class Management", List.of("Students", "Curriculum", "Timetable"), !hasYear));
        steps.add(perClass("sections", "Sections",
            "Attendance registers and class lists are kept per section.",
            cls, withSections, "Section Management", List.of("Attendance", "Students"), !hasClasses));
        steps.add(perClass("subjects", "Subjects",
            "Exams are marked per subject, and teachers are given subjects.",
            cls, withSubjects, "Subject Management", List.of("Examination", "Curriculum", "Staff"), !hasClasses));
        steps.add(perClass("fees", "Fee plans",
            "A child's fees are created from their class's fee plan at admission.",
            cls, withFees, "Fees", List.of("Fees", "Admissions", "Reports"), !hasClasses));
        Step people = perClass("people", "Teachers and logins",
            "Each class needs a teacher login to take attendance and enter marks.",
            cls, withTeacher, "User Management", List.of("Attendance", "Examination", "Communication"), !hasClasses);
        if (teachers.isEmpty()) {
            List<String> missing = new ArrayList<>();
            missing.add("No teacher logins yet");
            missing.addAll(people.missing());
            people = new Step(people.key(), people.title(), people.why(), false, 0, people.total(), missing,
                people.module(), people.feeds(), people.blocked());
        }
        steps.add(people);
        steps.add(classSizes(schoolId, cls, hasClasses));

        int done = (int) steps.stream().filter(Step::done).count();
        double fraction = steps.stream().mapToDouble(s -> s.total() == 0 ? 0 : (double) s.complete() / s.total()).sum() / steps.size();
        String next = steps.stream().filter(s -> !s.done()).map(Step::key).findFirst().orElse(null);
        return new SetupStatus(schoolId, hasYear ? year.getName() : null, (int) Math.round(fraction * 100),
            done, steps.size(), next, steps);
    }

    private static Step perClass(String key, String title, String why, List<AcademicClass> cls, Set<UUID> have,
                                 String module, List<String> feeds, boolean blocked) {
        List<String> missing = cls.stream().filter(c -> !have.contains(c.getId())).map(AcademicClass::getName).toList();
        int complete = cls.size() - missing.size();
        boolean done = !cls.isEmpty() && missing.isEmpty();
        return new Step(key, title, why, done, complete, Math.max(cls.size(), 1), missing, module, feeds, blocked);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.student.repository.StudentRepository studentsForSizes;

    /**
     * Class sizes (#92): each section should say how many children it takes, and none should be over.
     * Over-full sections are listed first, then sections with no size set.
     */
    private Step classSizes(UUID schoolId, List<AcademicClass> cls, boolean hasClasses) {
        Map<UUID, String> classNames = new HashMap<>();
        cls.forEach(c -> classNames.put(c.getId(), c.getName()));
        List<com.mgps.academic.entity.AcademicSection> secs = sections.findBySchoolId(schoolId).stream()
            .filter(x -> classNames.containsKey(x.getClassId()) && !Boolean.FALSE.equals(x.getIsActive())).toList();
        Map<UUID, Long> enrolled = new HashMap<>();
        if (studentsForSizes != null) {
            studentsForSizes.findBySchoolIdAndStatusIn(schoolId, List.of(com.mgps.student.entity.StudentStatus.ACTIVE, com.mgps.student.entity.StudentStatus.ADMITTED))
                .stream().filter(st -> st.getSectionId() != null)
                .forEach(st -> enrolled.merge(st.getSectionId(), 1L, Long::sum));
        }
        List<String> over = new ArrayList<>();
        List<String> unset = new ArrayList<>();
        for (var sec : secs) {
            String label = classNames.get(sec.getClassId()) + " " + sec.getName();
            long n = enrolled.getOrDefault(sec.getId(), 0L);
            if (sec.getCapacity() == null || sec.getCapacity() <= 0) unset.add(label + " (no size set)");
            else if (n > sec.getCapacity()) over.add(label + " (" + n + " children, " + sec.getCapacity() + " places)");
        }
        List<String> missing = new ArrayList<>(over);
        missing.addAll(unset);
        int total = Math.max(secs.size(), 1);
        boolean done = !secs.isEmpty() && missing.isEmpty();
        return new Step("sizes", "Class sizes",
            "Each section says how many children it takes, so admissions stop when it is full.",
            done, secs.size() - missing.size() < 0 ? 0 : secs.size() - missing.size(), total, missing,
            "Section Management", List.of("Admissions", "Reports"), !hasClasses || secs.isEmpty());
    }
}
