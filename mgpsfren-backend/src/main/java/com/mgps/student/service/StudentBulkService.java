package com.mgps.student.service;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicSection;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.dto.StudentDtos.StudentAdmissionRequest;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Work on many children at once: promote to the next class, move class, mark as left,
 * and import admissions from a spreadsheet. Every action is previewed first; applying
 * re-runs the same checks so nothing changes that the preview did not show.
 */
@Service
@Transactional
public class StudentBulkService {

    public enum Action { PROMOTE, MOVE, MARK_LEFT }

    public record BulkRequest(UUID schoolId, Action action, List<UUID> studentIds, UUID targetYearId,
                              UUID classId, UUID sectionId, String leftStatus, LocalDate leftDate) {}

    public record BulkRow(UUID studentId, String name, String admissionNumber, String from, String to,
                          boolean ok, String problem) {}

    public record BulkPreview(Action action, List<BulkRow> rows, int ready, int blocked, String targetYearName) {}

    public record ImportRow(String firstName, String lastName, String dateOfBirth, String gender, String className,
                            String sectionName, String parentName, String parentPhone, String email,
                            String address, String medicalInfo, String parentRelation, String guardian2Name,
                            String guardian2Phone, String guardian2Relation, String emergencyName, String emergencyPhone,
                            String bloodGroup, String allergies, String previousSchool, String transportMode) {
        /** The core columns only. */
        public ImportRow(String firstName, String lastName, String dateOfBirth, String gender, String className,
                         String sectionName, String parentName, String parentPhone, String email, String address, String medicalInfo) {
            this(firstName, lastName, dateOfBirth, gender, className, sectionName, parentName, parentPhone, email, address,
                medicalInfo, null, null, null, null, null, null, null, null, null, null);
        }
    }

    static final Map<String, String> TRANSPORT = Map.of("parent", "PARENT", "parents", "PARENT", "self", "PARENT",
        "school van", "SCHOOL_VAN", "van", "SCHOOL_VAN", "school bus", "SCHOOL_VAN", "bus", "SCHOOL_VAN",
        "walk", "WALK", "walks", "WALK", "other", "OTHER");

    public record ImportRequest(UUID schoolId, List<ImportRow> rows) {}

    public record ImportCheck(int row, String name, boolean ok, List<String> errors, String duplicateOf) {}

    public record ImportPreview(List<ImportCheck> rows, int ready, int blocked) {}

    public record ImportResult(int created, int skipped, List<ImportCheck> rows) {}

    static final Set<String> LEFT_STATUSES = Set.of("TRANSFERRED", "DROPPED_OUT", "GRADUATED");
    static final int MAX_ROWS = 1000;

    private final StudentRepository students;
    private final AcademicClassRepository classes;
    private final AcademicSectionRepository sections;
    private final AcademicYearRepository years;
    private final StudentService studentService;
    private final TenantGuard tenantGuard;

    @Autowired(required = false)
    private com.mgps.audit.ActivityLogService activityLog;

    public StudentBulkService(StudentRepository students, AcademicClassRepository classes, AcademicSectionRepository sections,
                              AcademicYearRepository years, StudentService studentService, TenantGuard tenantGuard) {
        this.students = students;
        this.classes = classes;
        this.sections = sections;
        this.years = years;
        this.studentService = studentService;
        this.tenantGuard = tenantGuard != null ? tenantGuard : new TenantGuard();
    }

    /* ------------------------------------------------------------ class ladder */

    static int rank(AcademicClass c) {
        return ClassLadder.rank(c);
    }

    /** The class one step up the ladder in the given session, or empty when this is the top class. */
    Optional<AcademicClass> nextClass(AcademicClass current, List<AcademicClass> inTargetYear) {
        int r = rank(current);
        if (r >= 100) {
            return Optional.empty();
        }
        return inTargetYear.stream().filter(c -> !Boolean.FALSE.equals(c.getIsActive()) && rank(c) > r && rank(c) < 100)
            .min(Comparator.comparingInt(StudentBulkService::rank));
    }

    /* ------------------------------------------------------------ bulk actions */

    public BulkPreview preview(BulkRequest req) {
        return plan(req).preview;
    }

    public BulkPreview apply(BulkRequest req) {
        Plan plan = plan(req);
        if (plan.preview.ready() == 0) {
            throw new BusinessLogicException("None of the chosen children can be changed. " + firstProblem(plan.preview));
        }
        for (Change c : plan.changes) {
            Student s = c.student;
            switch (req.action()) {
                case PROMOTE, MOVE -> {
                    if (c.graduate) {
                        s.setStatus(StudentStatus.GRADUATED);
                        s.setTransferDate(LocalDate.now());
                    } else {
                        s.setAcademicYearId(c.toClass.getAcademicYearId());
                        s.setClassId(c.toClass.getId());
                        s.setSectionId(c.toSection != null ? c.toSection.getId() : null);
                        s.setStatus(StudentStatus.ACTIVE);
                    }
                }
                case MARK_LEFT -> {
                    s.setStatus(StudentStatus.valueOf(req.leftStatus()));
                    s.setTransferDate(req.leftDate() != null ? req.leftDate() : LocalDate.now());
                }
            }
            students.save(s);
        }
        if (activityLog != null) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("action", req.action().name());
            details.put("children", plan.changes.size());
            details.put("skipped", plan.preview.blocked());
            if (plan.preview.targetYearName() != null) details.put("session", plan.preview.targetYearName());
            if (req.leftStatus() != null) details.put("status", req.leftStatus());
            activityLog.recordByCurrentUser(req.schoolId(), "STUDENTS_BULK_" + req.action().name(), "STUDENT", null, details);
        }
        return plan.preview;
    }

    private record Change(Student student, AcademicClass toClass, AcademicSection toSection, boolean graduate) {}
    private record Plan(BulkPreview preview, List<Change> changes) {}

    private Plan plan(BulkRequest req) {
        if (req.schoolId() == null || req.action() == null) {
            throw new BusinessLogicException("schoolId and action are required");
        }
        tenantGuard.assertSchoolAccessible(req.schoolId());
        if (req.studentIds() == null || req.studentIds().isEmpty()) {
            throw new BusinessLogicException("Choose at least one child.");
        }
        if (req.studentIds().size() > MAX_ROWS) {
            throw new BusinessLogicException("Choose at most " + MAX_ROWS + " children at a time.");
        }

        Map<UUID, AcademicClass> classById = classes.findBySchoolId(req.schoolId()).stream()
            .collect(Collectors.toMap(AcademicClass::getId, c -> c, (a, b) -> a));
        Map<UUID, AcademicSection> sectionById = sections.findBySchoolId(req.schoolId()).stream()
            .collect(Collectors.toMap(AcademicSection::getId, s -> s, (a, b) -> a));
        Map<UUID, AcademicYear> yearById = years.findBySchoolId(req.schoolId()).stream()
            .collect(Collectors.toMap(AcademicYear::getId, y -> y, (a, b) -> a));

        AcademicYear targetYear = null;
        AcademicClass moveTo = null;
        AcademicSection moveSection = null;
        switch (req.action()) {
            case PROMOTE -> {
                targetYear = req.targetYearId() != null ? yearById.get(req.targetYearId()) : null;
                if (targetYear == null) {
                    throw new BusinessLogicException("Choose the session the children are moving up into.");
                }
            }
            case MOVE -> {
                moveTo = req.classId() != null ? classById.get(req.classId()) : null;
                if (moveTo == null) throw new BusinessLogicException("Choose the class to move the children to.");
                if (req.sectionId() != null) {
                    moveSection = sectionById.get(req.sectionId());
                    if (moveSection == null || !moveSection.getClassId().equals(moveTo.getId())) {
                        throw new BusinessLogicException("That section is not in " + moveTo.getName() + ".");
                    }
                }
                targetYear = yearById.get(moveTo.getAcademicYearId());
            }
            case MARK_LEFT -> {
                if (req.leftStatus() == null || !LEFT_STATUSES.contains(req.leftStatus())) {
                    throw new BusinessLogicException("Choose why the children left: transferred, dropped out or graduated.");
                }
                if (req.leftDate() != null && req.leftDate().isAfter(LocalDate.now().plusDays(60))) {
                    throw new BusinessLogicException("The leaving date is too far ahead.");
                }
            }
        }
        final AcademicYear year = targetYear;
        List<AcademicClass> targetClasses = year == null ? List.of()
            : classById.values().stream().filter(c -> year.getId().equals(c.getAcademicYearId())).toList();

        List<BulkRow> rows = new ArrayList<>();
        List<Change> changes = new ArrayList<>();
        for (UUID id : new LinkedHashSet<>(req.studentIds())) {
            Student s = students.findById(id).orElse(null);
            if (s == null || !req.schoolId().equals(s.getSchoolId())) {
                rows.add(new BulkRow(id, "Unknown child", null, null, null, false, "Not found in this school"));
                continue;
            }
            String name = (s.getFirstName() + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
            AcademicClass cur = s.getClassId() != null ? classById.get(s.getClassId()) : null;
            AcademicSection curSec = s.getSectionId() != null ? sectionById.get(s.getSectionId()) : null;
            String from = cur == null ? "No class" : cur.getName() + (curSec != null ? " · " + curSec.getName() : "");
            boolean left = s.getStatus() != null && LEFT_STATUSES.contains(s.getStatus().name());

            switch (req.action()) {
                case PROMOTE -> {
                    if (left) { rows.add(blocked(s, name, from, "Has left the school")); continue; }
                    if (cur == null) { rows.add(blocked(s, name, from, "Not in a class yet: use Move instead")); continue; }
                    if (year.getId().equals(cur.getAcademicYearId())) {
                        rows.add(blocked(s, name, from, "Already in " + year.getName())); continue;
                    }
                    Optional<AcademicClass> next = nextClass(cur, targetClasses);
                    if (next.isEmpty()) {
                        if (rank(cur) < 100 && targetClasses.stream().noneMatch(c -> rank(c) > rank(cur) && rank(c) < 100)) {
                            // Top class of the school: moving up means leaving.
                            rows.add(new BulkRow(id, name, s.getAdmissionNumber(), from, "Graduated", true, null));
                            changes.add(new Change(s, null, null, true));
                        } else {
                            rows.add(blocked(s, name, from, "No next class for " + cur.getName() + " in " + year.getName()));
                        }
                        continue;
                    }
                    AcademicSection sec = pickSection(next.get(), curSec, sectionById.values());
                    rows.add(new BulkRow(id, name, s.getAdmissionNumber(), from,
                        next.get().getName() + (sec != null ? " · " + sec.getName() : ""), true, null));
                    changes.add(new Change(s, next.get(), sec, false));
                }
                case MOVE -> {
                    if (left) { rows.add(blocked(s, name, from, "Has left the school")); continue; }
                    AcademicSection sec = moveSection != null ? moveSection : pickSection(moveTo, curSec, sectionById.values());
                    if (moveTo.getId().equals(s.getClassId()) && Objects.equals(sec == null ? null : sec.getId(), s.getSectionId())) {
                        rows.add(blocked(s, name, from, "Already there")); continue;
                    }
                    rows.add(new BulkRow(id, name, s.getAdmissionNumber(), from,
                        moveTo.getName() + (sec != null ? " · " + sec.getName() : ""), true, null));
                    changes.add(new Change(s, moveTo, sec, false));
                }
                case MARK_LEFT -> {
                    if (left) { rows.add(blocked(s, name, from, "Already marked as left")); continue; }
                    rows.add(new BulkRow(id, name, s.getAdmissionNumber(), from, leftLabel(req.leftStatus()), true, null));
                    changes.add(new Change(s, null, null, false));
                }
            }
        }
        int ready = changes.size();
        return new Plan(new BulkPreview(req.action(), rows, ready, rows.size() - ready, year != null ? year.getName() : null), changes);
    }

    /** Same-named section in the new class if there is one (A stays A), else the first section. */
    private static AcademicSection pickSection(AcademicClass target, AcademicSection current, Collection<AcademicSection> all) {
        List<AcademicSection> in = all.stream().filter(x -> target.getId().equals(x.getClassId()) && !Boolean.FALSE.equals(x.getIsActive()))
            .sorted(Comparator.comparing(AcademicSection::getName, Comparator.nullsLast(String::compareToIgnoreCase))).toList();
        if (current != null) {
            for (AcademicSection x : in) if (x.getName() != null && x.getName().equalsIgnoreCase(current.getName())) return x;
        }
        return in.isEmpty() ? null : in.get(0);
    }

    private static BulkRow blocked(Student s, String name, String from, String why) {
        return new BulkRow(s.getId(), name, s.getAdmissionNumber(), from, null, false, why);
    }

    private static String leftLabel(String status) {
        return switch (status) {
            case "TRANSFERRED" -> "Transferred";
            case "DROPPED_OUT" -> "Dropped out";
            default -> "Graduated";
        };
    }

    private static String firstProblem(BulkPreview p) {
        return p.rows().stream().filter(r -> !r.ok()).map(BulkRow::problem).findFirst().orElse("");
    }

    /* ------------------------------------------------------------ CSV import */

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
        DateTimeFormatter.ISO_LOCAL_DATE,
        // Strict, so 31/02 is an error rather than quietly becoming 28/02.
        DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("d-M-uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT));

    static LocalDate parseDate(String v) {
        if (v == null || v.isBlank()) return null;
        for (DateTimeFormatter f : DATE_FORMATS) {
            try { return LocalDate.parse(v.trim(), f); } catch (DateTimeParseException ignored) { }
        }
        throw new IllegalArgumentException("Date of birth '" + v.trim() + "' is not a date (use DD/MM/YYYY)");
    }

    static String normalisePhone(String v) {
        if (v == null) return null;
        String d = v.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return d;
    }

    private static String key(String first, String last) {
        return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private record Checked(ImportCheck check, StudentAdmissionRequest admission) {}

    private List<Checked> check(ImportRequest req) {
        if (req.schoolId() == null) throw new BusinessLogicException("schoolId is required");
        tenantGuard.assertSchoolAccessible(req.schoolId());
        if (req.rows() == null || req.rows().isEmpty()) throw new BusinessLogicException("The file has no rows to import.");
        if (req.rows().size() > MAX_ROWS) throw new BusinessLogicException("Import at most " + MAX_ROWS + " children at a time.");

        AcademicYear active = years.findBySchoolIdAndIsActiveTrue(req.schoolId())
            .orElseThrow(() -> new BusinessLogicException("Activate an academic session before importing children."));
        List<AcademicClass> yearClasses = classes.findBySchoolIdAndAcademicYearId(req.schoolId(), active.getId());
        List<AcademicSection> allSections = sections.findBySchoolId(req.schoolId());

        // Existing children, for duplicate checks: same name and (same birthday or same parent phone).
        Map<String, List<Student>> existing = students.findBySchoolId(req.schoolId(), org.springframework.data.domain.Pageable.unpaged())
            .stream().collect(Collectors.groupingBy(s -> key(s.getFirstName(), s.getLastName())));
        Map<String, Integer> seenInFile = new HashMap<>();

        List<Checked> out = new ArrayList<>();
        int rowNo = 1;
        for (ImportRow r : req.rows()) {
            rowNo++; // row 1 is the header in the spreadsheet
            List<String> errors = new ArrayList<>();
            String first = r.firstName() == null ? "" : r.firstName().trim();
            String last = r.lastName() == null ? "" : r.lastName().trim();
            String name = (first + " " + last).trim();
            if (first.isEmpty()) errors.add("First name is missing");
            if (first.length() > 100 || last.length() > 100) errors.add("Name is too long");

            LocalDate dob = null;
            try { dob = parseDate(r.dateOfBirth()); } catch (IllegalArgumentException e) { errors.add(e.getMessage()); }
            if (dob != null && (dob.isAfter(LocalDate.now()) || dob.isBefore(LocalDate.now().minusYears(20)))) {
                errors.add("Date of birth " + dob + " looks wrong");
            }

            Gender gender = null;
            if (r.gender() != null && !r.gender().isBlank()) {
                String g = r.gender().trim().toUpperCase(Locale.ROOT);
                gender = switch (g) {
                    case "M", "MALE", "BOY" -> Gender.MALE;
                    case "F", "FEMALE", "GIRL" -> Gender.FEMALE;
                    case "O", "OTHER" -> Gender.OTHER;
                    default -> { errors.add("Gender '" + r.gender().trim() + "' should be Male, Female or Other"); yield null; }
                };
            }

            AcademicClass cls = null;
            if (r.className() == null || r.className().isBlank()) {
                errors.add("Class is missing");
            } else {
                String want = r.className().trim();
                cls = yearClasses.stream().filter(c -> want.equalsIgnoreCase(c.getName()) || want.equalsIgnoreCase(c.getCode())).findFirst().orElse(null);
                if (cls == null) {
                    errors.add("No class '" + want + "' in " + active.getName() + " (classes: "
                        + yearClasses.stream().map(AcademicClass::getName).sorted().collect(Collectors.joining(", ")) + ")");
                }
            }
            AcademicSection sec = null;
            if (cls != null) {
                final UUID cid = cls.getId();
                List<AcademicSection> inClass = allSections.stream().filter(s -> cid.equals(s.getClassId())).toList();
                if (r.sectionName() != null && !r.sectionName().isBlank()) {
                    String want = r.sectionName().trim();
                    sec = inClass.stream().filter(s -> want.equalsIgnoreCase(s.getName())).findFirst().orElse(null);
                    if (sec == null) errors.add("No section '" + want + "' in " + cls.getName());
                } else if (inClass.size() == 1) {
                    sec = inClass.get(0);
                }
            }

            if (cls != null && dob != null) {
                String ageProblem = ClassLadder.eligibilityProblem(cls, dob, active.getStartDate());
                if (ageProblem != null) errors.add(ageProblem + " (admit this child from New Admission to override)");
            }

            String g2 = normalisePhone(r.guardian2Phone());
            if (g2 != null && !g2.isEmpty() && g2.length() != 10) errors.add("Second guardian phone should have 10 digits");
            String em = normalisePhone(r.emergencyPhone());
            if (em != null && !em.isEmpty() && em.length() != 10) errors.add("Emergency phone should have 10 digits");
            String blood = blankToNull(r.bloodGroup());
            if (blood != null && !StudentService.BLOOD_GROUPS.contains(blood.toUpperCase(Locale.ROOT).replace(" ", ""))) {
                errors.add("Blood group '" + blood + "' should be like A+, O-, AB+");
            }
            String transport = blankToNull(r.transportMode());
            String transportCode = transport == null ? null : TRANSPORT.get(transport.toLowerCase(Locale.ROOT));
            if (transport != null && transportCode == null) errors.add("Transport '" + transport + "' should be Parent, School van, Walk or Other");

            String phone = normalisePhone(r.parentPhone());
            if (phone == null || phone.isEmpty()) errors.add("Parent phone is missing");
            else if (phone.length() != 10) errors.add("Parent phone should have 10 digits");
            if (r.email() != null && !r.email().isBlank() && !r.email().trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
                errors.add("Email '" + r.email().trim() + "' is not valid");
            }

            String k = key(first, last);
            String dupOf = null;
            if (!first.isEmpty()) {
                Integer earlier = seenInFile.get(k + "|" + dob + "|" + phone);
                if (earlier != null) {
                    errors.add("Same child as row " + earlier);
                } else {
                    seenInFile.put(k + "|" + dob + "|" + phone, rowNo);
                }
                for (Student s : existing.getOrDefault(k, List.of())) {
                    boolean sameDob = dob != null && dob.equals(s.getDateOfBirth());
                    boolean samePhone = phone != null && !phone.isEmpty() && phone.equals(normalisePhone(s.getParentPhone()));
                    if (sameDob || samePhone) {
                        dupOf = s.getAdmissionNumber();
                        errors.add("Already admitted as " + s.getAdmissionNumber());
                        break;
                    }
                }
            }

            StudentAdmissionRequest adm = null;
            if (errors.isEmpty()) {
                adm = new StudentAdmissionRequest();
                adm.setSchoolId(req.schoolId());
                adm.setAcademicYearId(active.getId());
                adm.setClassId(cls.getId());
                adm.setSectionId(sec != null ? sec.getId() : null);
                adm.setFirstName(first);
                adm.setLastName(last);
                adm.setDateOfBirth(dob);
                adm.setGender(gender);
                adm.setParentName(blankToNull(r.parentName()));
                adm.setParentPhone(phone);
                adm.setEmail(blankToNull(r.email()));
                adm.setAddress(blankToNull(r.address()));
                adm.setMedicalInfo(blankToNull(r.medicalInfo()));
                adm.setDetails(new com.mgps.student.dto.StudentDetailsDto(blankToNull(r.parentRelation()), blankToNull(r.guardian2Name()),
                    g2 == null || g2.isEmpty() ? null : g2, blankToNull(r.guardian2Relation()), blankToNull(r.emergencyName()),
                    em == null || em.isEmpty() ? null : em, null, null,
                    blood == null ? null : blood.toUpperCase(Locale.ROOT).replace(" ", ""), blankToNull(r.allergies()), null, null,
                    blankToNull(r.previousSchool()), transportCode, null));
            }
            out.add(new Checked(new ImportCheck(rowNo, name.isEmpty() ? "(no name)" : name, errors.isEmpty(), errors, dupOf), adm));
        }
        return out;
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    public ImportPreview previewImport(ImportRequest req) {
        List<ImportCheck> rows = check(req).stream().map(Checked::check).toList();
        int ready = (int) rows.stream().filter(ImportCheck::ok).count();
        return new ImportPreview(rows, ready, rows.size() - ready);
    }

    /** Admits every row that passes; rows with problems are skipped and reported. */
    public ImportResult importStudents(ImportRequest req) {
        List<Checked> checked = check(req);
        int created = 0;
        for (Checked c : checked) {
            if (c.admission() != null) {
                studentService.admitStudent(c.admission());
                created++;
            }
        }
        if (created == 0) {
            throw new BusinessLogicException("No rows could be imported. Fix the problems shown and try again.");
        }
        if (activityLog != null) {
            activityLog.recordByCurrentUser(req.schoolId(), "STUDENTS_IMPORTED", "STUDENT", null,
                Map.of("created", created, "skipped", checked.size() - created));
        }
        return new ImportResult(created, checked.size() - created, checked.stream().map(Checked::check).toList());
    }
}
